package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Clear;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineFlow;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.ArrayList;
import java.util.List;

/**
 * ブロック水準の子や float を含むブロックコンテナの内容の内在サイズ（{@link BlockFlow#computeMinMaxSizes} の作業域。BX-345 ⑱。以前は float も
 * 前後の内容も 1 つずつ別の行として最大を取り、float の横に文字が並ぶ縮小して合わせる箱が狭すぎた）。規則は Chrome と同じ:
 *
 * <ul>
 *   <li>min-content は、どの子（float を含む）も 1 つで行を占めるとした最大。</li>
 *   <li>max-content は、続く float を横に並べた幅。文字と隣り合う float は、文字の行と同じ行に並べた幅（{@code InlineMeasure}）。</li>
 *   <li>直後のブロックは float の横に並べない（1 行目が float に押されて折り返すのは避けない）。ただし float を避けて置く箱
 *       （{@link FloatAvoid#avoids}）は float と並べた幅。</li>
 * </ul>
 */
final class FlowMinMax {
    private final Style container;
    private final MinMaxContext ctx;
    private final LayoutSession s;
    private float min, max;
    /** 文字・インライン要素と、間の float の連なり。{@link #inline} は空白でない中身があるか。 */
    private final List<BoxNode> run = new ArrayList<>();
    private boolean inline;
    /** まだ行もブロックも置いていないか（字下げは容器の最初の行だけ）。 */
    private boolean first = true;
    /** 今の行に並ぶ左右の float の幅の和。 */
    private float left, right;

    FlowMinMax(Style container, MinMaxContext ctx, LayoutSession s) {
        this.container = container;
        this.ctx = ctx;
        this.s = s;
    }

    MinMaxSizes measure(List<BoxNode> kids) {
        for (BoxNode n : kids) {
            if (n.kind == BoxKind.NONE || n.outOfFlowPositioned()) continue;
            if (!n.kind.blockLevel()) {
                run.add(n);
                inline |= !n.collapsibleWhitespace();
            } else if (FloatSpace.isFloat(n)) {
                run.add(n);
                beside(n);
            } else {
                endRun();
                block(n);
            }
        }
        endRun();
        return new MinMaxSizes(min, max);
    }

    private void beside(BoxNode n) {
        clear(n);
        MinMaxSizes m = BoxSizing.outerContribution(n, ctx, s);
        if (FloatSpace.right(n.style, container.facts.rtl)) right += Math.max(0, m.max);
        else left += Math.max(0, m.max);
        min = Math.max(min, m.min);
    }

    /** {@code clear} の箱の前で、その側の float の並びを終える。 */
    private void clear(BoxNode n) {
        Clear c = n.style.box.clear;
        if (c == null || c == Clear.NONE) return;
        boolean rtl = container.facts.rtl;
        max = Math.max(max, left + right);
        if (c == Clear.BOTH || c == Clear.LEFT || c == (rtl ? Clear.INLINE_END : Clear.INLINE_START)) left = 0;
        if (c == Clear.BOTH || c == Clear.RIGHT || c == (rtl ? Clear.INLINE_START : Clear.INLINE_END)) right = 0;
    }

    /** 文字の連なりを終える: 文字があれば float ごと行として測り、float だけなら横に並べた幅を次の箱へ残す。 */
    private void endRun() {
        if (inline) {
            MinMaxSizes m = InlineFlow.minMax(run, container, first, ctx, s);
            first = false;
            min = Math.max(min, m.min);
            max = Math.max(max, m.max);
            left = right = 0;
        } else {
            max = Math.max(max, left + right);
        }
        run.clear();
        inline = false;
    }

    private void block(BoxNode n) {
        clear(n);
        first = false;
        MinMaxSizes m = BoxSizing.outerContribution(n, ctx, s);
        float w = m.max;
        if (left + right > 0 && FloatAvoid.avoids(n)) { // 正の余白は float の幅に重なり、負の余白は float の側へ寄せる
            BoxGeometry g = new BoxGeometry(n.style, Float.NaN, s);
            w += (g.mL > 0 ? Math.max(left - g.mL, 0) : left) + (g.mR > 0 ? Math.max(right - g.mR, 0) : right);
        }
        min = Math.max(min, m.min);
        max = Math.max(max, w);
        left = right = 0;
    }
}
