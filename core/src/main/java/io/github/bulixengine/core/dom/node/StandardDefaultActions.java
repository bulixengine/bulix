package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.WheelEvent;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.core.dom.node.HtmlNode;

import io.github.bulixengine.core.dom.element.ControlKind;
import io.github.bulixengine.core.dom.element.ElementRole;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HTML 標準の既定動作（Default Actions）。
 *
 * a (href), label (for / 包含), summary / details, checkbox / radio,
 * button[type=submit/reset], フォーカス移動, スクロール, テキスト入力などの標準ブラウザ動作を一箇所に集約する。
 */
public class StandardDefaultActions {

    public static void execute(Event event, DefaultActionContext ctx) {
        if (event == null || event.isDefaultPrevented()) return;
        Object targetObj = event.getTarget();
        if (!(targetObj instanceof HtmlNode target)) return;

        String type = event.getType().toLowerCase(Locale.ROOT);

        switch (type) {
            case "click" -> handleClick(target, ctx);
            case "wheel" -> handleWheel(event, ctx);
            case "keydown" -> handleKeyDown(event, target, ctx);
        }
    }

    private static void handleClick(HtmlNode target, DefaultActionContext ctx) {
        if (FormRules.insideDisabledControl(target)) { // 無効な部品に押す動作は無い
            pressedDisabled(target);
            return;
        }
        // Popover: 外側のクリックで auto の popover を閉じ（light dismiss）、popovertarget の要素は開閉する（HTML §6.12）
        HtmlNode invoker = popoverInvoker(target);
        HtmlNode invoked = invoker != null ? TreeOps.root(invoker).getElementById(invoker.attrs.get("popovertarget")) : null;
        lightDismiss(target, invoked);
        if (invoker != null && invoked instanceof io.github.bulixengine.core.dom.node.HtmlElement pop
                && pop.hasAttribute("popover")) {
            String action = invoker.attrs.getOrDefault("popovertargetaction", "toggle").toLowerCase(Locale.ROOT);
            switch (action) {
                case "show" -> pop.showPopover();
                case "hide" -> pop.hidePopover();
                default -> pop.togglePopover();
            }
            return;
        }
        // フォーカス移動（クリックされたフォーカス可能要素へフォーカス）
        if (isNaturallyFocusable(target) && ctx != null) {
            ctx.setFocus(target);
        }

        // 1. summary / details
        HtmlNode summaryNode = findSelfOrAncestor(target, "summary");
        if (summaryNode != null && summaryNode.parent != null && summaryNode.parent.is(io.github.bulixengine.core.dom.element.ElementRole.DETAILS)) {
            HtmlNode details = summaryNode.parent;
            boolean wasOpen = details.attrs.containsKey("open");
            if (wasOpen) {
                details.removeAttribute("open");
            } else {
                details.setAttribute("open", "true");
            }
            return;
        }

        // 2. label (for 属性または包含コントロール)
        HtmlNode labelNode = labelOf(target);
        if (labelNode != null) {
            HtmlNode control = labelNode.attrs.containsKey("for") ? TreeOps.root(labelNode).getElementById(labelNode.attrs.get("for"))
                    : findFirstFormControl(labelNode);
            if (control != null && ctx != null) {
                ctx.dispatchClickTo(control);
                return;
            }
        }

        // 3. 部品（ボタンは中の要素の上のクリックでも）
        for (HtmlNode n = target; n != null; n = n.parent) {
            if (!isFormControl(n)) continue;
            if (n instanceof HtmlElement control && press(control, ctx)) return;
            break;
        }

        // 4. a (anchor with href)
        HtmlNode anchorNode = findSelfOrAncestor(target, "a");
        if (anchorNode != null && anchorNode.attrs.containsKey("href")) {
            String href = anchorNode.attrs.get("href");
            // ページ内リンク（#id）は文書のフラグメント識別子を変える。:target の規則がこれを読む
            if (href != null && href.startsWith("#")
                    && anchorNode.getOwnerDocument() instanceof io.github.bulixengine.core.dom.node.HtmlDocument document) {
                document.setTargetFragment(href);
            }
            if (href != null && !href.isEmpty() && ctx != null) {
                ctx.navigateTo(href);
            }
        }
    }

    /** 無効な部品かその中が押された: 部品は何もしないが、外側の popover は閉じる。 */
    public static void pressedDisabled(HtmlNode target) {
        lightDismiss(target, null);
    }

    /** {@code target} を囲む {@code label}。間に部品があれば、クリックはその部品のものなので null。 */
    private static HtmlNode labelOf(HtmlNode target) {
        for (HtmlNode n = target; n != null && !isFormControl(n); n = n.parent) if (n.is(ElementRole.LABEL)) return n;
        return null;
    }

