package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.NumericValues;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code counter-reset}・{@code counter-increment}・{@code counter-set} の値（名前と整数の並び）の読み方（CSS Lists 3 §4）。文字列だけで決まる
 * 純粋な関数で、状態は持たない（数えるのは箱の木の {@code Counters}）。
 */
public final class CounterLists {
    /** リスト項目が暗黙に数えるカウンタ（CSS Lists 3）。 */
    public static final String LIST_ITEM = "list-item";

    private CounterLists() { }
    /** 宣言 {@code list}（{@code counter-reset} ほか）が {@code list-item} に書いた値。書いていなければ null。 */
    public static Integer listItem(String list, int dflt, boolean sum) {
        return LIST_ITEM.equals(list) ? Integer.valueOf(dflt) : none(list) ? null : parseList(list, dflt, sum).get(LIST_ITEM);
    }

    public static boolean none(String v) {
        if (v == null) return true;
        String t = v.trim();
        return t.isEmpty() || t.equalsIgnoreCase("none");
    }

    /**
     * {@code "a 2 b"} → {@code {a=2, b=既定値}}。同じ名前が並べば {@code sum} なら足し（{@code counter-increment}）、そうでなければ
     * 最後の値にする（{@code counter-reset}・{@code counter-set}）。
     */
    public static Map<String, Integer> parseList(String value, int dflt, boolean sum) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (none(value)) return out;
        String pending = null;
        for (String token : tokens(value)) {
            Integer n = parseInt(token);
            if (n != null && pending != null) {
                put(out, pending, n, sum);
                pending = null;
            } else if (n == null) {
                if (pending != null) put(out, pending, dflt, sum);
                pending = token;
            }
        }
        if (pending != null) put(out, pending, dflt, sum);
        return out;
    }

    /** 空白で分けた字句。整数の数式（{@code calc(1 + 2)}）は解いた整数の字句にする（不具合 50。以前は式の中の空白で割り、名前と読んだ）。 */
    private static String[] tokens(String value) {
        if (value.indexOf('(') < 0) return value.trim().split("\\s+");
        return CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(value.trim())).stream().map(part -> {
            Long n = part.size() == 1 ? NumericValues.integerMath(part.getFirst()) : null;
            return n != null ? Long.toString(n) : CssSyntax.serialize(part);
        }).toArray(String[]::new);
    }

    private static void put(Map<String, Integer> out, String name, int value, boolean sum) {
        Integer had = sum ? out.get(name) : null;
        out.put(name, had == null ? value : clamp((long) had + value));
    }

    /** 整数（範囲を超えれば int の端に収める）。整数でなければ null。 */
    public static Integer parseInt(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (!t.matches("[+-]?\\d+")) return null;
        String digits = t.charAt(0) == '+' || t.charAt(0) == '-' ? t.substring(1) : t;
        if (digits.replaceFirst("^0+", "").length() > 10) return t.charAt(0) == '-' ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        return clamp(Long.parseLong(t.charAt(0) == '+' ? t.substring(1) : t));
    }

    public static int clamp(long v) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, v));
    }
}
