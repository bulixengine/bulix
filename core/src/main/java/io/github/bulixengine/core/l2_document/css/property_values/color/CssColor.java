package io.github.bulixengine.core.l2_document.css.property_values.color;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import java.util.Locale;

/**
 * 色の算出値のうち {@code rgb()} の形で書けないもの（CSS Color 4 §4.6・§15、CSS Color 5 §2・§4。BX-317B）。
 *
 * <p>描画は従来どおり ARGB（sRGB へ写した値）を読む。この型は算出値の書き出し（{@code getComputedStyle}）のために、色空間・
 * 範囲外の成分・欠けた成分（{@code none}）・アルファの欠けを保つ。{@code rgb()}・{@code hsl()}・{@code hwb()}・名前・16 進
 * （以前の書き方の sRGB）は {@link #of} が null を返し、呼び手は ARGB を {@code rgb()} で書く。</p>
 *
 * <ul>
 *   <li>{@code color(<space> …)} は同じ空間（{@code xyz} は {@code xyz-d65}）、{@code lab()}・{@code lch()}・{@code oklab()}・
 *       {@code oklch()} は同じ関数で書く。</li>
 *   <li>相対色の {@code rgb(from …)}・{@code hsl(from …)}・{@code hwb(from …)} と、補間空間が {@code hsl}・{@code hwb} の
 *       {@code color-mix()} は {@code color(srgb …)} で書く。ほかの {@code color-mix()} は補間空間で書く。</li>
 *   <li>素の {@code currentcolor} は算出値でも語のまま（群の {@code currentColors} の印。CSS Color 4 §4.3）で、ここでは扱わない
 *       （null）。色の関数の中の {@code currentcolor} は算出で要素の色に置き換えてから来る（BX-328）。</li>
 * </ul>
 */
public final class CssColor {

    private final ColorValue value;

    private CssColor(ColorValue value) {
        this.value = value;
    }

    /** 書いた値 {@code text} の算出値。以前の書き方の sRGB・解けない値・{@code currentcolor} を含む値は null。 */
    public static CssColor of(String text) {
        return of(text, null);
    }

    /** {@link #of(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。 */
    public static CssColor of(String text, java.util.List<CssSyntax.ComponentValue> values) {
        if (text == null || !mayNeedSpace(text)) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(text, values));
        if (values.size() != 1 || !(values.getFirst() instanceof CssSyntax.Function f)) return null;
        if (text.toLowerCase(Locale.ROOT).contains("currentcolor")) return null;
        ColorValue v = ColorFunctions.parseFunction(f);
        if (v == null) return null;
        // 以前の書き方の空間（hsl・hwb。相対色と補間空間）の結果は sRGB の color() で書く
        if (v.space() == ColorSpace.HSL || v.space() == ColorSpace.HWB) v = ColorSpaces.convert(v, ColorSpace.SRGB);
        return new CssColor(v);
    }

    /** 関数の名前の頭だけを見て、以前の書き方の sRGB（ほとんどの色）を字句に分けずに除く。 */
    private static boolean mayNeedSpace(String text) {
        int i = 0;
        int n = text.length();
        while (i < n && Character.isWhitespace(text.charAt(i))) i++;
        int open = text.indexOf('(', i);
        if (open < 0) return false;
        String head = text.substring(i, open).toLowerCase(Locale.ROOT);
        return switch (head) {
            case "color", "color-mix", "lab", "lch", "oklab", "oklch" -> true;
            case "rgb", "rgba", "hsl", "hsla", "hwb" -> { // 相対色（rgb(from …)）だけ
                int j = open + 1;
                while (j < n && Character.isWhitespace(text.charAt(j))) j++;
                yield text.regionMatches(true, j, "from", 0, 4);
            }
            default -> false;
        };
    }

    /** sRGB へ写した ARGB（描画が読む値）。 */
    int argb() {
        return value.toArgb();
    }

    /** 算出値の書き方（CSS Color 4 §15.4・§15.5）。 */
    public String cssText() {
        StringBuilder sb = new StringBuilder(48);
        ColorSpace s = value.space();
        boolean fn = s == ColorSpace.LAB || s == ColorSpace.LCH || s == ColorSpace.OKLAB || s == ColorSpace.OKLCH;
        if (fn) sb.append(s.id).append('(');
        else sb.append("color(").append(s.id).append(' ');
        component(sb, value.c0()).append(' ');
        component(sb, value.c1()).append(' ');
        component(sb, value.c2());
        double a = value.alpha();
        if (Double.isNaN(a)) sb.append(" / none");
        else if (a < 1) sb.append(" / ").append(CssNumbers.trimmed(Math.max(0, a), 6));
        return sb.append(')').toString();
    }

    private static StringBuilder component(StringBuilder sb, double v) {
        return Double.isNaN(v) ? sb.append("none") : sb.append(CssNumbers.trimmed(v, 6));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CssColor c && c.value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return cssText();
    }
}
