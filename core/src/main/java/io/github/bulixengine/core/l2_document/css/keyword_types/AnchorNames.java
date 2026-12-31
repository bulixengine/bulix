package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code anchor-name} の算出の値（BX-326 ④。以前は宣言の文字列のまま持ち、アンカーを探すたびに名前を分け直していた）。
 *
 * @param text  宣言の書き方（算出値の直列化）
 * @param names アンカーの名前（{@code --} で始まる。大文字と小文字を区別する。{@code none} なら空）
 */
public record AnchorNames(String text, List<String> names) {
    /** {@code none}。 */
    public static final AnchorNames NONE = new AnchorNames("none", List.of());

    public AnchorNames {
        names = List.copyOf(names);
    }

    /** 値 {@code value}（文法で確かめた字句）。 */
    public static AnchorNames parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        if (v.equalsIgnoreCase("none")) return NONE;
        List<String> out = new ArrayList<>(2);
        for (String n : v.split("[\\s,]+")) if (!n.isEmpty()) out.add(n);
        return new AnchorNames(v, out);
    }

    /** CSS の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }
}
