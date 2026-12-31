package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;

import java.util.List;

/**
 * {@code mask-composite} の算出値（{@code [ add | subtract | intersect | exclude ]#}。CSS Masking 1 §7.8）を 1 回だけ読んだ値（BX-323B ②）。
 * 値の並びが {@code mask-image} の層より短ければ繰り返す（CSS Backgrounds 3 §2.2 の層の数の合わせ方）。演算は {@link #ADD}〜{@link #EXCLUDE}
 * の番号（描画の型 {@code CompositeOp} の順。値の型は描画に依らない）。
 */
public final class MaskComposites {

    /** 演算の番号。 */
    public static final int ADD = 0, SUBTRACT = 1, INTERSECT = 2, EXCLUDE = 3;

    private final String text;
    private final byte[] ops;

    private MaskComposites(String text, byte[] ops) {
        this.text = text;
        this.ops = ops;
    }

    /** 値を読む。null は null。読めない項目は {@code add}。 */
    public static MaskComposites parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static MaskComposites parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<List<ComponentValue>> layers = CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA);
        byte[] ops = new byte[Math.max(1, layers.size())];
        for (int i = 0; i < ops.length; i++) {
            List<ComponentValue> item = i < layers.size() ? CssSyntax.trim(layers.get(i)) : List.of();
            String word = CssSyntax.soleIdent(item);
            ops[i] = switch (word == null ? "" : word) {
                case "subtract" -> SUBTRACT;
                case "intersect" -> INTERSECT;
                case "exclude" -> EXCLUDE;
                default -> ADD;
            };
        }
        return new MaskComposites(value, ops);
    }

    /**
     * {@code layers} 枚のマスクの層の {@code i} 番目（先頭が一番上の層）の演算。一番下の層は重ねる先が無いので {@link #ADD}。値が null でも
     * {@link #ADD}。
     */
    public static int op(MaskComposites c, int i, int layers) {
        if (c == null || i >= layers - 1) return ADD;
        return c.ops[i % c.ops.length];
    }

    /** {@code layers} 枚の層のどれかが {@link #ADD} 以外で重ねるか（層ごとに分けて重ねる必要があるか）。 */
    public static boolean composites(MaskComposites c, int layers) {
        for (int i = 0; i < layers - 1; i++) if (op(c, i, layers) != ADD) return true;
        return false;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof MaskComposites m && text.equals(m.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
