package io.github.bulixengine.common.input;

import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.PointerSample;

/**
 * ポインタの下の要素が替わったときの境界の事象（UI Events §4.3.4: out → leave → over → enter）と、同じ要素の上の移動の事象。
 * {@link UiInput} から分けた（M6g-1）。
 *
 * <p>どの事象も既定動作を持たないので、受け手（リスナー・{@code on*} 属性・転送の宣言）の無い事象は作らずに飛ばす
 * （{@link HtmlNode#isListenedFor}。スクロールでポインタの下の行が替わるたびに走るので、見えない配送を確保しない）。</p>
 */
final class HoverTransition {
    private HoverTransition() {}

    static void dispatch(HtmlNode previous, HtmlNode next, double x, double y, PointerSample p) {
        if (previous != null) {
            pointer(previous, "pointerout", x, y, p, next);
            mouse(previous, "mouseout", x, y, p, next);
            for (HtmlNode left = previous; left != null && !isInclusiveAncestor(left, next); left = left.parent()) {
                pointer(left, "pointerleave", x, y, p, next);
                mouse(left, "mouseleave", x, y, p, next);
            }
        }
        if (next != null) {
            pointer(next, "pointerover", x, y, p, previous);
            mouse(next, "mouseover", x, y, p, previous);
            enter(next, previous, x, y, p);
        }
    }

    /** 同じ要素の上でポインタが動いた（または間隔をおいて動き続けている）ことを、前の知らせからの移動量 {@code (dx, dy)} と知らせる。 */
    static void move(HtmlNode target, double x, double y, double dx, double dy, PointerSample p) {
        if (target.isListenedFor("pointermove")) moved(target, CoreEvent.pointer("pointermove", x, y, 0, p, null), dx, dy);
        if (target.isListenedFor("mousemove")) moved(target, CoreEvent.mouse("mousemove", x, y, 0, p, null), dx, dy);
    }

    private static void moved(HtmlNode target, MouseEvent e, double dx, double dy) {
        ((CoreEvent.CoreMouseEvent) e).moved(dx, dy);
        target.dispatchEvent(e);
    }

    /** {@code node} から {@code previous} との共通の祖先の手前までに、外側から順に enter を送る（並べるための表を作らない）。 */
    private static void enter(HtmlNode node, HtmlNode previous, double x, double y, PointerSample p) {
        if (node == null || isInclusiveAncestor(node, previous)) return;
        enter(node.parent(), previous, x, y, p);
        pointer(node, "pointerenter", x, y, p, previous);
        mouse(node, "mouseenter", x, y, p, previous);
    }

    private static void pointer(HtmlNode target, String type, double x, double y, PointerSample p, HtmlNode related) {
        if (target.isListenedFor(type)) target.dispatchEvent(CoreEvent.pointer(type, x, y, 0, p, related));
    }

    private static void mouse(HtmlNode target, String type, double x, double y, PointerSample p, HtmlNode related) {
        if (target.isListenedFor(type)) target.dispatchEvent(CoreEvent.mouse(type, x, y, 0, p, related));
    }

    static boolean isInclusiveAncestor(HtmlNode ancestor, HtmlNode node) {
        for (HtmlNode current = node; current != null; current = current.parent()) {
            if (current == ancestor) return true;
        }
        return false;
    }
}
