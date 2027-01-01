package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.PointerSample;

/**
 * ポインタの下の要素が替わったときの境界の事象（UI Events §4.3.4: out → leave → over → enter）と、同じ要素の上の移動の事象。
 * {@link UiInput} から分けた（BX-353）。
 *
 * <p>どの事象も既定動作を持たないので、受け手（リスナー・{@code on*} 属性・転送の宣言）の無い事象は作らずに飛ばす
 * （{@link HtmlNode#isListenedFor}。スクロールでポインタの下の行が替わるたびに走るので、見えない配送を確保しない）。</p>
 */
final class HoverTransition {
    private HoverTransition() {}

    static void dispatch(EventScope events, HtmlNode previous, HtmlNode next, double x, double y, PointerSample p) {
        if (previous != null) {
            pointer(events, previous, "pointerout", x, y, p, next);
            mouse(events, previous, "mouseout", x, y, p, next);
            for (HtmlNode left = previous; left != null && !isInclusiveAncestor(left, next); left = left.parent()) {
                pointer(events, left, "pointerleave", x, y, p, next);
                mouse(events, left, "mouseleave", x, y, p, next);
            }
        }
        if (next != null) {
            pointer(events, next, "pointerover", x, y, p, previous);
            mouse(events, next, "mouseover", x, y, p, previous);
            enter(events, next, previous, x, y, p);
        }
    }

    /** 同じ要素の上でポインタが動いた（または間隔をおいて動き続けている）ことを、前の知らせからの移動量 {@code (dx, dy)} と知らせる。 */
    static void move(EventScope events, HtmlNode target, double x, double y, double dx, double dy, PointerSample p) {
        if (target.isListenedFor("pointermove")) moved(events, target, CoreEvent.pointer("pointermove", x, y, 0, p, null), dx, dy);
        if (target.isListenedFor("mousemove")) moved(events, target, CoreEvent.mouse("mousemove", x, y, 0, p, null), dx, dy);
    }

    private static void moved(EventScope events, HtmlNode target, MouseEvent e, double dx, double dy) {
        ((CoreEvent.CoreMouseEvent) e).moved(dx, dy);
        events.send(target, e);
    }

    /** {@code node} から {@code previous} との共通の祖先の手前までに、外側から順に enter を送る（並べるための表を作らない）。 */
    private static void enter(EventScope events, HtmlNode node, HtmlNode previous, double x, double y, PointerSample p) {
        if (node == null || isInclusiveAncestor(node, previous)) return;
        enter(events, node.parent(), previous, x, y, p);
        pointer(events, node, "pointerenter", x, y, p, previous);
        mouse(events, node, "mouseenter", x, y, p, previous);
    }

    private static void pointer(EventScope events, HtmlNode target, String type, double x, double y, PointerSample p, HtmlNode related) {
        if (target.isListenedFor(type)) events.send(target, CoreEvent.pointer(type, x, y, 0, p, related));
    }

    private static void mouse(EventScope events, HtmlNode target, String type, double x, double y, PointerSample p, HtmlNode related) {
        if (target.isListenedFor(type)) events.send(target, CoreEvent.mouse(type, x, y, 0, p, related));
    }

    static boolean isInclusiveAncestor(HtmlNode ancestor, HtmlNode node) {
        for (HtmlNode current = node; current != null; current = current.parent()) {
            if (current == ancestor) return true;
        }
        return false;
    }
}
