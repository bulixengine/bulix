package com.nishiyu.enderframelib.core.css;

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
     * {@code place-*: <align> <justify>?}。値が 1 つなら両方に同じ値。どこまでが {@code align-*} の値かは、前から読んだ語がその文法に合い、
     * 残りが {@code justify-*} の文法に合う切れ目で決める（{@code safe flex-start}・{@code first baseline}・{@code legacy left} の
     * 2 語の値。M8-4 ②で語の表をやめた）。{@code place-content} の 1 値の {@code <baseline-position>} は、{@code justify-content} を
     * {@code start} にする（§6.1）。
     */
    static Map<String, String> pair(String first, String second, String value) {
        List<List<CssSyntax.ComponentValue>> w = ShorthandWords.words(value);
        Map<String, String> out = new LinkedHashMap<>();
        int n = w.size();
        if (n == 0 || n > 4) return out;
        for (int cut = n; cut >= 1; cut--) {
            if (!ShorthandWords.fitsRun(first, w, 0, cut)) continue;
            String a = ShorthandWords.text(w, 0, cut);
            if (cut == n) {
                String one = a.toLowerCase(Locale.ROOT);
                boolean baseline = one.equals("baseline") || one.endsWith(" baseline");
                String b = baseline && second.equals("justify-content") ? "start" : a;
                if (!b.equals(a) || ShorthandWords.fitsRun(second, w, 0, cut)) {
                    out.put(first, a);
                    out.put(second, b);
                    return out;
                }
            } else if (ShorthandWords.fitsRun(second, w, cut, n)) {
                out.put(first, a);
                out.put(second, ShorthandWords.text(w, cut, n));
                return out;
            }
        }
        return out;
    }
}
