package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 字句で宣言を持つ読み手（SVG の描き手の要素ごとの宣言。{@code SvgRenderer}）が、{@code mask} の短縮形（提示属性と CSS。CSS Masking 1 §7.1）を
 * 文書の宣言と同じ展開器（{@link LayerShorthands#MASK}）で 8 つのロングハンドに開く口（BX-323B ②）。以前は SVG の描き手が {@code mask} の値を
 * そのまま画像の並びとして読み、位置・大きさ・繰り返しの語が混じると層を読めなかった。
 */
public final class MaskShorthand {

    private MaskShorthand() {}

    /** {@code mask} の値 {@code value} のロングハンドの名前と字句（書かなかった項目は初期値）。読めない・null なら空。 */
    public static Map<String, String> longhands(String value) {
        if (value == null || value.isBlank()) return Map.of();
        Map<String, ParsedValue> expanded = ShorthandExpanders.mask(ParsedValue.parse(value));
        if (expanded.isEmpty()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>(expanded.size() * 2);
        for (Map.Entry<String, ParsedValue> e : expanded.entrySet()) out.put(e.getKey(), e.getValue().text());
        return out;
    }
}
