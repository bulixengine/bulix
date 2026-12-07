package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.LengthResolver.Dimension;
import com.nishiyu.enderframelib.core.css.LengthResolver.Metrics;
import com.nishiyu.enderframelib.core.css.LengthResolver.Quantity;

import java.util.List;
import java.util.Locale;

/**
 * 算出値の数式（{@code calc()}・{@code min()}・{@code clamp()} など）を簡約して書く（CSS Values 4 §10.10・§10.12。M7-2b）。
 *
 * <p>算出値の字句は相対の単位（{@code em} など）を px に置き換えてあるので、式の中が絶対の単位・割合・数だけなら値が決まる:
 * 長さだけなら {@code 30px}、割合だけなら {@code 10%}、数だけなら {@code 2}、長さと割合の和なら {@code calc(5% + 10px)}。
 * 割合と長さを {@code min()} などで混ぜた式（割合の基準が決まるまで値が決まらない）は書いたまま残す。値の範囲が 0 以上の
 * プロパティ（宣言の表の文法が長さと割合をすべて {@code [0,∞]} にしている）は、負の結果を 0 に丸める（§10.12）。以前は
 * {@code calc(10px - 0.5em)} を {@code calc(10px - 20px)} のまま返していた。</p>
 */
public final class CalcSimplifier {
    private CalcSimplifier() {}

    /** 割合の基準を決めずに評価する（割合は割合のまま）。 */
    private static final Metrics TYPED = new Metrics(Float.NaN, 0, 0, 16, 16, 0, 0, Float.NaN, Float.NaN);

    /** プロパティ {@code property} の算出値の字句 {@code value} の数式を簡約する。簡約できるものが無ければ {@code value} そのもの。 */
    public static String computed(String property, String value) {
        if (value == null || value.indexOf('(') < 0) return value;
        List<ComponentValue> values = CssSyntax.parseComponentValues(value);
        int[] copied = {0};
        Boolean[] nonNegative = {null};
        StringBuilder out = rewrite(property, value, values, null, copied, nonNegative);
        if (out == null) return value;
        return out.append(value, copied[0], value.length()).toString();
    }

    private static StringBuilder rewrite(String property, String text, List<ComponentValue> values, StringBuilder out,
                                         int[] copied, Boolean[] nonNegative) {
        for (ComponentValue v : values) {
            if (v instanceof CssSyntax.Function f) {
                String replacement = LengthResolver.isMathFunction(f.name()) ? simplify(f, text.substring(f.start(), f.end()), property, nonNegative) : null;
                if (replacement != null) {
                    if (out == null) out = new StringBuilder(text.length());
                    out.append(text, copied[0], f.start()).append(replacement);
                    copied[0] = f.end();
                } else if (!LengthResolver.isMathFunction(f.name())) {
                    out = rewrite(property, text, f.args(), out, copied, nonNegative);
                }
            } else if (v instanceof CssSyntax.Block b) {
                out = rewrite(property, text, b.body(), out, copied, nonNegative);
            }
        }
        return out;
    }

    /** 1 つの数式の簡約した字句。値が決まらない・相対の単位が残る・無限大や NaN になるなら null（書いたまま残す）。 */
    private static String simplify(CssSyntax.Function f, String source, String property, Boolean[] nonNegative) {
        if (!absoluteOnly(f.args())) return null;
        Quantity q = LengthResolver.evaluateMath(source, TYPED);
        if (q != null) {
            if (!Double.isFinite(q.value())) return null;
            double v = q.value();
            if (q.dimension() == Dimension.LENGTH || q.dimension() == Dimension.PERCENT) {
                if (v < 0 && nonNegative(property, nonNegative)) v = 0;
            }
            return switch (q.dimension()) {
                case NUMBER -> number(v);
                case LENGTH -> number(v) + "px";
                case PERCENT -> number(v) + "%";
                case ANGLE -> number(v) + "deg";
                case TIME -> number(v) + "s";
                case RESOLUTION -> number(v) + "dppx";
            };
        }
        // 割合と長さの和: 割合の基準を 3 通りに置いて、基準に線形なら「割合 + 長さ」に分ける
        Quantity q0 = LengthResolver.evaluateMath(source, TYPED.withPercentBase(0));
        Quantity q1 = LengthResolver.evaluateMath(source, TYPED.withPercentBase(100));
        Quantity q2 = LengthResolver.evaluateMath(source, TYPED.withPercentBase(200));
        if (q0 == null || q1 == null || q2 == null || q0.dimension() != Dimension.LENGTH) return null;
        double length = q0.value();
        double percent = q1.value() - q0.value();
        if (!Double.isFinite(length) || !Double.isFinite(percent)
                || Math.abs(q2.value() - q0.value() - 2 * percent) > 1e-6 * Math.max(1, Math.abs(percent))) {
            return null;
        }
        // 割合と長さの両方を書いた式は、係数が 0 でも両方の項を書く（calc(0% + 10px)。§10.10.1 の簡約は単位ごとに項をまとめるだけ）
        return "calc(" + number(percent) + "% " + (length < 0 ? "- " : "+ ") + number(Math.abs(length)) + "px)";
    }

    /** 式の中が絶対の長さの単位・割合・数・定数だけか（相対の単位は算出値の字句に残らないはずだが、残れば簡約しない）。 */
    private static boolean absoluteOnly(List<ComponentValue> values) {
        for (ComponentValue v : values) {
            if (v instanceof CssSyntax.Function f) {
                if (!LengthResolver.isMathFunction(f.name()) || !absoluteOnly(f.args())) return false;
            } else if (v instanceof CssSyntax.Block b) {
                if (!absoluteOnly(b.body())) return false;
            } else if (CssSyntax.tokenOf(v) instanceof Token t && t.is(Type.DIMENSION)) {
                String unit = t.unit().toLowerCase(Locale.ROOT);
                boolean absolute = !Float.isNaN(LengthResolver.absoluteToPixels(1f, unit));
                boolean other = switch (unit) {
                    case "deg", "grad", "rad", "turn", "s", "ms", "dppx", "x", "dpi", "dpcm" -> true;
                    default -> false;
                };
                if (!absolute && !other) return false;
            }
        }
        return true;
    }

    private static boolean nonNegative(String property, Boolean[] memo) {
        if (memo[0] == null) {
            PropertyRegistry.Property p = PropertyRegistry.get(property);
            memo[0] = p != null && p.grammar() != null && ValueGrammar.lengthsNonNegative(p.grammar().root());
        }
        return memo[0];
    }

    /** CSS の数の書き方（有効数字 6 桁。{@code -0} は {@code 0}）。 */
    private static String number(double v) {
        if (v == 0) return "0";
        double abs = Math.abs(v);
        int digits = abs >= 1e5 ? 0 : abs >= 1 ? 6 - (int) Math.floor(Math.log10(abs)) - 1 : 6;
        String s = CssNumbers.trimmed(v, Math.max(0, Math.min(7, digits)));
        return s.equals("-0") ? "0" : s;
    }
}
