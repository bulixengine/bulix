package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

/**
 * 値 1 つの数・割合・角度。書いた数も、{@code calc()} などの数式も同じに読む（CSS Values 4 §10.1: 数を書ける所には数式も書ける）。読めない値は
 * NaN で返し、代わりの値は決めない。
 *
 * <p>何が壊れていたか: 変形・フィルター・{@code color-mix()}・{@code @keyframes} の {@code opacity}・カウンタが別々に読み、どれも数式を読めなかった。
 * 変形は倍率 1・角度 0 で代用し、ほかは宣言ごと捨てた（不具合 50。BX-399B）。</p>
 */
public final class NumericValues {
    private NumericValues() {}

    /** 数か割合（割合は 100 分の 1）。 */
    public static double ratio(ComponentValue v) {
        LengthResolver.Quantity q = math(v);
        if (q != null) return q.dimension() == LengthResolver.Dimension.NUMBER ? value(q) : q.dimension() == LengthResolver.Dimension.PERCENT ? value(q) / 100 : Double.NaN;
        Token t = CssSyntax.tokenOf(v);
        return t == null ? Double.NaN : t.type() == Type.NUMBER ? t.number() : t.type() == Type.PERCENTAGE ? t.number() / 100.0 : Double.NaN;
    }

    /** 数か割合の字句（割合は 100 分の 1）。 */
    public static double ratio(String text) {
        double plain = CssUnits.ratio(text);
        return Double.isNaN(plain) && text.indexOf('(') >= 0 ? ratio(sole(text)) : plain;
    }

    /** 割合（{@code 40%} は 40）。割合でなければ NaN。 */
    public static double percent(ComponentValue v) {
        LengthResolver.Quantity q = math(v);
        if (q != null) return q.dimension() == LengthResolver.Dimension.PERCENT ? value(q) : Double.NaN;
        return CssSyntax.isToken(v, Type.PERCENTAGE) ? CssSyntax.tokenOf(v).number() : Double.NaN;
    }

    /** 単位のある角度（ラジアン）。単位の無い数は NaN（0 を角度と読むかは、呼び手の値の書き方で決まる）。 */
    public static double radians(ComponentValue v) {
        LengthResolver.Quantity q = math(v);
        if (q != null) return q.dimension() == LengthResolver.Dimension.ANGLE ? Math.toRadians(value(q)) : Double.NaN;
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.DIMENSION ? CssUnits.radians(t.number(), t.unit()) : Double.NaN;
    }

    /** 数式か（範囲の外の結果は、無効でなく端の値になる。CSS Values 4 §10.12）。 */
    public static boolean isMath(ComponentValue v) {
        return v instanceof CssSyntax.Function f && CssMath.isMathFunction(f.name());
    }

    /** 数式 {@code v} の値。数式でない・解けないなら null。 */
    static LengthResolver.Quantity math(ComponentValue v) {
        return isMath(v) ? CssMath.evaluate((CssSyntax.Function) v, CssMath.Env.PERCENT_AS_IS) : null;
    }

    /** 値 1 つだけの字句の値（2 つ以上・空なら null）。 */
    public static ComponentValue sole(String text) {
        var values = CssSyntax.trim(CssSyntax.parseComponentValues(text));
        return values.size() == 1 ? values.getFirst() : null;
    }

    /** 整数の数式 {@code v} の値（最も近い整数。半分は正の無限大の向き。§10.9）。数の式でなければ null。 */
    public static Long integerMath(ComponentValue v) {
        LengthResolver.Quantity q = math(v);
        return q != null && q.dimension() == LengthResolver.Dimension.NUMBER ? Math.round(value(q)) : null;
    }

    /** 式の値。{@code 0 / 0} の NaN は 0、無限大は float で表せる端（§10.13）。 */
    private static double value(LengthResolver.Quantity q) {
        return Double.isNaN(q.value()) ? 0 : Math.clamp(q.value(), -Float.MAX_VALUE, Float.MAX_VALUE);
    }
}
