package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;

/** 位置指定のインセット（{@code left}・{@code right}・{@code top}・{@code bottom}）を、組んでいる流れの論理の辺で px にする純粋関数。 */
public final class Insets {
    private Insets() { }
    /**
     * {@code position: relative} のずれ {dx, dy}（ずれなしなら null）。{@code cbw}, {@code cbh} は % の基準。行の中のインライン要素の箱は
     * 断片を持たないので、行を組む側が包含ブロック（行の持ち主の内容ボックス）の基準で直接引く（{@code InlineLineBuilder}。BX-322 ⓪）。
     */
    public static float[] relative(Style st, float cbw, float cbh, SizingContext s) {
        if (st.box.position != Position.RELATIVE) return null;
        int wm = s.writingMode();
        float l = px(st, LogicalBox.inset(st, LogicalBox.LEFT, wm), cbw, s), r = px(st, LogicalBox.inset(st, LogicalBox.RIGHT, wm), cbw, s);
        float t = px(st, LogicalBox.inset(st, LogicalBox.TOP, wm), cbh, s), b = px(st, LogicalBox.inset(st, LogicalBox.BOTTOM, wm), cbh, s);
        float dx = !Float.isNaN(l) ? l : !Float.isNaN(r) ? -r : 0;
        float dy = !Float.isNaN(t) ? t : !Float.isNaN(b) ? -b : 0;
        return dx == 0 && dy == 0 ? null : new float[]{dx, dy};
    }

    /** インセット（{@code left} など）を px へ（auto・宣言なし・基準の無い % は NaN）。 */
    public static float px(Style st, long v, float base, SizingContext s) {
        if (!CssLength.isDeclared(v) || CssLength.isAuto(v) || CssLength.isKeyword(v)) return Float.NaN;
        if (CssLength.hasPercent(v, st.box.exprs) && !Float.isFinite(base)) return Float.NaN;
        return LayoutUnit.snap(st.boxPx(v, Float.isFinite(base) ? base : 0));
    }
}
