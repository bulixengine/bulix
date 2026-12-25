package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.WheelEvent;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.core.dom.node.HtmlNode;

import io.github.bulixengine.core.dom.element.ElementRole;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * HTML 標準の既定動作（Default Actions）。
 *
 * クリック（popover の開閉と、部品・ラベル・{@code summary}・リンクの動作 {@link ClickActivation}）・ホイール・Esc。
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
        ClickActivation.run(target, ctx);
    }

    /** 無効な部品かその中が押された: 部品は何もしないが、外側の popover は閉じる。 */
    public static void pressedDisabled(HtmlNode target) {
        lightDismiss(target, null);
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
            if (EventScope.of(top).send(top, cancel) && !cancel.isDefaultPrevented()) top.close();
        } else {
            top.hidePopover();
        }
    }
}
