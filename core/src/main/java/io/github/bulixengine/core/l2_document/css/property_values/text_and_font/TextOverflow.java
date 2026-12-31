package io.github.bulixengine.core.l2_document.css.property_values.text_and_font;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import java.util.List;

/**
 * {@code text-overflow} の算出値（CSS Overflow 4 §4.1 の値 1 つ: {@code clip | ellipsis | <string>}。Chrome と同じ範囲。BX-345 ㉒）。
 *
 * @param text 算出値の書き方（{@link #cssText()}）
 * @param mark あふれた中身の代わりに描く文字列（{@code clip} なら null）
 */
public record TextOverflow(String text, String mark) {
    /** {@code ellipsis} が描く字（U+2026）。 */
    private static final String ELLIPSIS = "…";

    /** 字句を読む。読めない値は null（初期値の {@code clip} になる）。 */
    public static TextOverflow parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static TextOverflow parse(String value, List<CssSyntax.ComponentValue> values) {
        if (value == null) return null;
        CssSyntax.Token t = CssSyntax.soleToken(CssSyntax.trim(CssSyntax.valuesOf(value, values)));
        if (t == null) return null;
        if (t.type() == CssSyntax.Type.STRING) return new TextOverflow(value.trim(), oneLine(t.value()));
        if (t.type() != CssSyntax.Type.IDENT) return null;
        return t.value().equalsIgnoreCase("ellipsis") ? new TextOverflow("ellipsis", ELLIPSIS)
                : t.value().equalsIgnoreCase("clip") ? new TextOverflow("clip", null) : null;
    }

    /** 1 行に描く文字列: 改行（U+000A〜U+000D・U+0085・U+2028・U+2029）の並びとタブは空白 1 つ、空白はそのまま（Chrome と同じ）。 */
    private static String oneLine(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean broken = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean line = c >= 0x0A && c <= 0x0D || c == 0x85 || c == 0x2028 || c == 0x2029;
            if (!line || !broken) out.append(line || c == '\t' ? ' ' : c);
            broken = line;
        }
        return out.toString();
    }

    /** 算出値の書き方。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof TextOverflow t && t.text.equals(text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }
}
