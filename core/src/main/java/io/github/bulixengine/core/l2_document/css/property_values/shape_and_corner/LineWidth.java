package io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner;

import io.github.bulixengine.core.l1_base.primitives.css_units.KeywordMatch;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.List;

/**
 * {@code <line-width>} の算出値（CSS Backgrounds 3 §3.2: {@code <length [0,∞]> | thin | medium | thick}。{@code thin}・{@code medium}・
 * {@code thick} は 1px・3px・5px）。{@code -webkit-text-stroke-width} が持つ（BX-330 ④）。語の px の表（{@link #keywordPx}）は、枠・輪郭・段の線の算出（{@code ValueComputer}）と補間
 * （{@code MotionValue}）も読む。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、描画が字を描くたびに {@code TextStroke} が {@code rem}・{@code em}・{@code px} だけの写しの
 * 単位の表で読み直していた（§1.5 ⑦）。{@code vw}・{@code calc()}・{@code pt} の幅は 0 になった。字句はスタイルを組むときに 1 回だけ、
 * 単位は {@code CssUnits}・式は {@code CssMath} で読む。</p>
 *
 * @param text   算出値の書き方（{@link #cssText()}）
 * @param length 長さ（キーワードは px の長さ）
 */
public record LineWidth(String text, LengthResolver.CompiledLength length) {

    /** 線の幅の語（{@link #keyword}。{@link #NONE} は語でない）。 */
    public static final int NONE = -1, THIN = 0, MEDIUM = 1, THICK = 2;

    /** 線の幅の語 {@code word} の番号（前後の空白・大文字小文字は問わない）。語でなければ {@link #NONE}。 */
    public static int keyword(String word) {
        return KeywordMatch.is(word, "medium") ? MEDIUM : KeywordMatch.is(word, "thin") ? THIN : KeywordMatch.is(word, "thick") ? THICK : NONE;
    }

    /** 語の番号 {@code keyword} の px（CSS Backgrounds 3 §3.3 の推奨値）。{@link #NONE} は NaN。どの線の幅もこの 1 つの表で読む。 */
    public static float keywordPx(int keyword) {
        return switch (keyword) {
            case THIN -> 1f;
            case MEDIUM -> MEDIUM_PX;
            case THICK -> 5f;
            default -> Float.NaN;
        };
    }

    /** 線の幅の初期値 {@code medium} の px。 */
    public static final float MEDIUM_PX = 3f;

    /** 字句を読む。読めない値は null（初期値の 0）。 */
    public static LineWidth parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static LineWidth parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        if (values.size() != 1) return null;
        String text = value.trim();
        CssSyntax.Token t = CssSyntax.tokenOf(values.getFirst());
        if (t != null && t.type() == CssSyntax.Type.IDENT) {
            float px = keywordPx(keyword(t.value()));
            return Float.isNaN(px) ? null : new LineWidth(text, new LengthResolver.CompiledLength(LengthResolver.Unit.PIXELS, px, text));
        }
        LengthResolver.CompiledLength c = LengthResolver.compile(text, values);
        return c.unit() == LengthResolver.Unit.NONE ? null : new LineWidth(text, c);
    }

    /** 幅（px）。負・非有限は 0。 */
    public float px() {
        float w = length.resolve(0);
        return w > 0f && Float.isFinite(w) ? w : 0f;
    }

    /** 算出値の書き方（宣言の書き方のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ式の木は比べない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof LineWidth w && w.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
