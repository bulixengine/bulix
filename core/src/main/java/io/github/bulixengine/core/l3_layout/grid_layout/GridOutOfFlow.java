package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridLines;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;

import io.github.bulixengine.core.l3_layout.fieldset_and_marker.ContainerBox;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.absolute_position.OutOfFlow;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import java.util.List;

/**
 * 包含ブロックがグリッドの容器である位置指定の箱を置く（CSS Grid 2 §10。BX-310 ③で {@link GridFlow} から分けた）。
 *
 * <p>包含ブロックはグリッドの線が示す領域（§10.1）で、子だけでなく子孫の箱（流れの子から持ち上がった静的位置）も同じ。auto の側・グリッドに
 * 無い線の側は padding の箱の端。グリッドが固定位置の箱の包含ブロック（{@code transform} ほか。{@code StyleFacts#containsFixed}）なら
 * {@code position: fixed} の箱も領域に置く。線は潰す前の番号で解き、{@code auto-fit} で潰した線の表（{@link GridTracks.Template#mapLine}）と
 * 前の暗黙のトラックの数で写す。</p>
 *
 * <p>何が壊れていたか: 以前は子だけを領域に置き（子孫は padding の箱）、{@code containsFixed} の容器の fixed の子も上へ渡し、潰した
 * {@code auto-fit} の線の名前を捨てて潰した後の番号で解いていた。</p>
 */
final class GridOutOfFlow implements ContainerBox.Areas {
    private final GridFlow.Grid grid;
    private final Style st;
    private final BoxGeometry g;
    private final float padW, padH;
    private final float[] colSizes, rowSizes, colOff, rowOff;
    private final boolean rtl;

    GridOutOfFlow(GridFlow.Grid grid, Style st, BoxGeometry g, float w, float h, float[] colSizes, float[] rowSizes,
                  float[] colOff, float[] rowOff, boolean rtl) {
        this.grid = grid;
        this.st = st;
        this.g = g;
        this.padW = Math.max(0, w - g.bL - g.bR);
        this.padH = Math.max(0, h - g.bT - g.bB);
        this.colSizes = colSizes;
        this.rowSizes = rowSizes;
        this.colOff = colOff;
        this.rowOff = rowOff;
        this.rtl = rtl;
    }

    /**
     * 子の位置指定の箱 {@code children} と、流れの子から持ち上がった子孫（{@code chunks}）の静的位置を {@code cb} へ足す。この容器が置く子は
     * グリッドの領域の中で、上へ渡す子は内容ボックス（高さ {@code innerH}）の中で揃える。置く子・持ち上がった子孫・上へ渡す子の順。
     */
    void collect(List<BoxNode> children, FlowChunk[] chunks, float[] chunkY, ContainerBox cb, float innerH) {
        boolean containing = OutOfFlow.containsOutOfFlow(st);
        for (int pass = 0; pass < 2; pass++) {
            for (BoxNode b : children) {
                boolean here = containing && (b.style.box.position != Position.FIXED || st.facts.containsFixed);
                if (here != (pass == 0)) continue;
                float fx = selfFactor(b.style, true), fy = selfFactor(b.style, false);
                float[] a = here ? area(b.style) : new float[]{cb.insetLeft(), cb.insetTop(), cb.cw(), innerH};
                cb.add(new PendingOof(b, a[0], a[1], a[2], a[3], fx, fy));
            }
            if (pass == 0) cb.addFrom(chunks, chunkY);
        }
    }

    /** 箱のグリッドの線が示す領域（子孫の箱も同じ）。 */
    @Override
    public float[] area(Style item) {
        GridPlacement.Placement pl = GridPlacement.Placement.of(item);
        float[] x = axis(pl.colStart(), pl.colEnd(), grid.cols, grid.explicitC, grid.leadC, colSizes, colOff, rtl ? g.pR : g.pL, padW);
        float[] y = axis(pl.rowStart(), pl.rowEnd(), grid.rows, grid.explicitR, grid.leadR, rowSizes, rowOff, g.pT, padH);
        if (rtl) x[0] = padW - x[0] - x[1]; // rtl の列は右の padding 端から数える
        return new float[]{g.bL + x[0], g.bT + y[0], x[1], y[1]};
    }

    /** 1 軸の {始点, 長さ}（padding の箱の始点から。§10.1）: 線が示す領域で、auto の側・グリッドに無い線の側は padding の箱の端。 */
    private static float[] axis(GridLines.Line start, GridLines.Line end, GridTracks.Template tracks, int explicit, int lead, float[] sizes,
                                float[] off, float padStart, float padLen) {
        int n = sizes.length;
        Integer a = GridPlacement.resolve(start, tracks, explicit, true), e = GridPlacement.resolve(end, tracks, explicit, false);
        if (a == null && e != null && start.span() > 0) a = e - start.span();
        if (e == null && a != null && end.span() > 0) e = a + end.span();
        if (a != null && e != null && e < a) {
            Integer t = a;
            a = e;
            e = t;
        }
        if (a != null && a.equals(e)) e = null; // 始点と同じ終点は捨てる（§8.3.1）
        if (a != null) a = tracks.mapLine(a) + lead; // 潰した auto-fit の線を写し、暗黙のグリッドの先頭からの番号へ
        if (e != null) e = tracks.mapLine(e) + lead;
        if (a != null && (a < 0 || a > n)) a = null;
        if (e != null && (e < 0 || e > n)) e = null;
        float from = a == null ? 0 : padStart + off[a];
        float to = e == null ? padLen : padStart + off[e] - (e > 0 ? GridFlow.gapAfter(sizes, e, off) : 0);
        return new float[]{from, Math.max(0, to - from)};
    }

    /** 静的位置を領域の中で揃える割合（0 / 0.5 / 1。§9.4）。 */
    private float selfFactor(Style item, boolean inline) {
        Alignment a = inline ? item.flexGrid.justifySelf : item.flexGrid.alignSelf;
        if (a == null || a == Alignment.AUTO) a = inline ? st.flexGrid.justifyItems : st.flexGrid.alignItems;
        if (a != null) a = a.positional();
        float f = switch (a == null ? Alignment.NORMAL : a) {
            case CENTER -> 0.5f;
            case END, SELF_END, FLEX_END, LAST_BASELINE -> 1;
            case RIGHT -> inline ? (rtl ? 0 : 1) : 0;
            case LEFT -> inline ? (rtl ? 1 : 0) : 0;
            default -> 0;
        };
        return inline && rtl ? 1 - f : f;
    }
}
