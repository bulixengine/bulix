package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.css.computed_style.BoxGeomStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;

/**
 * 箱のスタイルの物理のプロパティを、組んでいる流れの書字方向の論理の軸で読む口（BX-307。旧 {@code DerivedStyles.verticalAxisStyle} の
 * スタイルの作り直し〔{@code Map} へ書き出して名前を入れ替えて読み直す〕の代わり）。レイアウトは横書きの名前（幅・上の余白など）で
 * 論理の値を引く: 幅はインラインの寸法、上はブロックの始め、左は行の左（line-left）。状態を持たない関数だけで、横書きでは型付きの欄を
 * そのまま返す。
 *
 * <p>辺の対応（論理の上・右・下・左 → 物理の辺）: 横書きはそのまま、{@code vertical-rl}・{@code sideways-rl} は右・下・左・上、
 * {@code vertical-lr} は左・下・右・上、{@code sideways-lr} は左・上・右・下（{@code WritingModeConverter} の写しと同じ向き）。</p>
 */
public final class LogicalBox {
    private LogicalBox() { }

    /** 辺の添字。 */
    public static final int TOP = 0, RIGHT = 1, BOTTOM = 2, LEFT = 3;

    /** {@code PERM[座標の写し方][論理の辺]} = 物理の辺。 */
    private static final int[][] PERM = {
            {TOP, RIGHT, BOTTOM, LEFT},   // 横書き
            {RIGHT, BOTTOM, LEFT, TOP},   // vertical-rl・sideways-rl
            {LEFT, BOTTOM, RIGHT, TOP},   // vertical-lr
            {RIGHT, BOTTOM, LEFT, TOP},   // （sideways-rl は vertical-rl に畳む）
            {LEFT, TOP, RIGHT, BOTTOM}};  // sideways-lr

    /** 書字方向 {@code wm} の論理の辺 {@code side} が指す物理の辺。 */
    public static int physicalSide(int wm, int side) {
        return PERM[WritingModes.coordinates(wm)][side];
    }

    public static long width(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.height : st.box.width; }

    public static long height(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.width : st.box.height; }

    public static long minWidth(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.minHeight : st.box.minWidth; }

    public static long maxWidth(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.maxHeight : st.box.maxWidth; }

    public static long minHeight(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.minWidth : st.box.minHeight; }

    public static long maxHeight(Style st, int wm) { return WritingModes.isVertical(wm) ? st.box.maxWidth : st.box.maxHeight; }

    /** 論理の幅（インラインの寸法）が auto か。 */
    static boolean widthAuto(Style st, int wm) { return WritingModes.isVertical(wm) ? st.facts.heightAuto : st.facts.widthAuto; }

    /** 論理の高さ（ブロックの寸法）が auto か。 */
    static boolean heightAuto(Style st, int wm) { return WritingModes.isVertical(wm) ? st.facts.widthAuto : st.facts.heightAuto; }

    static Overflow overflowX(Style st, int wm) { return WritingModes.isVertical(wm) ? st.facts.overflowY : st.facts.overflowX; }

    static Overflow overflowY(Style st, int wm) { return WritingModes.isVertical(wm) ? st.facts.overflowX : st.facts.overflowY; }

    /** {@code aspect-ratio} のインライン / ブロックの比（無ければ NaN）。縦書きでは物理の比の逆数。 */
    static float aspectRatio(Style st, int wm) {
        var r = st.box.aspectRatio;
        if (r == null) return Float.NaN;
        float v = r.value();
        return WritingModes.isVertical(wm) && v > 0 ? 1f / v : v;
    }

    /** 論理の辺 {@code side} の余白。 */
    public static long margin(Style st, int side, int wm) {
        BoxGeomStyle b = st.box;
        return switch (physicalSide(wm, side)) {
            case TOP -> b.marginTop;
            case RIGHT -> b.marginRight;
            case BOTTOM -> b.marginBottom;
            default -> b.marginLeft;
        };
    }

    /** 論理の辺 {@code side} の padding。 */
    public static long padding(Style st, int side, int wm) {
        BoxGeomStyle b = st.box;
        return switch (physicalSide(wm, side)) {
            case TOP -> b.paddingTop;
            case RIGHT -> b.paddingRight;
            case BOTTOM -> b.paddingBottom;
            default -> b.paddingLeft;
        };
    }

    /** 論理の辺 {@code side} の枠線の幅。 */
    public static long borderWidth(Style st, int side, int wm) {
        BoxGeomStyle b = st.box;
        return switch (physicalSide(wm, side)) {
            case TOP -> b.borderTopWidth;
            case RIGHT -> b.borderRightWidth;
            case BOTTOM -> b.borderBottomWidth;
            default -> b.borderLeftWidth;
        };
    }

    /** 論理の辺 {@code side} の枠線の種類（{@code border-*-style}）。 */
    public static BorderStyle borderStyle(Style st, int side, int wm) {
        BoxGeomStyle b = st.box;
        return switch (physicalSide(wm, side)) {
            case TOP -> b.borderTopStyle;
            case RIGHT -> b.borderRightStyle;
            case BOTTOM -> b.borderBottomStyle;
            default -> b.borderLeftStyle;
        };
    }

    /** 論理の辺 {@code side} のオフセット（{@code top} ほか）。 */
    public static long inset(Style st, int side, int wm) {
        BoxGeomStyle b = st.box;
        return switch (physicalSide(wm, side)) {
            case TOP -> b.top;
            case RIGHT -> b.right;
            case BOTTOM -> b.bottom;
            default -> b.left;
        };
    }
}
