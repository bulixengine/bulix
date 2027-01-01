package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 編集できる・できないの境目をまたぐ選択の扱い（BX-375。Chrome の実測表 {@code chrome_comparison/contenteditable/chrome-navigation.txt} の {@code atom} の行）。
 * 編集の根の中の編集できない部分（{@code contenteditable="false"} の要素。島と呼ぶ）は、1 つの物としてだけ選べる: 選択の端が島の中に
 * あれば、見えている選択は、始めに置いた端（anchor）の側の部分に収まる。
 */
public final class EditingBounds {
    private EditingBounds() { }

    /** 節の境界点。 */
    public record Point(HtmlNode node, int offset) { }

    /** {@code node} を含む、編集できるかが親と替わる最も近い要素（編集の根か島。どちらの中でもなければ null）。 */
    @Nullable
    public static HtmlNode area(@Nullable HtmlNode node) {
        for (HtmlNode n = node; n != null; n = n.parent()) {
            switch (EditableDom.ownState(n)) {
                case INHERIT -> { }
                case FALSE -> { if (EditableDom.isContentEditable(n.parent())) return n; }
                default -> { if (!EditableDom.isContentEditable(n.parent())) return n; }
            }
        }
        return null;
    }

    /** {@code area} のすぐ中にある、{@code node} を含む島か入れ子の編集の根（{@code node} が {@code area} の直の中・外なら null）。 */
    @Nullable
    public static HtmlNode nested(HtmlNode area, @Nullable HtmlNode node) {
        for (HtmlNode in = area(node), top = null; in != null; in = area(in.parent())) {
            if (in == area) return top;
            top = in;
        }
        return null;
    }

    /** 範囲 {@code r}（{@code backward} なら終わりが anchor）のうち、見えている選択の範囲 {始め, 終わり}。 */
    static Point[] visible(HtmlRange r, boolean backward) {
        Point start = new Point(r.startNode, r.startOffset), end = new Point(r.endNode, r.endOffset);
        HtmlNode mine = area(backward ? r.endNode : r.startNode), theirs = area(backward ? r.startNode : r.endNode);
        if (mine == null || theirs == null || mine == theirs) return new Point[] {start, end};
        HtmlNode inner = nested(mine, theirs);
        Point edge;
        if (inner != null) {
            edge = new Point(inner.parent(), inner.parent().children().indexOf(inner) + (backward ? 1 : 0));
        } else if (nested(theirs, mine) != null || area(mine.parent()) != null && area(mine.parent()) == area(theirs.parent())) {
            edge = new Point(mine, backward ? 0 : mine.children().size()); // 島から始めた選択は島の外へ出ない
        } else {
            return new Point[] {start, end};
        }
        return backward ? new Point[] {edge, end} : new Point[] {start, edge};
    }
}
