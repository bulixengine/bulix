package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.LineWidth;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.NumericValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import java.util.Locale;

/**
 * 補間の端の型付きの値（BX-329 ③ の 1）: 算出値の字句を、プロパティの型（{@link PropertyRegistry} の宣言）に沿って 1 度だけ読んだ値。色は ARGB、
 * 数・整数は数、長さは数と単位（{@code thin}・{@code medium}・{@code thick} の枠の幅は px）、それ以外（影・変形・図形などの複合値）は字句のまま
 * {@link CompoundInterpolator} が補間する。
 *
 * <p>遷移・キーフレームの段の端は、補間を始める・段を読むときにこの値にし、フレームごとに字句を読み直さない（以前は {@code ValueInterpolator} が
 * 標本のたびに両端の字句を読んだ）。補間の規則（{@link #mix}）は 1 か所で、字句を受ける {@link ValueInterpolator#interpolate} もここを通る。</p>
 *
 * <p>補間できない組（キーワードと長さ、{@code auto}、{@code currentcolor} など）は {@link #mix} が null を返し、呼び出し側が離散的に
 * （進行度 0.5 で切り替えて）扱う。不変。</p>
 */
public final class MotionValue {
    private static final byte NONE = 0, COLOR = 1, NUMBER = 2, INTEGER = 3, LENGTH = 4, COMPOUND = 5;

    private final byte type;
    /** 前後の空白を除いた字句（補間の外の端・離散的な切り替えはこれを返す）。 */
    private final String text;
    /** 型に沿って読めたか（色・数・単純な長さ）。 */
    private final boolean typed;
    private final double number;
    /** 長さの単位（小文字。単位の無い 0 は空）。 */
    private final String unit;
    private final int argb;
    private MotionValue(byte type, String text, boolean typed, double number, String unit, int argb) {
        this.type = type;
        this.text = text;
        this.typed = typed;
        this.number = number;
        this.unit = unit;
        this.argb = argb;
    }

    /** プロパティ {@code property} の値 {@code text} を読む（{@code text} が null なら null）。 */
    public static MotionValue of(String property, String text) {
        if (text == null) return null;
        String s = text.trim();
        PropertyRegistry.Property declared = PropertyRegistry.get(property);
        if (declared == null || !declared.animatable()) return new MotionValue(NONE, s, false, 0, "", 0);
        return switch (declared.type()) {
            case COLOR -> {
                long argb = ColorParser.interpolableArgb(s);
                boolean ok = argb != ColorParser.INVALID;
                yield new MotionValue(COLOR, s, ok, 0, "", ok ? (int) argb : 0);
            }
            case NUMBER, INTEGER -> {
                double v = NumericValues.ratio(s);
                boolean ok = !Double.isNaN(v);
                yield new MotionValue(declared.type() == PropertyRegistry.ValueType.INTEGER ? INTEGER : NUMBER, s, ok, ok ? v : 0, "", 0);
            }
            case LENGTH, LENGTH_PERCENTAGE -> length(property, s);
            case LIST, OTHER -> new MotionValue(COMPOUND, s, false, 0, "", 0);
            default -> new MotionValue(NONE, s, false, 0, "", 0);
        };
    }

    /** 長さ（数と単位。線の幅の語は px。{@link LineWidth#keywordPx}）。読めなければ型付きでない長さ（{@code calc()} ほかは補間のときに字句で混ぜる）。 */
    private static MotionValue length(String property, String s) {
        float line = property.endsWith("-width") ? LineWidth.keywordPx(LineWidth.keyword(s)) : Float.NaN;
        if (!Float.isNaN(line)) s = UnitText.px(line);
        int end = numberEnd(s);
        if (end < 0) return new MotionValue(LENGTH, s, false, 0, "", 0);
        double v;
        try {
            v = Double.parseDouble(s.substring(0, end));
        } catch (NumberFormatException e) {
            return new MotionValue(LENGTH, s, false, 0, "", 0);
        }
        String unit = s.substring(end).toLowerCase(Locale.ROOT);
        return new MotionValue(LENGTH, s, true, v, unit, 0);
    }

