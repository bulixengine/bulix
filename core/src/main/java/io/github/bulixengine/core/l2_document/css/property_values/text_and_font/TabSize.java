package io.github.bulixengine.core.l2_document.css.property_values.text_and_font;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.List;

/**
 * {@code tab-size} の算出値（CSS Text 3 §4.2: {@code <number [0,∞]> | <length [0,∞]>}。BX-330 ④）。数は空白の幅の倍数、長さは px。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、レイアウトがタブを置くたびに {@code Float.parseFloat} を試し、失敗したら
 * {@code LengthResolver.compile} で読み直していた（決定 DB。§1.5 ⑧）。字句はスタイルを組むときに 1 回だけ読む。</p>
 *
 * @param text   算出値の書き方（{@link #cssText()}）
 * @param number 空白の幅の倍数（長さなら NaN）
 * @param length 長さ（数なら null。ビューポートの単位と式はレイアウトで解く）
 */
public record TabSize(String text, float number, LengthResolver.CompiledLength length) {

    /** 字句を読む。読めない・負の値は null（初期値の 8 になる）。 */
    public static TabSize parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static TabSize parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        if (values.size() != 1) return null;
        String text = value.trim();
        CssSyntax.Token t = CssSyntax.tokenOf(values.getFirst());
        if (t != null && t.type() == CssSyntax.Type.NUMBER) {
            return t.number() >= 0 ? new TabSize(text, (float) t.number(), null) : null;
        }
        LengthResolver.CompiledLength c = LengthResolver.compile(text, values);
        if (c.unit() == LengthResolver.Unit.NONE || c.value() < 0) return null;
        if (c.unit() == LengthResolver.Unit.EXPRESSION) {
            // 数を返す式（calc(2 * 2)）は数として持つ
            LengthResolver.Quantity q = LengthResolver.evaluateMath(text, CssMath.Env.PERCENT_AS_IS);
            if (q != null && q.dimension() == LengthResolver.Dimension.NUMBER) {
                return q.value() >= 0 ? new TabSize(text, (float) q.value(), null) : null;
            }
        }
        return new TabSize(text, Float.NaN, c);
    }

    /** タブの間隔（px）。{@code space} は空白の幅。 */
    public float px(float space) {
        if (length == null) return number * space;
        return Math.max(0f, length.resolve(0));
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ式の木は比べない。差分の判定が書き方 1 つで済む）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof TabSize t && t.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
