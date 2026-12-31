package io.github.bulixengine.core.l2_document.css.at_rule_types;

import io.github.bulixengine.core.l2_document.css.keyword_types.PositionArea;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code position-try-fallbacks} の算出の値（BX-326 ④。以前は宣言の文字列のまま持ち、レイアウトが置くたびに項と語を分け直していた）。
 * 項ごとに {@code @position-try} の名前・反転（try tactic）・{@code position-area} を持つ（CSS Anchor Positioning 1 §5.2）。
 *
 * @param text    宣言の書き方（算出値の直列化）
 * @param options 項（宣言の順。{@code none} なら空）
 */
public record PositionTryFallbacks(String text, List<Option> options) {
    /** {@code none}。 */
    public static final PositionTryFallbacks NONE = new PositionTryFallbacks("none", List.of());

    /** 反転（try tactic）。 */
    public enum Tactic { FLIP_BLOCK, FLIP_INLINE, FLIP_START }

    /**
     * 1 つの項。
     *
     * @param name    {@code @position-try} の名前（無ければ null）
     * @param tactics 反転（書いた順）
     * @param area    {@code position-area}（項が {@code <position-area>} か {@code position-area()} のときだけ。それ以外は null）
     * @param rule    名前の指す規則（長さは要素の基準で px。算出の段が付ける。{@code NamedRules}）。名前が無い・規則が無いなら null
     */
    public record Option(String name, List<Tactic> tactics, PositionArea area, PositionTryRule rule) {
        public Option {
            tactics = List.copyOf(tactics);
        }

        Option(String name, List<Tactic> tactics, PositionArea area) {
            this(name, tactics, area, null);
        }
    }

    public PositionTryFallbacks {
        options = List.copyOf(options);
    }

    /** {@code none} か（宣言が無いのと同じ）。 */
    public boolean isNone() {
        return options.isEmpty();
    }

    /** 名前ごとの規則 {@code rules}（無ければ null）を付けた値。 */
    public PositionTryFallbacks withRules(java.util.function.Function<String, PositionTryRule> rules) {
        return new PositionTryFallbacks(text, options.stream()
                .map(o -> o.name() == null ? o : new Option(o.name(), o.tactics(), o.area(), rules.apply(o.name()))).toList());
    }

    /** {@link #parse(String)} の、読んだ値を受け取る口（項は字句から分ける）。 */
    public static PositionTryFallbacks parse(String value, List<CssSyntax.ComponentValue> values) {
        return parse(value);
    }

    /** 値 {@code value}（文法で確かめた字句）。読めない項は飛ばす。 */
    public static PositionTryFallbacks parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        if (v.equalsIgnoreCase("none")) return NONE;
        List<Option> out = new ArrayList<>(4);
        for (String entry : splitTopLevel(v)) {
            Option o = option(entry.trim());
            if (o != null) out.add(o);
        }
        return new PositionTryFallbacks(v, out);
    }

    private static Option option(String entry) {
        if (entry.isEmpty()) return null;
        String lower = entry.toLowerCase(Locale.ROOT);
        if (lower.startsWith("position-area(") && lower.endsWith(")")) {
            String inner = entry.substring(entry.indexOf('(') + 1, entry.length() - 1).trim();
            PositionArea a = PositionArea.ofWords(inner, inner.toLowerCase(Locale.ROOT).split("\\s+"));
            return a == null ? null : new Option(null, List.of(), a);
        }
        String[] words = entry.split("\\s+");
        String rule = null;
        List<Tactic> tactics = new ArrayList<>(2);
        boolean ruleOrTactics = true;
        for (String w : words) {
            if (w.startsWith("--")) {
                if (rule != null) { ruleOrTactics = false; break; }
                rule = w;
                continue;
            }
            Tactic t = tactic(w.toLowerCase(Locale.ROOT));
            if (t == null) { ruleOrTactics = false; break; }
            tactics.add(t);
        }
        if (ruleOrTactics && (rule != null || !tactics.isEmpty())) return new Option(rule, tactics, null);
        PositionArea a = PositionArea.ofWords(entry, lower.split("\\s+"));
        return a == null ? null : new Option(null, List.of(), a);
    }

    private static Tactic tactic(String w) {
        return switch (w) {
            case "flip-block" -> Tactic.FLIP_BLOCK;
            case "flip-inline" -> Tactic.FLIP_INLINE;
            case "flip-start" -> Tactic.FLIP_START;
            default -> null;
        };
    }

    private static List<String> splitTopLevel(String s) {
        List<String> out = new ArrayList<>(4);
        int depth = 0, start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && depth > 0) depth--;
            else if (c == ',' && depth == 0) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    /** CSS の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }
}
