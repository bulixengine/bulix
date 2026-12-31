package io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction.Jump;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code <easing-function>}（CSS Easing 2）を字句の木から {@link EasingFunction} へ読む 1 か所（BX-323B）。要素の
 * {@code animation-timing-function}・{@code transition-timing-function} と、{@code @keyframes} の段の {@code animation-timing-function} が
 * 同じ読み手を使う。字の大きさなどの文脈は算出の前に決まらないので、{@code calc()} の中の相対長さは既定の字の大きさで解く（数の符号の判定だけに
 * 現れる）。
 */
public final class Easings {
    private Easings() {}

    /** 1 つの緩急の字句 {@code text}。null・空・読めない指定は CSS の既定の {@code ease}。 */
    public static EasingFunction of(String text) {
        if (text == null || text.isBlank()) return EasingFunction.EASE;
        EasingFunction e = of(CssSyntax.trim(CssSyntax.parseComponentValues(text)));
        return e != null ? e : EasingFunction.EASE;
    }

    /** 1 つの緩急の列 {@code value}（前後の空白は無い）。読めなければ null。 */
    public static EasingFunction of(List<ComponentValue> value) {
        if (value.size() != 1) return null;
        ComponentValue v = value.getFirst();
        if (v instanceof CssSyntax.Function f) {
            List<List<ComponentValue>> args = CssSyntax.split(f.args(), Type.COMMA);
            return switch (f.name().toLowerCase(Locale.ROOT)) {
                case "cubic-bezier" -> bezier(args);
                case "steps" -> steps(args);
                case "linear" -> linear(args);
                default -> null;
            };
        }
        String word = CssSyntax.soleIdent(value);
        return word == null ? null : keyword(word);
    }

    private static EasingFunction keyword(String word) {
        return switch (word) {
            case "ease" -> EasingFunction.EASE;
            case "linear" -> EasingFunction.LINEAR;
            case "ease-in" -> EasingFunction.EASE_IN;
            case "ease-out" -> EasingFunction.EASE_OUT;
            case "ease-in-out" -> EasingFunction.EASE_IN_OUT;
            case "step-start" -> steps(1, Jump.START);
            case "step-end" -> steps(1, Jump.END);
            default -> null;
        };
    }

    /** {@code cubic-bezier(x1, y1, x2, y2)}。x は 0〜1（式の値は範囲に収める。CSS Values 4 §10.12）。 */
    private static EasingFunction bezier(List<List<ComponentValue>> args) {
        if (args.size() != 4) return null;
        double[] p = new double[4];
        for (int i = 0; i < 4; i++) {
            if (args.get(i).size() != 1) return null;
            double n = number(args.get(i).getFirst(), Type.NUMBER);
            if (Double.isNaN(n)) return null;
            boolean x = (i & 1) == 0;
            if (x && (n < 0 || n > 1) && !(args.get(i).getFirst() instanceof CssSyntax.Function)) return null;
            p[i] = x ? Math.clamp(n, 0d, 1d) : n;
        }
        String text = "cubic-bezier(" + CssNumbers.trimmed(p[0], 6) + ", " + CssNumbers.trimmed(p[1], 6) + ", " + CssNumbers.trimmed(p[2], 6)
                + ", " + CssNumbers.trimmed(p[3], 6) + ")";
        return EasingFunction.bezier(text, (float) p[0], (float) p[1], (float) p[2], (float) p[3]);
    }

    /** {@code steps(n[, 位置]?)}。式の {@code n} は近い整数へ丸めて下限（1。{@code jump-none} は 2）に収める。 */
    private static EasingFunction steps(List<List<ComponentValue>> args) {
        if (args.isEmpty() || args.size() > 2 || args.getFirst().size() != 1) return null;
        Jump jump = Jump.END;
        if (args.size() == 2) {
            String word = CssSyntax.soleIdent(args.get(1));
            if (word == null) return null;
            switch (word) {
                case "start", "jump-start" -> jump = Jump.START;
                case "end", "jump-end" -> jump = Jump.END;
                case "jump-none" -> jump = Jump.NONE;
                case "jump-both" -> jump = Jump.BOTH;
                default -> {
                    return null;
                }
            }
        }
        ComponentValue v = args.getFirst().getFirst();
        double n = number(v, Type.NUMBER);
        if (Double.isNaN(n)) return null;
        int least = jump == Jump.NONE ? 2 : 1;
        if (!(v instanceof CssSyntax.Function) && (n < least || n != Math.rint(n))) return null;
        return steps((int) Math.clamp(Math.round(n), least, 1_000_000L), jump);
    }

