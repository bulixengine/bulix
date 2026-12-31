package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.CompiledDeclarations;
import io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 診断: 照合の結果（{@link MatchedRules}）を、カスケード（{@link StyleResolver#cascade}）が重ねる順の宣言の組の列に開く（BX-362C。
 * 公開の口は {@code Inspector.of(view).element(handle)} の一致した規則と勝った宣言）。呼んだときだけ動き、フレームの組み立ては読まない。
 *
 * <p>列の順はカスケードの {@code apply} の順と同じなので、ある名前の宣言は列の後ろのものが勝つ。ショートハンドは先に重ねた
 * ロングハンドを消す（{@link #winners}）。</p>
 */
public final class CascadeTrace {

    private CascadeTrace() {}

    /** 宣言の組の出どころ。 */
    public enum Source { RULE, STYLE_ATTRIBUTE, PRESENTATIONAL_HINTS }

    /**
     * 重ねる 1 つの組。
     *
     * @param selector     規則の選択子（{@link Source#RULE} のときだけ。ほかは null）
     * @param declarations 有効な宣言（名前 → 書いた値の字句。不正な値で読み飛ばす宣言は入れない）
     * @param shorthands   ショートハンドの宣言が消すロングハンド（宣言の名前 → 消す名前）
     */
    public record Entry(Source source, String selector, CascadeOrigin origin, List<String> layer, boolean important,
                        Map<String, String> declarations, Map<String, List<String>> shorthands) {}

    /** 勝った宣言: 値と、それを持つ組の添字（{@link #of} の列の）。 */
    public record Winner(String value, int entry) {}

    /** {@code m} の組をカスケードの順に並べる。 */
    public static List<Entry> of(MatchedRules m) {
        List<Entry> out = new ArrayList<>();
        boolean inlineNormalDone = false, inlineImportantDone = false, hintsDone = m.hints == null;
        for (int i = 0; i < m.count; i++) {
            StyleRule rule = m.rules[i];
            boolean important = rule.specificity.important();
            if (!hintsDone && (important || rule.specificity.origin() == CascadeOrigin.AUTHOR)) {
                add(out, Source.PRESENTATIONAL_HINTS, null, CascadeOrigin.AUTHOR, List.of(), false, m.hints);
                hintsDone = true;
            }
            if (important && !inlineNormalDone) {
                add(out, Source.STYLE_ATTRIBUTE, null, CascadeOrigin.AUTHOR, List.of(), false, m.inlineNormal);
                inlineNormalDone = true;
            }
            if (important && !inlineImportantDone && rule.specificity.origin().tier() < CascadeOrigin.AUTHOR.tier()) {
                add(out, Source.STYLE_ATTRIBUTE, null, CascadeOrigin.AUTHOR, List.of(), true, m.inlineImportant);
                inlineImportantDone = true;
            }
            add(out, Source.RULE, rule.selector, rule.specificity.origin(), rule.layer, important, rule.compiled());
        }
        if (!hintsDone) add(out, Source.PRESENTATIONAL_HINTS, null, CascadeOrigin.AUTHOR, List.of(), false, m.hints);
        if (!inlineNormalDone) add(out, Source.STYLE_ATTRIBUTE, null, CascadeOrigin.AUTHOR, List.of(), false, m.inlineNormal);
        if (!inlineImportantDone) add(out, Source.STYLE_ATTRIBUTE, null, CascadeOrigin.AUTHOR, List.of(), true, m.inlineImportant);
        return Collections.unmodifiableList(out);
    }

    /** 宣言の名前ごとに勝った宣言（後ろの組が勝ち、ショートハンドは先のロングハンドを消す。宣言の名前の順）。 */
    public static Map<String, Winner> winners(List<Entry> entries) {
        Map<String, Winner> out = new LinkedHashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            for (Map.Entry<String, String> d : e.declarations().entrySet()) {
                for (String sub : e.shorthands().getOrDefault(d.getKey(), List.of())) out.remove(sub);
                out.remove(d.getKey()); // 後から勝った宣言を名前の並びの後ろへ
                out.put(d.getKey(), new Winner(d.getValue(), i));
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static void add(List<Entry> out, Source source, String selector, CascadeOrigin origin, List<String> layer, boolean important,
                            CompiledDeclarations c) {
        if (c == null || c.n == 0) return;
        Map<String, String> decls = new LinkedHashMap<>();
        Map<String, List<String>> subs = new LinkedHashMap<>();
        for (int i = 0; i < c.n; i++) {
            if (c.invalid[i]) continue;
            decls.put(c.names[i], c.values[i] != null ? c.values[i].text : "");
            if (c.subNames[i] != null && c.subNames[i].length > 0) subs.put(c.names[i], List.of(c.subNames[i]));
        }
        if (decls.isEmpty()) return;
        out.add(new Entry(source, selector, origin, List.copyOf(layer), important, Collections.unmodifiableMap(decls),
                Collections.unmodifiableMap(subs)));
    }
}
