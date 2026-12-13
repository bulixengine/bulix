package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.GridLines;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords.Alignment;
import com.nishiyu.enderframelib.core.css.model.Position;

import java.util.List;

/**
 * 包含ブロックがグリッドの容器である位置指定の箱を置く（CSS Grid 2 §10。M8-9 ③で {@link GridFlow} から分けた）。
 *
 * <p>包含ブロックはグリッドの線が示す領域（§10.1）で、子だけでなく子孫の箱（流れの子から持ち上がった静的位置）も同じ。auto の側・グリッドに
 * 無い線の側は padding の箱の端。グリッドが固定位置の箱の包含ブロック（{@code transform} ほか。{@code StyleFacts#containsFixed}）なら
 * {@code position: fixed} の箱も領域に置く。線は潰す前の番号で解き、{@code auto-fit} で潰した線の表（{@link GridTracks.Template#mapLine}）と
 * 前の暗黙のトラックの数で写す。</p>
 *
 * <p>何が壊れていたか: 以前は子だけを領域に置き（子孫は padding の箱）、{@code containsFixed} の容器の fixed の子も上へ渡し、潰した
 * {@code auto-fit} の線の名前を捨てて潰した後の番号で解いていた。</p>
 */
final class GridOutOfFlow {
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
     * 子の位置指定の箱 {@code children} と、流れの子から持ち上がった子孫の静的位置 {@code pend} を置き（{@code placed} へ足す）、上へ渡す
     * 箱を返す。包含ブロックでなければ子の静的位置は内容ボックス（{@code insetL}・{@code insetT}・{@code cw} × {@code innerH}）の中で揃える。
     */
    OutOfFlow.Pending[] place(List<BoxNode> children, List<OutOfFlow.Pending> pend, float insetL, float insetT, float cw, float innerH,
                              LayoutFragment prior, Anchors anchors, List<PlacedFragment> placed, LayoutSession s) {
        PriorChildren priors = PriorChildren.oof(prior, s); // 箱ごとに 1 つずつ置くが、前回の候補は 1 つの表から引く（M8-12）
        boolean containing = OutOfFlow.containsOutOfFlow(st);
        for (BoxNode b : children) {
            float fx = selfFactor(b.style, true), fy = selfFactor(b.style, false);
            if (containing && (b.style.box.position != Position.FIXED || st.facts.containsFixed)) { // 静的位置は領域の中で揃える
                float[] a = area(b.style);
                OutOfFlow.Pending p = new OutOfFlow.Pending(b, g.bL + a[0], g.bT + a[1], a[2], a[3], fx, fy);
                placed.addAll(List.of(OutOfFlow.layout(List.of(p), g.bL + a[0], g.bT + a[1], a[2], a[3], priors, anchors, s)));
            } else {
                pend.add(new OutOfFlow.Pending(b, insetL, insetT, cw, innerH, fx, fy));
            }
        }
        if (pend.isEmpty()) return null;
        OutOfFlow.Split sp = OutOfFlow.route(pend, st); // ここが包含ブロックの箱だけを置き、他は上へ渡す
        for (OutOfFlow.Pending p : sp.here()) { // 子孫も領域が包含ブロック（静的位置は持ち上がったまま）
            float[] a = area(p.box().style);
            placed.addAll(List.of(OutOfFlow.layout(List.of(p), g.bL + a[0], g.bT + a[1], a[2], a[3], priors, anchors, s)));
        }
        return sp.up();
    }

    /** 箱のグリッドの線が示す領域 {x, y, 幅, 高さ}（padding の箱の始点から）。 */
    private float[] area(Style item) {
        GridPlacement.Placement pl = GridPlacement.Placement.of(item);
        float[] x = axis(pl.colStart(), pl.colEnd(), grid.cols, grid.explicitC, grid.leadC, colSizes, colOff, rtl ? g.pR : g.pL, padW);
        float[] y = axis(pl.rowStart(), pl.rowEnd(), grid.rows, grid.explicitR, grid.leadR, rowSizes, rowOff, g.pT, padH);
        if (rtl) x[0] = padW - x[0] - x[1]; // rtl の列は右の padding 端から数える
        return new float[]{x[0], y[0], x[1], y[1]};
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
