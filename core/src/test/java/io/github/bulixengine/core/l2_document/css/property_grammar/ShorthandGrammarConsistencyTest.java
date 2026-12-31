package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.css_syntax.ExpandText;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ②（計画書 §1.4 ①・決定 DB）: ショートハンドの文法と展開器が食い違わない。展開器は語がどのロングハンドの値かをロングハンドの文法で
 * 決め（{@link ShorthandWords}）、展開した直下の値をロングハンドの文法で確かめる（{@link ShorthandExpansion#partsAccepted}）。
 *
 * <p>再現（BX-324 の点検で 15 件超）: {@code flex-flow: balance}・{@code flex: fit-content(10px)}・{@code font: math serif} を捨て、
 * {@code font: calc(16px / 2) serif} を {@code /} で切り、{@code background: image-set(…)} を色と読み、{@code list-style} の勾配を型と読み、
 * {@code mask} の合成と読み方の語を読めず、{@code columns: 0} を段の数にし、{@code border: round(5px, 1px) solid red} を捨てていた。</p>
 */
class ShorthandGrammarConsistencyTest {
    private static final Path CASES = Path.of("core/src/test/resources/wpt/parsing/cases.tsv");

    /**
     * 文法が受け取るのに展開器が捨てる値のうち、文法に書けない仕様の規則で展開器が正しく捨てるもの: {@code flex} の単位の無い 0 は、前に
     * flex の係数が 2 つ無ければ係数（CSS Flexbox 1 §7.1.1。WPT も無効とする）。
     */
    private static final Set<String> SPEC_RULES_BEYOND_GRAMMAR = Set.of("flex|0 2 3", "flex|0 0 1");

    @Test
    void grammarAndExpanderAgreeOnWptValuesAndOnLonghandValuesWrittenAlone() throws IOException {
        Map<String, Set<String>> validByProperty = new HashMap<>();
        List<String> violations = new ArrayList<>();
        int checked = 0;
        for (String line : Files.readAllLines(CASES, StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            String kind = f[2], prop = f[3], value = f[4];
            if (value.contains("var(") || value.contains("\\")) continue;
            if (kind.equals("valid") || kind.equals("computed")) validByProperty.computeIfAbsent(prop, k -> new LinkedHashSet<>()).add(value);
            PropertyRegistry.Property p = PropertyRegistry.get(prop);
            if (p == null || !p.isShorthand() || p.expander() == null || CssWideKeyword.of(value) != null) continue;
            checked++;
            String v = verdict(p, value);
            if (v != null && !SPEC_RULES_BEYOND_GRAMMAR.contains(prop + "|" + value)) violations.add(kind + " " + prop + ": " + value + " → " + v);
        }
        // ロングハンドの合格の値をショートハンドに 1 つだけ書いた値（文法が受け取るなら展開器も受け取り、直下の値が正しい）
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (!p.isShorthand() || p.expander() == null || p.grammar() == null) continue;
            for (String l : p.longhands()) {
                for (String value : validByProperty.getOrDefault(l, Set.of())) {
                    if (CssWideKeyword.of(value) != null || !p.grammar().matches(value)) continue;
                    checked++;
                    String v = verdict(p, value);
                    if (v != null) violations.add("longhand " + l + " in " + p.name() + ": " + value + " → " + v);
                }
            }
        }
        assertTrue(checked > 1_000, "確かめた値の数: " + checked);
        assertEquals(List.of(), violations, "ショートハンドの文法と展開器の食い違い");
    }

    /** 食い違いの種類（無ければ null）。 */
    private static String verdict(PropertyRegistry.Property p, String value) {
        boolean grammar = p.grammar() == null || p.grammar().matches(value);
        Map<String, ParsedValue> parts = p.expander().apply(ParsedValue.parse(value));
        boolean expander = !parts.isEmpty();
        if (grammar && !expander) return "文法は受け取るが展開器が捨てる";
        if (grammar && !ShorthandExpansion.partsAccepted(parts)) return "展開した値がロングハンドの文法に合わない " + parts;
        if (!grammar && DeclarationCheck.accepts(p.name(), value)) return "文法に合わないのに受け取る";
        return null;
    }

    @Test
    void wordsAreClassifiedByTheLonghandGrammars() {
        assertEquals("balance", ExpandText.apply(ShorthandExpanders::flexFlow, "balance").get("flex-wrap"));
        assertEquals("fit-content(10px)", ExpandText.apply(ShorthandExpanders::flex, "1 1 fit-content(10px)").get("flex-basis"));
        assertEquals("calc(1)", ExpandText.apply(ShorthandExpanders::flex, "calc(1) calc(2 + 1) calc(3px)").get("flex-grow"));
        assertEquals("+.678E9", ExpandText.apply(ShorthandExpanders::flex, "+.678E9").get("flex-grow"));
        assertEquals("0", ExpandText.apply(ShorthandExpanders::flex, "1 1 0").get("flex-basis"), "係数 2 つの後の 0 は basis");
        assertTrue(ExpandText.apply(ShorthandExpanders::flex, "0 0 1").isEmpty(), "単位の無い 0 は係数");
        Map<String, String> font = ExpandText.apply(ShorthandExpanders::font, "calc(16px / 2) serif");
        assertEquals("calc(16px / 2)", font.get("font-size"), "数式の中の / で切らない");
        assertEquals("normal", font.get("line-height"));
        assertEquals("math", ExpandText.apply(ShorthandExpanders::font, "math serif").get("font-size"));
        assertEquals("calc(16px / 2)", ExpandText.apply(ShorthandExpanders::font, "12px/calc(16px / 2) serif").get("line-height"));
        assertEquals("round(5px,1px)", ExpandText.apply(v -> ShorthandExpanders.borderSide("top", v), "round(5px,1px) solid red").get("border-top-width"));
        assertEquals("none", ExpandText.apply(ShorthandExpanders::border, "1px solid red").get("border-image"), "border は border-image を戻す");
        Map<String, String> bg = ExpandText.apply(ShorthandExpanders::background, "image-set(url(a.png) 1x)");
        assertEquals("image-set(url(a.png) 1x)", bg.get("background-image"));
        assertEquals("transparent", bg.get("background-color"));
        assertEquals("cross-fade(red 33%, white 33%, blue)", ExpandText.apply(ShorthandExpanders::background, "cross-fade(red 33%, white 33%, blue)").get("background-image"));
        Map<String, String> mask = ExpandText.apply(ShorthandExpanders::mask, "url(a.png) no-clip luminance subtract");
        assertEquals("luminance", mask.get("mask-mode"));
        assertEquals("subtract", mask.get("mask-composite"));
        assertEquals("no-clip", mask.get("mask-clip"));
        assertEquals("border-box", mask.get("mask-origin"));
        Map<String, String> mask2 = ExpandText.apply(ShorthandExpanders::mask, "no-clip content-box");
        assertEquals("content-box", mask2.get("mask-origin"), "no-clip はどちらの順でも clip");
        assertEquals("no-clip", mask2.get("mask-clip"));
        assertEquals("0", ExpandText.apply(ShorthandExpanders::columns, "0").get("column-width"), "0 は段の幅（段の数は 1 以上）");
        assertEquals("calc(1 + 234)", ExpandText.apply(ShorthandExpanders::columns, "calc(1 + 234)").get("column-count"));
        assertEquals("linear-gradient(red,blue)", ExpandText.apply(ShorthandExpanders::listStyle, "square linear-gradient(red,blue) inside").get("list-style-image"));
        assertEquals("legacy left", ExpandText.apply(v -> AlignShorthands.pair("align-items", "justify-items", v), "stretch legacy left").get("justify-items"));
        assertEquals("auto [a b] auto", ExpandText.apply(ShorthandExpanders::gridTemplate, "\"a\" [a] [b] \"b\"").get("grid-template-rows"));
        assertFalse(DeclarationCheck.accepts("grid-template", "\"a\" [a] 10px"), "大きさは領域の文字列の直後だけ");
    }

    /** 再現: {@code var()} を含む重なるショートハンドは展開の表の固定の順で、後に書いた方が負けることがあった。 */
    @Test
    void pendingShorthandsExpandInDeclarationOrder() {
        try (View s = BulixEngine.html("<html><head><style>:root{--a:3px;--b:7px solid red}"
                        + "#x{border-top:var(--b);border-width:var(--a)}#y{border-width:var(--a);border-top:var(--b)}"
                        + "#z{--g:image-set(url(a.png) 1x);background:var(--g)}</style></head>"
                        + "<body><div id=x></div><div id=y></div><div id=z></div></body></html>")
                .size(100, 100).manualTime().build()) {
            s.frame(0, true);
            assertEquals("3px", s.window().getComputedStyle(s.window().getDocument().getElementById("x")).getPropertyValue("border-top-width"), "後に書いた border-width");
            assertEquals("7px", s.window().getComputedStyle(s.window().getDocument().getElementById("y")).getPropertyValue("border-top-width"), "後に書いた border-top");
            assertEquals("rgba(0, 0, 0, 0)", s.window().getComputedStyle(s.window().getDocument().getElementById("z")).getPropertyValue("background-color"),
                    "置き換えた値も文法で読み分ける（画像を色と読まない）");
        }
    }
}
