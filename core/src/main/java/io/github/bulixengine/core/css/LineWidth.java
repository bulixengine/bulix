package io.github.bulixengine.core.css;

import java.util.List;
import java.util.Locale;

/**
 * {@code <line-width>} の算出値（CSS Backgrounds 3 §3.2: {@code <length [0,∞]> | thin | medium | thick}。{@code thin}・{@code medium}・
 * {@code thick} は 1px・3px・5px）。{@code -webkit-text-stroke-width} が持つ（M8-8 ④）。
 *
 * <p>何が壊れていたか: 以前は文字列のまま持ち、描画が字を描くたびに {@code TextStroke} が {@code rem}・{@code em}・{@code px} だけの写しの
 * 単位の表で読み直していた（§1.5 ⑦）。{@code vw}・{@code calc()}・{@code pt} の幅は 0 になった。字句はスタイルを組むときに 1 回だけ、
 * 単位は {@code CssUnits}・式は {@code CssMath} で読む。</p>
 *
 * @param text   算出値の書き方（{@link #cssText()}）
 * @param length 長さ（キーワードは px の長さ）
 */
public record LineWidth(String text, LengthResolver.CompiledLength length) {

    /** 字句を読む。読めない値は null（初期値の 0）。 */
    public static LineWidth parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static LineWidth parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        values = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        if (values.size() != 1) return null;
        String text = value.trim();
        CssSyntax.Token t = CssSyntax.tokenOf(values.getFirst());
        if (t != null && t.type() == CssSyntax.Type.IDENT) {
            float px = switch (t.value().toLowerCase(Locale.ROOT)) {
                case "thin" -> 1f;
                case "medium" -> 3f;
                case "thick" -> 5f;
                default -> Float.NaN;
            };
            return Float.isNaN(px) ? null : new LineWidth(text, new LengthResolver.CompiledLength(LengthResolver.Unit.PIXELS, px, text));
        }
        LengthResolver.CompiledLength c = LengthResolver.compile(text, values);
        return c.unit() == LengthResolver.Unit.NONE ? null : new LineWidth(text, c);
    }

    /** 幅（px）。負・非有限は 0。 */
    public float px(float vw, float vh, float fontPx, float rootFontPx) {
        float w = length.resolve(0, vw, vh, fontPx, rootFontPx);
        return w > 0f && Float.isFinite(w) ? w : 0f;
    }

    /** {@code -webkit-text-stroke-width} の幅（px。宣言が無ければ 0）。 */
    public static float textStrokePx(Style st, float vw, float vh) {
        LineWidth w = st.inheritedPaint.webkitTextStrokeWidth;
        return w == null ? 0f : w.px(vw, vh, st.inherited.fontSize, st.inherited.rootFontSizePx);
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
