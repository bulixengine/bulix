package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * SVG の値（属性と CSS の宣言）を数にする口（BX-399A）。換算は {@link LengthUnits}・{@link FontValues}・{@link CssUnits} だけが行い、要素の基準は
 * 呼び手（{@link SvgStyle}）が渡す。
 *
 * <p>SVG の中の要素は文書のスタイルの算出を通らず、描くときに自分の小さなカスケードで値を決める。そのため、単位を px にする所が、
 * スタイルの段のほかに SVG の描き手だけは残る。基準は文書から受け取る（{@link io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext}。BX-399B）。</p>
 */
final class SvgUnits {
    private SvgUnits() { }

    /** 宣言の値の字句の中の長さの単位を px にした字句（{@link LengthUnits#computed}）。 */
    static String computed(String value, Supplier<UnitBasis> basis) {
        return value == null ? null : LengthUnits.computed(value, basis.get());
    }

    /** 空白（{@code commas} ならカンマでも）で並べた値を分ける。数式などの括弧の中では分けない。 */
    static List<String> split(String list, boolean commas) {
        List<String> out = new ArrayList<>();
        int depth = 0, from = -1;
        for (int i = 0, n = list.length(); i <= n; i++) {
            char c = i < n ? list.charAt(i) : ' ';
            if (c == '(') depth++;
            else if (c == ')') depth--;
            boolean gap = i == n || depth <= 0 && (Character.isWhitespace(c) || commas && c == ',');
            if (!gap && from < 0) from = i;
            if (gap && from >= 0) {
                out.add(list.substring(from, i));
                from = -1;
            }
        }
        return out;
    }

    /** 絶対の単位 {@code unit} の {@code v} を px にする（基準の要る単位は NaN）。 */
    static double absolute(double v, String unit) {
        return LengthUnits.px(v, unit, null);
    }

    /**
     * {@code font-size} の値 {@code v} の px（読めない値・負は、継ぐ元の大きさ）。提示属性の単位の無い数は px、ほかは CSS と同じ換算
     * （{@link FontValues}。語・割合・単位・数式）。{@code parent} は継ぐ元の要素の基準。
     */
    static double fontSize(String v, UnitBasis parent) {
        String t = v.trim();
        double px = CssUnits.isPercentage(t) ? Double.NaN : CssUnits.ratio(t);
        if (Double.isNaN(px)) px = FontValues.sizePx(t.equalsIgnoreCase("initial") ? "medium" : t, parent);
        return px >= 0 ? px : parent.fontSize();
    }

    /** {@code font-weight} の値 {@code v} の数（1〜1000）。{@code parent} は継ぐ元の値。 */
    static int fontWeight(String v, int parent) {
        return FontValues.weight(v, parent);
    }

    /** 不透明度（{@code opacity}・{@code fill-opacity}・{@code stop-opacity} ほか。数か割合）を 0〜1 に。無い・読めないなら 1。 */
    static double alpha(String s) {
        return s == null ? 1 : clamp01(CssUnits.ratio(s));
    }

    static double clamp01(double v) {
        return Double.isNaN(v) ? 1 : Math.max(0, Math.min(1, v));
    }

    /**
     * 長さ {@code s}（単位の無い数は px、割合は {@code ref} に対して、単位は {@code basis} で解く。数式も読む）。無い・読めないなら {@code def}。
     * 要素の基準は、要る単位のときだけ引く。
     */
    static double length(String s, double def, double ref, Supplier<UnitBasis> basis) {
        if (s == null) return def;
        String t = s.trim();
        double percent = CssUnits.percent(t);
        if (!Double.isNaN(percent)) return percent / 100 * ref;
        double v;
        if (t.endsWith(")")) {
            v = LengthUnits.math(t, ref, basis.get());
        } else {
            int at = CssUnits.unitStart(t);
            try {
                v = Double.parseDouble(t.substring(0, at));
            } catch (NumberFormatException e) {
                return def;
            }
            if (at < t.length()) v = LengthUnits.px(v, t.substring(at), basis.get());
        }
        return Double.isFinite(v) ? v : def;
    }
}
