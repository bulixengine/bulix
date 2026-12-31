package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssWords;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * カンマで並べる動きのショートハンド {@code transition}（CSS Transitions 1 §2.5）と {@code animation}（CSS Animations 1 §3.11）の展開と直列化
 * （BX-323B の 2）。語がどの成分かは各ロングハンドの文法で決め、時間は 1 つ目が長さ・2 つ目が遅れ、名前はほかのどの成分にも合わない語。
 *
 * @param order 成分のロングハンドの直列化の順
 * @param name  名前のロングハンド（{@code transition-property}・{@code animation-name}）
 */
record MotionShorthands(List<String> order, String name) {
    static final MotionShorthands TRANSITION = new MotionShorthands(List.of("transition-property", "transition-duration",
            "transition-timing-function", "transition-delay"), "transition-property");
    static final MotionShorthands ANIMATION = new MotionShorthands(List.of("animation-duration", "animation-timing-function", "animation-delay",
            "animation-iteration-count", "animation-direction", "animation-fill-mode", "animation-play-state", "animation-name"), "animation-name");

    static Map<String, ParsedValue> transition(ParsedValue value) {
        return TRANSITION.expand(value);
    }

    static Map<String, ParsedValue> animation(ParsedValue value) {
        return ANIMATION.expand(value);
    }

    /** 値を展開した表（ロングハンドごとに組の値をカンマで並べる）。読めなければ空。 */
    private Map<String, ParsedValue> expand(ParsedValue value) {
        int n = order.size(), delay = indexOf("-delay"), duration = indexOf("-duration");
        List<List<ParsedValue>> lists = new ArrayList<>(n);
        for (int i = 0; i < n; i++) lists.add(new ArrayList<>(2));
        for (List<ComponentValue> group : CssWords.layers(value)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(group));
            if (words.isEmpty()) return Map.of();
            ParsedValue[] got = new ParsedValue[n];
            for (List<ComponentValue> word : words) {
                // LIMITATION(制約): transition-behavior（CSS Transitions 2）は持たないので、受け取って読み飛ばす
                if (this == TRANSITION && (CssWords.isIdent(word, "allow-discrete") || CssWords.isIdent(word, "normal"))) continue;
                int at = slot(word, got);
                if (at < 0 || at == delay && got[duration] == null) return Map.of(); // 1 つ目の時間は長さ（負なら無効）
                got[at] = CssWords.value(word);
            }
            for (int i = 0; i < n; i++) lists.get(i).add(got[i] != null ? got[i] : INITIAL.get(order.get(i)));
        }
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) out.put(order.get(i), CssWords.joinLayers(lists.get(i)));
        return out;
    }

    private int indexOf(String suffix) {
        for (int i = 0; i < order.size(); i++) if (order.get(i).endsWith(suffix)) return i;
        throw new IllegalStateException(suffix);
    }

    /** 語 {@code word} の成分（まだ読んでいない成分のうち最初に合うもの。名前は最後に試す）。無ければ -1。 */
    private int slot(List<ComponentValue> word, ParsedValue[] got) {
        int named = -1;
        for (int i = 0; i < got.length; i++) {
            if (got[i] != null) continue;
            if (order.get(i).equals(name)) named = i;
            else if (ShorthandWords.fits(order.get(i), word)) return i;
        }
        return named >= 0 && ShorthandWords.fits(name, word) ? named : -1;
    }

    /** 書かなかった成分の値（宣言の表の初期値。静的初期化で作った後は読むだけ）。 */
    private static final Map<String, ParsedValue> INITIAL = initial();

    private static Map<String, ParsedValue> initial() {
        Map<String, ParsedValue> out = new java.util.HashMap<>();
        for (MotionShorthands m : List.of(TRANSITION, ANIMATION)) {
            for (String l : m.order) out.put(l, ParsedValue.constant(PropertyRegistry.get(l).initial()));
        }
        return Map.copyOf(out);
    }

    /**
     * ロングハンドの算出値から組んだ値（初期値の成分を省く。遅れを書くなら長さも書く）。組の数が揃わなければ空（1 つの一括指定では書けない）。
     */
    String css(UnaryOperator<String> longhand) {
        List<List<String>> lists = new ArrayList<>(order.size());
        for (String l : order) {
            List<String> v = ComputedShorthandForms.layerValues(longhand.apply(l));
            if (v.isEmpty() || !lists.isEmpty() && v.size() != lists.getFirst().size()) return "";
            lists.add(v);
        }
        int delay = indexOf("-delay"), duration = indexOf("-duration"), named = order.indexOf(name);
        StringBuilder out = new StringBuilder();
        for (int g = 0; g < lists.getFirst().size(); g++) {
            boolean delayed = !ComputedShorthandForms.isInitial(order.get(delay), lists.get(delay).get(g));
            StringBuilder group = new StringBuilder();
            for (int i = 0; i < order.size(); i++) {
                String v = lists.get(i).get(g);
                if (ComputedShorthandForms.isInitial(order.get(i), v) && !(i == duration && delayed)) continue;
                group.append(group.isEmpty() ? "" : " ").append(v);
            }
            out.append(g == 0 ? "" : ", ").append(group.isEmpty() ? lists.get(named).get(g) : group);
        }
        return out.toString();
    }
}