    /**
     * 字句 {@code s} が「数＋単位」（{@code 12px}・{@code 50%}・単位なしの {@code 0}）なら数の終わりの位置、そうでなければ -1（指数表記
     * {@code 1e3px} は単位の文字と区別できないので読まない）。
     */
    private static int numberEnd(String s) {
        int i = 0;
        int n = s.length();
        if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
        int digitsStart = i;
        boolean nonZero = false;
        while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
            if (s.charAt(i) >= '1' && s.charAt(i) <= '9') nonZero = true;
            i++;
        }
        if (i == digitsStart) return -1;
        int end = i;
        if (end == n) return nonZero ? -1 : end; // 単位の無い数は 0 だけ
        if (n - end == 1 && s.charAt(end) == '%') return end;
        for (int j = end; j < n; j++) if (!Character.isLetter(s.charAt(j))) return -1;
        return end;
    }

    /** 読んだ字句（前後の空白を除く）。 */
    public String text() {
        return text;
    }

    /** 読めた色（色として読めたときだけ意味を持つ）。 */
    public int argb() {
        return argb;
    }

    /** 読めた数・長さの数（数・単純な長さとして読めたときだけ意味を持つ）。 */
    public double number() {
        return number;
    }

    /** 読めた長さの単位（小文字。単位の無い 0 と長さでない値は空）。 */
    public String unit() {
        return unit;
    }

    /**
     * 進行度 {@code t}（0 で {@code a}、1 で {@code b}。緩急を掛けた後の値で、範囲の外もそのまま外挿する）の値の字句。補間できない組なら null。
     * 両端は同じプロパティ {@code property} の値。
     */
    public static String mix(String property, MotionValue a, MotionValue b, double t) {
        if (a == null || b == null || a.type == NONE || a.type != b.type) return null;
        if (a.text.equals(b.text)) return b.text;
        return switch (a.type) {
            case COLOR -> !a.typed || !b.typed ? null : t <= 0 ? a.text : t >= 1 ? b.text
                    : ColorParser.format(ColorParser.SRGB.mix(a.argb, b.argb, t));
            case NUMBER -> !a.typed || !b.typed ? null : format(a.number + (b.number - a.number) * t);
            case INTEGER -> !a.typed || !b.typed ? null : Long.toString(Math.round(a.number + (b.number - a.number) * t));
            case LENGTH -> mixLength(a, b, t);
            case COMPOUND -> CompoundInterpolator.interpolate(property, a.text, b.text, t);
            default -> null;
        };
    }

    /** {@link #mix} が値を返す組か（進行度 0.5 で確かめる）。 */
    public static boolean interpolable(String property, MotionValue a, MotionValue b) {
        return mix(property, a, b, 0.5) != null;
    }

    private static String mixLength(MotionValue a, MotionValue b, double t) {
        if (a.typed && b.typed && (a.unit.equals(b.unit) || a.unit.isEmpty() || b.unit.isEmpty())) {
            // 単位なしの 0 は相手の単位の 0
            String unit = a.unit.isEmpty() ? b.unit : a.unit;
            return format(a.number + (b.number - a.number) * t) + unit;
        }
        if (!a.calcOperand() || !b.calcOperand()) return null;
        // 単位が違う（px と %、calc() を含む）ときは calc() で混ぜる。解くのは長さの解決の段。単位の無い 0 は calc() の中では数なので
        // 長さの 0 と書く（BX-329 ③。以前は「数 + 長さ」の型の合わない式になり、値ごと捨てられた）
        return "calc((" + a.lengthZero() + ") * " + format(1 - t) + " + (" + b.lengthZero() + ") * " + format(t) + ")";
    }

    /** {@code calc()} の中に置ける長さか（単純な長さか数式の関数）。補間で単位が合わないときだけ読む。 */
    private boolean calcOperand() {
        return numberEnd(text) >= 0 || isMathFunction(text);
    }

    private String lengthZero() {
        return typed && unit.isEmpty() ? "0px" : text;
    }

    private static boolean isMathFunction(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        return v.startsWith("calc(") || v.startsWith("min(") || v.startsWith("max(") || v.startsWith("clamp(");
    }

    /** 小数 4 桁まで、末尾の 0 を落とした文字列（指数表記にしない）。 */
    static String format(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return Long.toString((long) v);
        String s = CssNumbers.trimmed4(v);
        return s.equals("-0") ? "0" : s;
    }
}
