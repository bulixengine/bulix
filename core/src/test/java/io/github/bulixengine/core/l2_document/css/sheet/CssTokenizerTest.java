package io.github.bulixengine.core.l2_document.css.sheet;

import io.github.bulixengine.core.l2_document.css.model.*;

import io.github.bulixengine.core.l2_document.css.rule.Keyframes;
import io.github.bulixengine.core.l2_document.css.sheet.CssParser.CssTokenizer;
import io.github.bulixengine.core.l2_document.css.sheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.model.*;

/** 旧 CSS_PATTERN 正規表現が扱えなかったケースを固定する。 */
public class CssTokenizerTest {

    @Test
    public void testNestedBracesAreOneBlock() {
        List<CssTokenizer.Block> blocks =
                CssTokenizer.tokenize("@media (min-width: 100px) { .a { color: red; } .b { color: blue; } } .c { color: green; }");

        assertEquals(2, blocks.size());
        assertTrue(blocks.get(0).isAtRule());
        // 中身はネストしたブロックのまま保持され、再帰的にパースできる
        assertEquals(2, CssTokenizer.tokenize(blocks.get(0).body()).size());
        assertEquals(".c", blocks.get(1).prelude());
    }

    @Test
    public void testUrlAndStringsDoNotBreakDeclarations() {
        // url() の中のセミコロン・波括弧、文字列中のコロンで分割されないこと
        Map<String, String> decls = declarationsOf(
                "background: url(a;b{c}.png); content: \"a: b; c\"; color: red");

        assertEquals(3, decls.size());
        assertEquals("url(a;b{c}.png)", decls.get("background"));
        assertEquals("\"a: b; c\"", decls.get("content"));
        assertEquals("red", decls.get("color"));
    }

    @Test
    public void testCommentsAreStrippedOutsideStrings() {
        Map<String, String> decls = declarationsOf("color: red; /* background: blue; */ margin: 0");
        assertEquals(2, decls.size());
        assertEquals("red", decls.get("color"));
        assertEquals("0", decls.get("margin"));

        // 文字列リテラルの中はコメントとして扱わない
        assertEquals("\"/* keep */\"", declarationsOf("content: \"/* keep */\"").get("content"));
    }

    @Test
    public void testSelectorListSplitIgnoresCommasInsideParensAndBrackets() {
        assertEquals(List.of("a:not(.x, .y)", "b[title=\",\"]", "c"),
                CssTokenizer.splitSelectorList("a:not(.x, .y), b[title=\",\"], c"));
    }

    @Test
    public void testKeyframesAreParsedWithoutStringFlattening() {
        StyleSheet sheet = CssParser.parse(
                "@keyframes fade { from { opacity: 0; } to { opacity: 1; } } .x { color: red; }", 1920);

        assertEquals(1, sheet.rules().size(), "@keyframes 自体はルールにならない");
        Keyframes fade = sheet.keyframes.get("fade");
        assertEquals(2, fade.blocks().size());
        assertEquals(0f, fade.blocks().get(0).percent());
        assertEquals("0", fade.blocks().get(0).declarations().get("opacity"));
        assertEquals(100f, fade.blocks().get(1).percent());
        assertEquals("1", fade.blocks().get(1).declarations().get("opacity"));
    }

    @Test
    public void testImportantBeatsHigherSpecificity() {
        StyleSheet sheet = CssParser.parse("#a { color: blue; } .c { color: red !important; }", 1920);

        // 詳細度では #a が強いが、!important を持つ .c が最後（＝最強）に並ぶ
        StyleRule strongest = sheet.rules().get(sheet.rules().size() - 1);
        assertEquals(".c", strongest.selector);
        assertTrue(strongest.specificity.important());
        assertEquals("red", strongest.properties.get("color"), "!important の表記は値から除かれる");
    }

    @Test
    public void testMediaQueryListIsOr() {
        String css = "@media (max-width: 400px), (min-width: 1000px) { .x { color: red; } }";
        assertEquals(1, CssParser.parse(css, 300).activeRuleCount());
        assertEquals(1, CssParser.parse(css, 1200).activeRuleCount());
        assertEquals(0, CssParser.parse(css, 700).activeRuleCount(), "どちらの条件も満たさない幅では外れる");

        // CSS を読み直さず、ビューポートが変わったときに条件だけ評価し直す
        StyleSheet sheet = CssParser.parse(css, 300);
        assertEquals(1, sheet.activeRuleCount());
        assertTrue(sheet.updateMediaEnvironment(CssParser.MediaEnvironment.of(700, 0)), "有効な規則が変われば true");
        assertEquals(0, sheet.activeRuleCount());
        assertFalse(sheet.updateMediaEnvironment(CssParser.MediaEnvironment.of(710, 0)), "変わらなければ false");
        assertTrue(sheet.updateMediaEnvironment(CssParser.MediaEnvironment.of(1200, 0)));
        assertEquals(1, sheet.activeRuleCount());
    }

    /** 宣言ブロックの本文をプロパティ → 値に（本番の {@link CssSyntax#parseDeclarationList}。{@code !important} は値に残す）。 */
    private static Map<String, String> declarationsOf(String body) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (var d : CssSyntax.parseDeclarationList(body)) {
            out.remove(d.name());
            out.put(d.name(), d.important() ? d.valueText() + " !important" : d.valueText());
        }
        return out;
    }
}
