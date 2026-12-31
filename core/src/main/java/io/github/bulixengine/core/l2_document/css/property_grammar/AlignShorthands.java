package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWords;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 揃えのショートハンド {@code place-content}・{@code place-items}・{@code place-self} の展開（CSS Box Alignment 3 §6。BX-317A で
 * {@link ShorthandExpanders} から分けた）。分けた値は {@code align-*}・{@code justify-*} の文法でそれぞれ確かめる（{@code Shorthands}）。
 */
final class AlignShorthands {
    private AlignShorthands() {}

    private static final ParsedValue START = ParsedValue.constant("start");

    /**
     * {@code place-*: <align> <justify>?}。値が 1 つなら両方に同じ値。どこまでが {@code align-*} の値かは、前から読んだ語がその文法に合い、
     * 残りが {@code justify-*} の文法に合う切れ目で決める（{@code safe flex-start}・{@code first baseline}・{@code legacy left} の
     * 2 語の値。BX-325 ②で語の表をやめた）。{@code place-content} の 1 値の {@code <baseline-position>} は、{@code justify-content} を
     * {@code start} にする（§6.1）。
     */
    static Map<String, ParsedValue> pair(String first, String second, ParsedValue value) {
        List<List<CssSyntax.ComponentValue>> w = CssWords.words(value);
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        int n = w.size();
        if (n == 0 || n > 4) return out;
        for (int cut = n; cut >= 1; cut--) {
            if (!ShorthandWords.fitsRun(first, w, 0, cut)) continue;
            ParsedValue a = CssWords.value(w, 0, cut);
            if (cut == n) {
                String one = a.text().toLowerCase(Locale.ROOT);
                boolean baseline = one.equals("baseline") || one.endsWith(" baseline");
                ParsedValue b = baseline && second.equals("justify-content") ? START : a;
                if (b != a || ShorthandWords.fitsRun(second, w, 0, cut)) {
                    out.put(first, a);
                    out.put(second, b);
                    return out;
                }
            } else if (ShorthandWords.fitsRun(second, w, cut, n)) {
                out.put(first, a);
                out.put(second, CssWords.value(w, cut, n));
                return out;
            }
        }
        return out;
    }
}
