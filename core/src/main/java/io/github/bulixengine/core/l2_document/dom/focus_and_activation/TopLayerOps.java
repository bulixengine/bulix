package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentState;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Top Layer（HTML §4.11 {@code dialog} / §6.12 {@code popover}）の操作の中身。{@link HtmlNode} の同名の公開メソッドが呼ぶ。
 * 開いているモーダル・ポップオーバーと不活性の判定は文書の {@link DocumentState} が持つ。
 */
public final class TopLayerOps {

    private TopLayerOps() {}

    private static DocumentState stateOf(HtmlNode el) {
        DocumentContext doc = DocumentContext.connected(el);
        return doc != null ? doc.interactionState() : null;
    }

    private static boolean isDialog(HtmlNode el) {
        return "dialog".equalsIgnoreCase(el.tag);
    }

    public static void show(HtmlNode el) {
        if (!isDialog(el)) return;
        if (!el.hasAttribute("open")) el.setAttribute("open", "");
    }

    /**
     * モーダルで開く。書き込みを全て済ませ、移す先（最初の使える {@code autofocus}）を決めてから、フォーカスを 1 度で移す（BX-391。以前は、外して頁のコードを
     * 動かした後に、移す先を探して公開の {@code focus()} を呼んだので、受け手が別のビューへ移した dialog が、そのビューのフォーカスを奪った）。頁のコードが動くのは
     * 最後だけで、後には何も続けない。
     */
    public static void showModal(HtmlNode el) {
        if (!isDialog(el) || el.hasAttribute("open")) return;
        DocumentContext doc = DocumentContext.connected(el);
        el.setAttribute("open", "");
        if (doc == null) return;
        DocumentState st = doc.interactionState();
        st.setModal(el, true);
        HtmlNode to = findAutofocus(el, st);
        if (to == null) {
            FocusOps.leaveInert(doc);
            return;
        }
        st.clearInertPointerStates();
        FocusOps.move(doc, to, false, el);
    }

    /**
     * 読み込んだ文書の {@code autofocus}（HTML §6.6.7。BX-361D）: まだ何もフォーカスしていなければ、文書で最初の使える {@code autofocus} の要素へ
     * フォーカスする（文書を入れて最初のフレームを組んだ後に 1 回。後から足した要素の {@code autofocus} は見ない）。
     */
    public static void focusAutofocus(DocumentContext doc) {
        DocumentState st = doc.interactionState();
        if (st == null || st.focusedNode() != null) return;
        HtmlNode to = findAutofocus(doc.asNode(), st);
        if (to != null) FocusOps.move(doc, to, false, null);
    }

    /** {@code node} の中で最初の使える {@code autofocus}（閉じた dialog と popover の中は、表示されないので見ない。Chrome と同じ）。 */
    private static HtmlNode findAutofocus(HtmlNode node, DocumentState st) {
        for (HtmlNode el : node.children()) {
            if (el.nodeType == NodeType.ELEMENT) {
                if (el.hasAttribute("autofocus") && !FormRules.isDisabled(el) && !el.hasAttribute("hidden")
                        && (st == null || !st.isInert(el))) {
                    return el;
                }
                if (isDialog(el) && !el.hasAttribute("open") || el.hasAttribute("popover") && !isPopoverOpen(el)) continue;
                HtmlNode nested = findAutofocus(el, st);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    public static boolean isInert(HtmlNode el) {
        DocumentState st = stateOf(el);
        if (st != null) return st.isInert(el);
        for (HtmlNode cur = el; cur != null; cur = cur.parent()) {
            if (cur.hasAttribute("inert")) return true;
        }
        return false;
    }

    /** 閉じて、{@code close} を知らせる（もう起きたことなので、文書から外した dialog にも）。 */
    public static void close(EventScope scope, HtmlNode el) {
        if (!isDialog(el) || !el.hasAttribute("open")) return;
        DocumentState st = stateOf(el);
        el.removeAttribute("open");
        if (st != null) st.setModal(el, false);
        scope.tell(el, CoreEvent.trusted("close", false, false));
    }

    // ---- 利用者が閉じる（外側のクリックと Esc） ----

    /** auto（既定）か hint の popover か。manual は外側のクリックと Esc の対象外。 */
    private static boolean isAutoPopover(HtmlNode el) {
        String v = el.getAttribute("popover");
        return v != null && (v.isEmpty() || "auto".equalsIgnoreCase(v) || "hint".equalsIgnoreCase(v));
    }

    /** 文書順に、閉じられるもの（不活性でない、表示中の auto の popover とモーダルの dialog）を集める。 */
    private static void collectDismissable(@Nullable HtmlNode node, List<HtmlNode> out) {
        if (node == null) return;
        if (node.nodeType == NodeType.ELEMENT && (isAutoPopover(node) && isPopoverOpen(node) || isDialog(node) && isModalOpen(node)) && !isInert(node)) out.add(node);
        for (HtmlNode child : node.children()) collectDismissable(child, out);
    }

    /**
     * クリックが外側の、表示中の auto の popover を閉じる。{@code inside} は、クリックがその popover の中か（押した時の経路で決める。受け手が押した要素を動かしても、
     * 押した所は変わらない）、{@code invoked} は、このクリックが開閉する popover。頁のコードは動かない。
     */
    static void lightDismiss(EventScope scope, @Nullable HtmlNode invoked, Predicate<HtmlNode> inside) {
        List<HtmlNode> open = new ArrayList<>();
        collectDismissable(scope.root(), open);
        for (HtmlNode el : open) if (!(isDialog(el) && isModalOpen(el)) && el != invoked && !inside.test(el)) showOrHidePopover(el, false);
    }

    /**
     * {@code Esc}: いちばん手前（文書順で最後）の popover かモーダルの dialog を閉じる。dialog は先に {@code cancel} を送り、止められたか、受け手が文書から出したら
     * 閉じない。閉じるものがあったか。
     */
    static boolean dismissTopmost(EventScope scope) {
        List<HtmlNode> open = new ArrayList<>();
        collectDismissable(scope.root(), open);
        if (open.isEmpty()) return false;
        HtmlNode top = open.getLast();
        if (isDialog(top) && isModalOpen(top)) {
            CoreEvent cancel = CoreEvent.trusted("cancel", false, true);
            if (scope.send(top, cancel) && !cancel.isDefaultPrevented()) close(scope, top);
        } else {
            showOrHidePopover(top, false);
        }
        return true;
    }

    public static boolean isModalOpen(HtmlNode el) {
        DocumentState st = stateOf(el);
        return st != null && st.isModal(el);
    }

    public static boolean isPopoverOpen(HtmlNode el) {
        if (!el.hasAttribute("popover")) return false;
        DocumentState st = stateOf(el);
        return st != null && st.isPopoverOpen(el);
    }

    public static void showOrHidePopover(HtmlNode el, boolean open) {
        if (!el.hasAttribute("popover")) return;
        DocumentState st = stateOf(el);
        if (st != null) st.setPopoverOpen(el, open);
    }

    public static boolean togglePopover(HtmlNode el) {
        if (!el.hasAttribute("popover")) return false;
        DocumentState st = stateOf(el);
        if (st == null) return false;
        boolean open = !st.isPopoverOpen(el);
        st.setPopoverOpen(el, open);
        return open;
    }
}
