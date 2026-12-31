package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.LineWidth;

/**
 * 段組の列の数・幅・間隔（CSS Multicol 1 §3: {@code column-count} と {@code column-width} の組み合わせ。{@code column-gap: normal} は 1em）と、段組の
 * スタイルを読む純粋関数（BX-419B。分け方は {@code ColumnFlow}）。
 */
public record Columns(int count, float width, float gap) {
    /**
     * 列 {@code col} の左端（内容ボックスの行の左から）。{@code direction: rtl} の容器は列を行の右から並べる（BX-307。CSS Multicol 1 §2:
     * 列は容器のインラインの向きに並ぶ）。
     */
    public float x(int col, boolean rtl) {
        return (rtl ? count - 1 - col : col) * (width + gap);
    }

    /** 段組の容器か（{@code column-count} か {@code column-width} が auto でない）。 */
    public static boolean declared(Style st) {
        return st.rare != null && (count(st) > 0 || !auto(st.rare.columnWidth));
    }

    private static boolean auto(long v) {
        return !CssLength.isDeclared(v) || CssLength.isKeyword(v);
    }

    private static int count(Style st) {
        long v = st.rare.columnCount;
        if (!Style.hasInteger(v)) return 0; // auto は 0
        return (int) Math.max(0, Math.min(1000, v));
    }

    /** 内容ボックスの幅 {@code cw} での列の数・幅・間隔（§3）。 */
    public static Columns of(Style st, float cw, SizingContext s) {
        int count = count(st);
        float width = auto(st.rare.columnWidth) ? 0
                : Math.max(0, CssLength.resolve(st.rare.columnWidth, st.rare.exprs, 0));
        long g = st.flexGrid.columnGap;
        float gap = auto(g) ? st.fontSizePx() : BoxGeometry.gap(st, g, cw, s);
        gap = Math.max(0, gap);
        if (!Float.isFinite(cw)) return new Columns(Math.max(1, count), width > 0 ? width : 0, gap);
        int n;
        if (width <= 0) {
            n = Math.max(1, count);
        } else {
            int fit = Math.max(1, (int) Math.floor((cw + gap) / (width + gap) + 1e-4));
            n = count > 0 ? Math.min(count, fit) : fit;
        }
        return new Columns(n, Math.max(0, (cw - (n - 1) * gap) / n), gap);
    }

    /** {@code column-span: all} の、流れの中のブロック水準の子か。 */
    public static boolean spanner(BoxNode child) {
        if (child == null || child.style.rare == null || child.style.rare.columnSpan != PropertyKeywords.ColumnSpan.ALL) return false;
        return child.kind.blockLevel() && !child.outOfFlowPositioned() && !FloatSpace.isFloat(child) && !child.generated();
    }

    /** {@code column-rule} の幅（線の種類が none・hidden なら 0）。 */
    public static float ruleWidth(Style st, SizingContext s) {
        BorderStyle bs = st.rare.columnRuleStyle;
        if (bs == null || bs == BorderStyle.NONE || bs == BorderStyle.HIDDEN) return 0;
        long v = st.rare.columnRuleWidth;
        if (!CssLength.isDeclared(v)) return LineWidth.MEDIUM_PX; // 線の種類だけが @keyframes で付いた（語は算出で px にしてある）
        if (CssLength.isKeyword(v)) return 0;
        float w = Math.max(0, CssLength.resolve(v, st.rare.exprs, 0));
        return w > 0 && w < 1 ? 1 : (float) Math.floor(w); // 枠線の幅と同じく画素へ寄せる（0 より大きく 1 未満は 1、それ以上は切り捨て）
    }

    /** 段組の容器の内在サイズ（内容ボックス。中身の {@code min} / {@code max} から）: max-content は列の数だけ並べた幅。 */
    public static MinMaxSizes minMax(Style st, float min, float max, SizingContext s) {
        Columns c = of(st, Float.NaN, s);
        float w = Math.max(max, c.width);
        int n = count(st) > 0 ? count(st) : 1;
        float lo = c.width > 0 ? Math.min(min, c.width) : min;
        return new MinMaxSizes(lo, n * w + (n - 1) * c.gap);
    }
}
