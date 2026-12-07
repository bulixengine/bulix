package com.nishiyu.enderframelib.core.css;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 揃えのショートハンド {@code place-content}・{@code place-items}・{@code place-self} の展開（CSS Box Alignment 3 §6。M7-2a で
 * {@link ShorthandExpanders} から分けた）。分けた値は {@code align-*}・{@code justify-*} の文法でそれぞれ確かめる（{@link Shorthands}）。
 */
final class AlignShorthands {
    private AlignShorthands() {}

    /**
     * {@code place-*: <align> <justify>?}。値が 1 つなら両方に同じ値。{@code safe}・{@code unsafe}・{@code first}・{@code last} は
     * 次の語と組で 1 つの値（{@code safe flex-start}・{@code first baseline}）。{@code place-content} の 1 値の
     * {@code <baseline-position>} は、{@code justify-content} を {@code start} にする（§6.1）。
     */
    static Map<String, String> pair(String first, String second, String value) {
        List<String> parts = new ArrayList<>();
        String modifier = null;
        for (String token : ShorthandExpanders.splitTopLevelTokens(value)) {
            String l = token.toLowerCase(Locale.ROOT);
            if (modifier == null && (l.equals("safe") || l.equals("unsafe") || l.equals("first") || l.equals("last"))) {
                modifier = token;
                continue;
            }
            parts.add(modifier == null ? token : modifier + " " + token);
            modifier = null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        if (modifier != null || parts.isEmpty() || parts.size() > 2) return out;
        out.put(first, parts.get(0));
        String one = parts.get(0).toLowerCase(Locale.ROOT);
        boolean baseline = one.equals("baseline") || one.endsWith(" baseline");
        out.put(second, parts.size() == 2 ? parts.get(1) : baseline && second.equals("justify-content") ? "start" : parts.get(0));
        return out;
    }
}
