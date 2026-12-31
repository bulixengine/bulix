package io.github.bulixengine.core.l2_document.css.property_values.text_and_font;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l1_base.primitives.css_units.KeywordMatch;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * {@code font-size} と {@code font-weight} の値（語・割合・単位・数式）を数にする、ただ 1 つの所。基準は継ぐ元の値で、文書の要素なら親
 * （{@code ValueComputer}）、{@code <canvas>} の {@code font} なら canvas の要素（{@code FontShorthand}）、SVG の中なら SVG の親の要素。単位の換算は
 * {@link LengthUnits}。
 *
 * <p>何が壊れていたか: 同じ換算が 4 か所に写されていた。{@code <canvas>} は {@code em}・{@code rem} を 16px に決め打ちし、{@code lighter} を
 * 300（ほかは 100）にした。SVG は {@code large} も {@code 150%} も読めなかった。</p>
 */
public final class FontValues {
    private FontValues() { }

    /** 大きさの語（CSS Fonts 4 §2.5.1 の、{@code medium} = 16px の表）。 */
    private static final Map<String, Float> ABSOLUTE_SIZES = Map.of(
            "xx-small", 9f, "x-small", 10f, "small", 13f, "medium", 16f,
            "large", 18f, "x-large", 24f, "xx-large", 32f, "xxx-large", 48f);
    /** {@code smaller} / {@code larger} の比率。 */
    private static final float RELATIVE_SIZE_RATIO = 1.2f;

    /** 継ぐ元の大きさに依らない語（{@code medium} ほか）か。 */
    public static boolean isAbsoluteSize(String word) {
        return ABSOLUTE_SIZES.containsKey(word.trim().toLowerCase(Locale.ROOT));
    }

    /** {@code font-size} の値 {@code value} の px。{@code parent} は継ぐ元の基準（{@code %}・{@code em}・{@code lh} ほか）。読めなければ NaN。 */
    public static double sizePx(String value, UnitBasis parent) {
        return sizePx(value, null, (float) parent.fontSize(), () -> parent);
    }

    /** {@link #sizePx(String, UnitBasis)} の、読んだ値 {@code values}（null なら字句から読む）と、要るときだけ組む基準 {@code basis} の版。 */
    public static double sizePx(String value, List<ComponentValue> values, float parentPx, Supplier<UnitBasis> basis) {
        String word = value.trim().toLowerCase(Locale.ROOT);
        Float absolute = ABSOLUTE_SIZES.get(word);
        if (absolute != null) return absolute;
        if (word.equals("smaller")) return parentPx / RELATIVE_SIZE_RATIO;
        if (word.equals("larger")) return parentPx * RELATIVE_SIZE_RATIO;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        if (values.size() != 1) return Double.NaN;
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, new CssMath.Env(parentPx, basis.get(), Map.of()));
            return q == null || q.dimension() != LengthResolver.Dimension.LENGTH ? Double.NaN : q.value();
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        return t == null ? Double.NaN : switch (t.type()) {
            // 単位の無い数は 0 だけが長さ（CSS Values 4 §6.1。BX-317A で px 扱いを廃止）
            case NUMBER -> t.number() == 0 ? 0 : Double.NaN;
            case PERCENTAGE -> parentPx * t.number() / 100;
            case DIMENSION -> LengthUnits.px(t.number(), t.unit(), basis.get());
            default -> Double.NaN;
        };
    }

    /** {@code bolder}・{@code lighter} か（算出値が継ぐ元の太さで決まる）。 */
    public static boolean isRelativeWeight(String text) {
        return KeywordMatch.is(text, "bolder") || KeywordMatch.is(text, "lighter");
    }

    /**
     * {@code font-weight} の値の数（1〜1000）。{@code bolder}・{@code lighter} は継ぐ元の太さ {@code parent} から決め、数式は解いて範囲へ丸める。
     * 宣言の無い（null）・読めない値は {@code normal} の 400。
     */
    public static int weight(String value, int parent) {
        if (value == null) return FontStyle.NORMAL_WEIGHT;
        if (isRelativeWeight(value)) return relativeWeight(parent, KeywordMatch.is(value, "bolder"));
        if (value.indexOf('(') > 0) {
            LengthResolver.Quantity q = CssMath.evaluate(CssMath.parse(value.trim()), CssMath.Env.PERCENT_AS_IS);
            if (q != null && q.dimension() == LengthResolver.Dimension.NUMBER && !Double.isNaN(q.value())) {
                return (int) Math.max(1, Math.min(1000, Math.round(q.value())));
            }
        }
        return FontStyle.weight(value);
    }

    /**
     * {@code bolder}・{@code lighter} の算出値: 継ぐ元の太さから決まる数（CSS Fonts 4 §2.2 の表。BX-325 ③。以前は親に依らず 700・100 だった）。
     */
    static int relativeWeight(int parent, boolean bolder) {
        if (bolder) {
            if (parent < 350) return 400;
            if (parent < 550) return 700;
            return Math.max(parent, 900);
        }
        if (parent < 100) return parent;
        if (parent < 550) return 100;
        if (parent < 750) return 400;
        return 700;
    }
}
