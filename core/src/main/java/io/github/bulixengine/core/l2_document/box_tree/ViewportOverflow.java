package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

/**
 * {@code overflow} のビューポートへの伝播（CSS Overflow 3 §3.3。BX-356）: ルート要素の値を、ルート要素が両軸 visible なら最初の body の子の値を
 * ビューポート（文書の根の箱。{@link BoxRole#DOCUMENT}）へ伝え、伝えた要素の使用値は visible にする（{@link Style#overflowToViewport}）。
 * ビューポートの visible は auto、clip は hidden として扱う。文書の根の箱は伝えた値を持つスクロールコンテナになり、内側のスクロールの箱と同じ
 * 保持層・当たり判定・ホイールの道に乗る（ビューポートだけの経路は持たない）。
 *
 * <p>body から伝えるのは、ルート要素の算出値が両軸 visible で、ルート要素にも body にも layout・paint の containment が無いとき
 * （CSS Contain 2 §3.2〜§3.3）。どちらも箱を作るときに 1 回だけ決め、算出値（{@link Style#box}）は変えない（{@code getComputedStyle} は宣言の値）。
 * 値は {@link Style#facts} から読む（paint containment の正規化を迂回しない）。</p>
 */
final class ViewportOverflow {
    private ViewportOverflow() { }

    private static final int BLOCKS_BODY = ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT;

    /**
     * 要素 {@code n}（算出スタイル {@code style}、親の値 {@code parent}、前回の箱の値 {@code prev}）の使用値: ルート要素と、伝える body は
     * {@link Style#overflowToViewport} の値、それ以外は {@code style} のまま。
     */
    static Style used(HtmlNode n, Style style, Style parent, Style prev) {
        return propagates(n, style, parent) ? style.overflowToViewport(prev) : style;
    }

    private static boolean propagates(HtmlNode n, Style style, Style parent) {
        HtmlNode p = n.parent();
        if (p == null || n.isPseudoNode()) return false;
        if (p.parent() == null) return n.is(ElementRole.HTML) && propagatesFromRoot(style); // ルート要素
        if (!n.is(ElementRole.BODY) || p.parent().parent() != null || !p.is(ElementRole.HTML) || parent == null) return false;
        if (style.facts.displayNone || parent.propagatesOverflow() || !visible(parent) || (parent.facts.containment & BLOCKS_BODY) != 0
                || (style.facts.containment & BLOCKS_BODY) != 0 || visible(style)) return false;
        for (HtmlNode c : p.children()) { // 最初の body の子だけ
            if (c.nodeType == NodeType.ELEMENT && c.is(ElementRole.BODY)) return c == n;
        }
        return false;
    }

    /**
     * 伝える前の値 {@code s}（{@link Style#facts}。paint containment の visible は clip に正規化済み）が両軸 visible か。伝えた後の値は
     * 呼び手が {@link Style#propagatesOverflow} で先に除く。
     */
    private static boolean visible(Style s) {
        return s.facts.overflowVisible();
    }

    /**
     * ルート要素が伝えるか（値 {@code s} が visible でない）。paint containment のあるルート要素は伝えない: 正規化した clip は宣言の値ではなく、
     * ビューポートは既定の auto のまま、ルート要素が自分の箱で切る。
     */
    private static boolean propagatesFromRoot(Style s) {
        return (s.facts.containment & ComputedStyle.CONTAIN_PAINT) == 0 && !visible(s);
    }

    /**
     * ルート要素の値の変化で、body が伝えるかが変わり得るか（ルート要素の算出値が両軸 visible かどうかが前回と違う）。overflow は継承しないので、
     * このときは子を解き直させる（body の使用値を決め直す）。
     */
    static boolean rootChanged(HtmlNode n, Style style, Style prev) {
        return prev != null && n.parent() != null && n.parent().parent() == null && n.is(ElementRole.HTML)
                && (style.propagatesOverflow() != prev.propagatesOverflow()
                || (style.facts.containment & BLOCKS_BODY) != (prev.facts.containment & BLOCKS_BODY));
    }

    /**
     * 文書の根の箱（子 {@code kids}）の値: 伝えた要素の算出値（無ければ auto）を読み替えたビューポートの値。前回の値 {@code prev} と同じなら使い回す。
     */
    static Style viewport(BoxChildren kids, Style prev) {
        Style from = null;
        for (int i = 0, n = kids.size(); i < n && from == null; i++) {
            BoxNode html = kids.get(i);
            if (html.role != BoxRole.ROOT) continue;
            if (html.style.propagatesOverflow()) from = html.style;
            for (int j = 0, m = html.children.size(); j < m && from == null; j++) {
                BoxNode body = html.children.get(j);
                if (body.style.propagatesOverflow() && body.pseudo == BoxNode.Pseudo.NONE) from = body.style;
            }
        }
        Overflow x = from != null ? from.viewportX : Overflow.AUTO, y = from != null ? from.viewportY : Overflow.AUTO;
        if (prev != null && prev.facts.overflowX == x && prev.facts.overflowY == y) return prev;
        return Style.viewport(x, y);
    }
}
