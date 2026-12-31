package io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.List;

/**
 * {@code border-spacing} の算出値（CSS 2 §17.6.1: {@code <length [0,∞]>{1,2}}。1 つなら横と縦の両方。BX-330 ④）。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、表を組むたびに空白で切って {@code LengthResolver.parseDim} で読み直していた（決定 DB。
 * §1.5 ⑧）。空白で切るので {@code calc(2px + 3px) 4px} の式が割れ、間隔が 0 になった。字句はスタイルを組むときに 1 回だけ、
 * 最上位の空白で分けて読む。</p>
 *
 * @param text       算出値の書き方（{@link #cssText()}）
 * @param horizontal 横の間隔
 * @param vertical   縦の間隔
 */
public record BorderSpacing(String text, LengthResolver.CompiledLength horizontal, LengthResolver.CompiledLength vertical) {

    /** 字句を読む。読めない値は null（初期値の 0）。 */
    public static BorderSpacing parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static BorderSpacing parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        List<List<CssSyntax.ComponentValue>> parts = CssSyntax.splitOnWhitespace(CssSyntax.valuesOf(value, values));
        if (parts.isEmpty() || parts.size() > 2) return null;
        LengthResolver.CompiledLength h = length(parts.get(0)), v = parts.size() > 1 ? length(parts.get(1)) : h;
        return h == null || v == null ? null : new BorderSpacing(value.trim(), h, v);
    }

    private static LengthResolver.CompiledLength length(List<CssSyntax.ComponentValue> part) {
        LengthResolver.CompiledLength c = LengthResolver.compile(CssSyntax.serialize(part), part);
        return c.unit() == LengthResolver.Unit.NONE ? null : c;
    }

    /** 横の間隔（px。負は 0）。ビューポートの単位と式はレイアウトで解く。 */
    public float horizontalPx() {
        return Math.max(0f, horizontal.resolve(0));
    }

    /** 縦の間隔（px。負は 0）。 */
    public float verticalPx() {
        return Math.max(0f, vertical.resolve(0));
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ式の木は比べない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof BorderSpacing b && b.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