    /** 部品 {@code control} の押す動作（チェック・送信・リセット。HTML §4.10.5.1・§4.10.6）。動いたか。 */
    private static boolean press(HtmlElement control, DefaultActionContext ctx) {
        ControlKind kind = control.definition().control();
        if (kind == ControlKind.CHECKBOX || kind == ControlKind.RADIO) {
            boolean checked = control.hasAttribute("checked");
            if (checked && kind == ControlKind.RADIO) return true;
            control.captureFormDefaults();
            if (kind == ControlKind.RADIO) {
                for (HtmlElement other : FormRules.uncheckOthers(control)) if (ctx != null) ctx.checkedChanged(other, false);
            }
            if (checked) control.removeAttribute("checked");
            else control.setAttribute("checked", "true");
            if (ctx != null) ctx.checkedChanged(control, !checked);
            control.dispatchEvent(new CoreUIEvent("input", true, false, 0));
            control.dispatchEvent(new CoreUIEvent("change", true, false, 0));
            return true;
        }
        boolean submits = FormRules.isSubmitButton(control);
        HtmlElement form = submits || FormRules.isResetButton(control) ? FormRules.formOf(control) : null;
        if (form == null) return false;
        if (submits) form.requestSubmit(control);
        else form.reset();
        return true;
    }

    private static void handleWheel(Event event, DefaultActionContext ctx) {
        if (event instanceof WheelEvent we && ctx != null) {
            ctx.scroll(we.getDeltaX(), we.getDeltaY());
        }
    }

    /** 欄の Enter の送信は、信頼されたキーだけが起こす（{@link FormController#submitImplicitly}。入力の口が呼ぶ）。 */
    private static void handleKeyDown(Event event, HtmlNode target, DefaultActionContext ctx) {
        if (event instanceof KeyboardEvent ke) {
            String key = ke.getKey();
            if ("Escape".equals(key) || "Esc".equals(key)) {
                closeTopmostOnEscape(target);
                return;
            }
        }
    }

    /** {@code popovertarget} を持つボタン（自身か祖先）。 */
    private static HtmlNode popoverInvoker(HtmlNode target) {
        for (HtmlNode cur = target; cur != null; cur = cur.parent) {
            if (cur.attrs != null && cur.attrs.containsKey("popovertarget")
                    && (cur.is(io.github.bulixengine.core.dom.element.ElementRole.BUTTON) || cur.is(io.github.bulixengine.core.dom.element.ElementRole.INPUT))) return cur;
        }
        return null;
    }

    /** auto（既定）か hint の popover か。manual は light dismiss と Esc の対象外。 */
    private static boolean isAutoPopover(HtmlNode n) {
        if (n.attrs == null || !n.attrs.containsKey("popover")) return false;
        String v = n.attrs.get("popover");
        return v == null || v.isEmpty() || "auto".equalsIgnoreCase(v) || "hint".equalsIgnoreCase(v);
    }

    private static boolean contains(HtmlNode ancestor, HtmlNode node) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent) if (cur == ancestor) return true;
        return false;
    }

    /** 文書順に、閉じられる（不活性でない、表示中の auto popover とモーダルの dialog）を集める。 */
    private static void collectDismissable(HtmlNode node, List<io.github.bulixengine.core.dom.node.HtmlElement> out) {
        if (node instanceof io.github.bulixengine.core.dom.node.HtmlElement el && !el.isInertState()) {
            if ((isAutoPopover(el) && el.isPopoverOpen())
                    || ("dialog".equalsIgnoreCase(el.tag) && el.isModalOpen())) out.add(el);
        }
        for (HtmlNode child : node.children) collectDismissable(child, out);
    }

    /** クリックが表示中の auto popover の外（かつ、その popover を開閉するボタンの外）なら閉じる。 */
    private static void lightDismiss(HtmlNode clicked, HtmlNode invokedByClick) {
        List<io.github.bulixengine.core.dom.node.HtmlElement> open = new ArrayList<>();
        collectDismissable(TreeOps.root(clicked), open);
        for (var el : open) {
            if (!isAutoPopover(el) || "dialog".equalsIgnoreCase(el.tag) && el.isModalOpen()) continue;
            if (contains(el, clicked) || el == invokedByClick) continue;
            el.hidePopover();
        }
    }

    /** Esc: いちばん手前（文書順で最後）の popover かモーダル dialog を閉じる。dialog は先に cancel を送り、止められたら閉じない。 */
    private static void closeTopmostOnEscape(HtmlNode target) {
        List<io.github.bulixengine.core.dom.node.HtmlElement> open = new ArrayList<>();
        collectDismissable(TreeOps.root(target), open);
        if (open.isEmpty()) return;
        var top = open.get(open.size() - 1);
        if ("dialog".equalsIgnoreCase(top.tag) && top.isModalOpen()) {
            CoreEvent cancel = new CoreEvent("cancel", false, true);
            top.dispatchEvent(cancel);
            if (!cancel.isDefaultPrevented()) top.close();
        } else {
            top.hidePopover();
        }
    }

    private static boolean isNaturallyFocusable(HtmlNode node) {
        if (node == null) return false;
        if (node.is(io.github.bulixengine.core.dom.element.ElementRole.LINK) && node.attrs.containsKey("href")) return true;
        return isFormControl(node);
    }

    private static boolean isFormControl(HtmlNode node) {
        return (node != null && node.definition().formControl());
    }

    private static HtmlNode findSelfOrAncestor(HtmlNode node, String tag) {
        HtmlNode cur = node;
        while (cur != null) {
            if (tag.equalsIgnoreCase(cur.tag)) return cur;
            cur = cur.parent;
        }
        return null;
    }

    private static HtmlNode findFirstFormControl(HtmlNode root) {
        for (HtmlNode child : root.children) {
            if (isFormControl(child)) return child;
            HtmlNode nested = findFirstFormControl(child);
            if (nested != null) return nested;
        }
        return null;
    }
}
