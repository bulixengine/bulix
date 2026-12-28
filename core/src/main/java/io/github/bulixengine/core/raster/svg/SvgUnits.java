package io.github.bulixengine.core.raster.svg;

import io.github.bulixengine.core.css.FontValues;
import io.github.bulixengine.core.css.LengthUnits;
import io.github.bulixengine.core.css.UnitBasis;
import io.github.bulixengine.core.kernel.style.CssUnits;
import io.github.bulixengine.core.text.model.FontStyle;

/**
 * SVG の値（属性と CSS の宣言）を数にする口（M9-9A）。換算は {@link LengthUnits}・{@link FontValues}・{@link CssUnits} だけが行い、ここは SVG の
 * 要素の基準を決める。
 *
 * <p>SVG の中の要素は文書のスタイルの算出を通らず、描くときに自分の小さなカスケードで値を決める。そのため、単位を px にする所が、
 * スタイルの段のほかに SVG の描き手だけは残る。</p>
 *
 * <p>LIMITATION(制約): 基準は SVG の中だけで閉じる。{@code rem} は 16px、ビューポートの単位は長さの割合と同じ領域に対して解き、文書の
 * 字の大きさとビューポートを受け取らない。</p>
 */
final class SvgUnits {
    private SvgUnits() { }

    /** 字の大きさの初期値（px）。 */
    static final double FONT_SIZE = 16;

    /** 要素の字の大きさを読まない所（幾何の属性・{@code <mask>} の領域など）の基準。ビューポートの単位は読めない値になる。 */
    static final UnitBasis INITIAL = UnitBasis.initial(Float.NaN, Float.NaN);

    /** 字の大きさ {@code fontPx}・長さの割合の領域 {@code vpW × vpH} の要素の基準。 */
    static UnitBasis basis(double vpW, double vpH, double fontPx) {
        return UnitBasis.of((float) vpW, (float) vpH, fontPx, (float) FONT_SIZE);
    }

    /** 宣言の値の字句の中の長さの単位を px にした字句（{@link LengthUnits#computed}）。 */
    static String computed(String value, UnitBasis basis) {
        return LengthUnits.computed(value, basis);
    }

    /** 絶対の単位 {@code unit} の {@code v} を px にする（基準の要る単位は NaN）。 */
    static double absolute(double v, String unit) {
        return LengthUnits.px(v, unit, null);
    }

    /**
     * {@code font-size} の値 {@code v} の px（null・読めない値・負は、継ぐ元の大きさ）。提示属性の単位の無い数は px、ほかは CSS と同じ換算
     * （{@link FontValues}。語・割合・単位・数式）。{@code parent} は継ぐ元の要素の基準。
     */
    static double fontSize(String v, UnitBasis parent) {
        if (v == null) return parent.fontSize();
        String t = v.trim();
        if (t.equalsIgnoreCase("initial")) return FONT_SIZE;
        double px = CssUnits.isPercentage(t) ? Double.NaN : CssUnits.ratio(t);
        if (Double.isNaN(px)) px = FontValues.sizePx(t, parent);
        return px >= 0 ? px : parent.fontSize();
    }

    /** {@code font-weight} の値 {@code v} の数（1〜1000）。{@code parent} は継ぐ元の値（null は {@code normal}）。 */
    static int fontWeight(String v, String parent) {
        return FontValues.weight(v, FontValues.weight(parent, FontStyle.NORMAL_WEIGHT));
    }

    /** 不透明度（{@code opacity}・{@code fill-opacity}・{@code stop-opacity} ほか。数か割合）を 0〜1 に。無い・読めないなら 1。 */
    static double alpha(String s) {
        return s == null ? 1 : clamp01(CssUnits.ratio(s));
    }

    static double clamp01(double v) {
        return Double.isNaN(v) ? 1 : Math.max(0, Math.min(1, v));
    }

    /** {@link #length(String, double, double, UnitBasis)} の、要素の字の大きさを読まない版。 */
    static double length(String s, double def, double ref) {
        return length(s, def, ref, INITIAL);
    }

    /** 長さ {@code s}（単位の無い数は px、割合は {@code ref} に対して、単位は {@code basis} で解く）。無い・読めないなら {@code def}。 */
    static double length(String s, double def, double ref, UnitBasis basis) {
        if (s == null) return def;
        String t = s.trim();
        double percent = CssUnits.percent(t);
        if (!Double.isNaN(percent)) return percent / 100 * ref;
        int at = CssUnits.unitStart(t);
        double v;
        try {
            v = Double.parseDouble(t.substring(0, at));
        } catch (NumberFormatException e) {
            return def;
        }
        if (at < t.length()) v = LengthUnits.px(v, t.substring(at), basis);
        return Double.isFinite(v) ? v : def;
    }
}
