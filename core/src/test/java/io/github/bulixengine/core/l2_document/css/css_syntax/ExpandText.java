package io.github.bulixengine.core.l2_document.css.css_syntax;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/** 試験の補助: 展開器（読んだ値 → 読んだ値）を字句で呼び、字句の表で返す。 */
public final class ExpandText {
    private ExpandText() {}

    public static Map<String, String> apply(Function<ParsedValue, Map<String, ParsedValue>> expander, String value) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, ParsedValue> e : expander.apply(ParsedValue.parse(value)).entrySet()) {
            out.put(e.getKey(), e.getValue() == null ? null : e.getValue().text());
        }
        return out;
    }
}
