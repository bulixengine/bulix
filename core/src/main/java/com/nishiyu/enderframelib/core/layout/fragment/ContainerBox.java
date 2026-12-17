package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;

/**
 * flex と grid の容器が項目を組む前に決める寸法（M6a-7 C4。以前は {@link FlexFlow} と {@link GridFlow} が同じ前置きを 1 つずつ持っていた）。
 * 幅と auto の余白・ブロックの大きさは共通のサイジング核（{@link BoxSizing}）、fieldset の描画される legend は {@link FieldsetLegend} が
 * 決め、ここは両者を内容ボックスの寸法へつなぐだけ。主軸・トラックの決め方と内容の高さの挟み方は各組み方に残す。
 *
 * @param g      容器の余白・枠線・padding
 * @param width  容器の border-box の幅
 * @param marginLeft 左の余白（auto を解決した値）
 * @param cw     内容ボックスの幅
 * @param bs     ブロックの大きさ（固定の高さと aspect-ratio の下限）
 * @param legend fieldset の描画される legend（無ければ null）
 * @param lp     置いた legend（無ければ null）
 * @param spill  legend が上の枠線からはみ出して中身を押し下げる量
 * @param ch     内容ボックスの高さ（不定なら NaN）
 */
record ContainerBox(BoxGeometry g, float width, float marginLeft, float cw, BoxSizing.Block bs,
                    BoxNode legend, FieldsetLegend.Placed lp, float spill, float ch) {

    static ContainerBox of(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        BoxGeometry g = new BoxGeometry(node.style, space.edgeBase(), s);
        BoxSizing.Inline in = BoxSizing.inFlowWidth(node, space, g, s); // 幅と auto の余白（共通のサイジング核。M8-1）
        float w = in.width();
        float cw = Math.max(0, w - g.hdec());
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, g, w, true, s); // aspect-ratio の高さは内容の高さの下限
        BoxNode legend = FieldsetLegend.of(node);
        FieldsetLegend.Placed lp = legend == null ? null : FieldsetLegend.place(legend, g, cw, prior, s);
        float spill = lp == null ? 0 : lp.spill();
        float fixedH = bs.fixed();
        float ch = Float.isNaN(fixedH) ? Float.NaN : Math.max(0, fixedH - g.vdec() - spill);
        return new ContainerBox(g, w, in.marginLeft(), cw, bs, legend, lp, spill, ch);
    }

    /** 内容ボックスの左上（border-box から）の x。 */
    float insetLeft() {
        return g.bL + g.pL;
    }

    /** 内容ボックスの左上（border-box から）の y。legend のはみ出しの分だけ下がる。 */
    float insetTop() {
        return g.bT + g.pT + spill;
    }

    /** 流れの外に置いた断片 {@code oof} の先頭へ、置いた legend を足す（legend が無ければそのまま）。 */
    PlacedFragment[] withLegend(PlacedFragment[] oof) {
        return lp == null ? oof : OutsideMarker.prepend(lp.frag(), oof);
    }
}