    private static EasingFunction steps(int count, Jump jump) {
        String position = switch (jump) {
            case START -> ", start";
            case END -> "";
            case NONE -> ", jump-none";
            case BOTH -> ", jump-both";
        };
        return EasingFunction.steps("steps(" + count + position + ")", count, jump);
    }

    /**
     * {@code linear( [ <number> && <percentage>{0,2} ]# )}（CSS Easing 2 §2.2.2）: 位置を 2 つ書いた点は同じ出力の 2 点、位置を省いた最初の点は
     * 0%・最後の点は 100%（前の位置が 100% を超えればその位置）、間の点は前後を等分する。位置は前の点より戻らない。
     */
    private static EasingFunction linear(List<List<ComponentValue>> args) {
        if (args.size() < 2) return null;
        float[] in = new float[args.size() * 2], out = new float[args.size() * 2];
        int n = 0;
        float largest = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < args.size(); i++) {
            double output = Double.NaN, first = Double.NaN, second = Double.NaN;
            boolean closed = false; // 位置の後に出力を読んだ（{@code 0% 1 50%} は無効。位置は続けて書く）
            for (List<ComponentValue> word : CssSyntax.splitOnWhitespace(args.get(i))) {
                if (word.size() != 1) return null;
                double value = number(word.getFirst(), Type.NUMBER);
                if (!Double.isNaN(value)) {
                    if (!Double.isNaN(output)) return null;
                    output = value;
                    closed = !Double.isNaN(first);
                    continue;
                }
                value = number(word.getFirst(), Type.PERCENTAGE);
                if (Double.isNaN(value) || closed) return null;
                if (Double.isNaN(first)) first = value;
                else if (Double.isNaN(second)) second = value;
                else return null;
            }
            if (Double.isNaN(output)) return null;
            float at;
            if (!Double.isNaN(first)) at = largest = Math.max((float) (first / 100d), largest);
            else if (i == 0) at = largest = 0f;
            else if (i == args.size() - 1) at = largest = Math.max(1f, largest);
            else at = Float.NaN; // 下で前後の間を等分する
            in[n] = at;
            out[n++] = (float) output;
            if (!Double.isNaN(second)) {
                in[n] = largest = Math.max((float) (second / 100d), largest);
                out[n++] = (float) output;
            }
        }
        for (int i = 1; i < n; i++) {
            if (!Float.isNaN(in[i])) continue;
            int end = i;
            while (Float.isNaN(in[end])) end++;
            float from = in[i - 1], step = (in[end] - from) / (end - i + 1);
            for (int k = i; k < end; k++) in[k] = from + step * (k - i + 1);
            i = end;
        }
        StringBuilder text = new StringBuilder("linear(");
        for (int i = 0; i < n; i++) {
            if (i > 0) text.append(", ");
            text.append(CssNumbers.trimmed(out[i], 5)).append(' ').append(CssNumbers.trimmed(in[i] * 100d, 5)).append('%');
        }
        return EasingFunction.piecewise(text.append(')').toString(), java.util.Arrays.copyOf(in, n), java.util.Arrays.copyOf(out, n));
    }

    /** {@code type}（{@code NUMBER} か {@code PERCENTAGE}）の字句か、その型の数式の値。型が違えば NaN。式の結果の NaN は 0（CSS Values 4 §10.12）。 */
    private static double number(ComponentValue v, Type type) {
        if (v instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.typeCheck(Map.of()));
            LengthResolver.Dimension wanted = type == Type.PERCENTAGE ? LengthResolver.Dimension.PERCENT : LengthResolver.Dimension.NUMBER;
            if (q == null || q.dimension() != wanted) return Double.NaN;
            return Double.isNaN(q.value()) ? 0d : q.value();
        }
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == type ? t.number() : Double.NaN;
    }
}
