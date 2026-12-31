package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.PlacedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;

/**
 * 上から組む歩き手（{@link Fragmenter}）が列に置く、箱の切り出した断片を作る部品（BX-309 ⑧）。断片の制約は全体の断片の制約に印
 * {@link BreakToken} を足したもの（表の枠線・サブグリッドの軸・器を消さない）で、中身は断片の上端からの座標へ移す。
 */
final class FragmentPiece {
    private FragmentPiece() {
    }

    /**
     * 中身を分ける箱 {@code f}（全体の断片の上端が列の座標 {@code origin}）の、上端 {@code o}（列の座標）・高さ {@code h} の断片。{@code inset} は
     * 断片が持つ上の辺、行は {@code [lineFrom, lineTo)}（無ければ負）、子は列の座標で置いた {@code kids}（無ければ null）。
     */
    static LayoutFragment box(LayoutFragment f, float origin, float o, float inset, float h, int lineFrom, int lineTo, PlacedFlow kids,
                              boolean resumed, boolean ends, PlacedFragment[] oof) {
        float base = origin + f.insetTop;
        LineFragment[] ls = null;
        if (lineFrom >= 0) {
            ls = new LineFragment[lineTo - lineFrom];
            for (int k = lineFrom; k < lineTo; k++) {
                LineFragment l = f.lines[k];
                ls[k - lineFrom] = l.at(l.x(), base + l.y() - o - inset);
            }
        }
        ChunkedFlow flow = null;
        if (kids != null) {
            for (int i = 0; i < kids.n(); i++) kids.y()[i] = LayoutUnit.snap(kids.y()[i] - o - inset);
            flow = kids.flow(f.space);
        }
        return LayoutFragment.slice(f, new BreakToken(resumed, !ends), LayoutUnit.snap(h)).inset(f.insetLeft, inset).flow(flow).lines(ls).placed(oof).build();
    }

    /** 高さで切る分けない箱 {@code c} の、列の座標 {@code [t0, b)} の断片。 */
    static LayoutFragment leaf(LayoutFragment c, float t0, float b, boolean resumed, boolean carries, PlacedFragment[] oof) {
        return LayoutFragment.slice(c, new BreakToken(resumed, carries), LayoutUnit.snap(Math.max(0, b - t0))).inset(c.insetLeft, 0).placed(oof).build();
    }
}
