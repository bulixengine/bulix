package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;

/**
 * BX-019 のカスケードの土台（{@code @import} の {@code layer()} / {@code supports()}、ユーザー起源、
 * 規則の索引、無効化セット、キーワードの型）を固定する。
 */
public class CascadeInfrastructureTest {

    private static final int VIEWPORT = 400;

    // ---- @import

    @Test
    public void testImportIntoALayerLosesToUnlayeredRules() {
        Map<String, String> files = Map.of("lib.css", "div { color: #111111; }");
        StyleSheet sheet = TestSheets.importing("@import url(lib.css) layer(lib); div { color: #222222; }",
                MediaEnvironment.of(VIEWPORT, VIEWPORT), files::get);
        assertEquals("#222222", colorOf(sheet, "<div id=\"a\">x</div>"));
    }

    @Test
    public void testImportSupportsConditionGatesTheFile() {
        Map<String, String> files = Map.of("grid.css", "div { color: #333333; }", "never.css", "div { color: #444444; }");
        StyleSheet sheet = TestSheets.importing(
                "@import 'grid.css' supports(display: grid); @import 'never.css' supports(not (display: flex));",
                MediaEnvironment.of(VIEWPORT, VIEWPORT), files::get);
        assertEquals("#333333", colorOf(sheet, "<div id=\"a\">x</div>"));
    }

    // ---- 起源

    @Test
    public void testUserOriginSitsBetweenUserAgentAndAuthorAndImportantReverses() {
        StyleSheet normal = TestSheets.over(CascadeOrigin.USER, "div { color: #aaaaaa; }", "div { color: #bbbbbb; }");
        assertEquals("#bbbbbb", colorOf(normal, "<div id=\"a\">x</div>"));
        StyleSheet important = TestSheets.over(CascadeOrigin.USER, "div { color: #aaaaaa !important; }",
                "div { color: #bbbbbb !important; }");
        assertEquals("#aaaaaa", colorOf(important, "<div id=\"a\">x</div>"));
    }

    // ---- 規則の索引

    @Test
    public void testRuleIndexOnlyReturnsRulesTheElementCanMatch() {
        StyleSheet sheet = CssParser.parse("""
                #a { color: red; } .b { color: red; } p { color: red; } span.c { color: red; } * { color: red; }
                [title] { color: red; }
                """, VIEWPORT);
        HtmlNode root = HtmlParser.parse("<div id=\"a\" class=\"b\"></div><p id=\"p\"></p>");
        HtmlNode div = root.getElementById("a");
        HtmlNode paragraph = root.getElementById("p");
        List<String> forDiv = selectorsOf(sheet.index().candidates(div));
        List<String> forParagraph = selectorsOf(sheet.index().candidates(paragraph));
        assertTrue(forDiv.containsAll(List.of("#a", ".b", "*", "[title]")));
        assertFalse(forDiv.contains("p"));
        assertFalse(forDiv.contains("span.c"));
        assertTrue(forParagraph.containsAll(List.of("p", "*", "[title]")));
        assertFalse(forParagraph.contains("#a"));
        assertFalse(forParagraph.contains(".b"));
    }

    @Test
    public void testRuleIndexKeepsCascadeOrderWeakestFirst() {
        StyleSheet sheet = CssParser.parse(".x { color: red; } #a { color: blue; } div { color: lime; }", VIEWPORT);
        HtmlNode div = HtmlParser.parse("<div id=\"a\" class=\"x\"></div>").getElementById("a");
        assertEquals(List.of("div", ".x", "#a"), selectorsOf(sheet.index().candidates(div)));
    }

    // ---- 無効化セット

    @Test
    public void testInvalidationSetsNarrowTheAffectedRange() {
        StyleSheet sheet = CssParser.parse("""
                .open .item { color: red; }
                .card:has(.flag) { color: red; }
                .a + .b { color: red; }
                """, VIEWPORT);
        InvalidationSets sets = InvalidationSets.build(sheet.rules().list());
        assertEquals("desc[.item]", sets.forClass("open").toString());
        assertEquals("ancestors", sets.forClass("flag").toString());
        assertEquals("sib1[.b]", sets.forClass("a").toString());
        // 読まれていない class は何も汚さない
        assertTrue(sets.forClass("unrelated").isEmpty());
    }

    /**
     * BX-262 ⑩: {@code :has()} の持ち主の範囲。主語（{@code :is()}・{@code :not()} の中の主語も同じ要素）なら祖先、先頭が {@code +}・{@code ~} なら
     * 兄弟も（{@code +} の連なりの数だけ前。{@code ~} は限り無し）。主語でない・{@code of S} の中・引数の入れ子が結合子を持つなら絞れない。
     */
    @Test
    public void testHasReachLocatesTheOwners() {
        Object[][] cases = {
                {".card:has(.flag) { color: red }", InvalidationSets.HAS_ANCESTORS, 0},
                {"p:not(:has(> b)) { color: red }", InvalidationSets.HAS_ANCESTORS, 0},
                {".x:is(.p .q:has(b)) { color: red }", InvalidationSets.HAS_ANCESTORS, 0},
                {"h1:has(+ h2) { color: red }", InvalidationSets.HAS_ANCESTORS | InvalidationSets.HAS_SIBLINGS, 1},
                {"h1:has(+ h2 + p .x) { color: red }", InvalidationSets.HAS_ANCESTORS | InvalidationSets.HAS_SIBLINGS, 2},
                {"h1:has(~ h2) { color: red }", InvalidationSets.HAS_ANCESTORS | InvalidationSets.HAS_SIBLINGS, InvalidationSets.UNBOUNDED},
                {"h1:has(+ h2:has(~ p)) { color: red }", 0, 0}, // :has() の中の :has() は仕様で無効（規則ごと捨てる）
                {".a:has(.x) .b { color: red }", InvalidationSets.HAS_ELSEWHERE, 0},
                {"li:nth-child(2 of :has(.x)) { color: red }", InvalidationSets.HAS_ELSEWHERE, 0},
                {".a:has(:is(.x .b)) { color: red }", InvalidationSets.HAS_ELSEWHERE, 0},
                {".a:has(:not(.x + .b)) { color: red }", InvalidationSets.HAS_ELSEWHERE, 0},
                {".a .b { color: red }", 0, 0},
        };
        for (Object[] c : cases) {
            InvalidationSets sets = InvalidationSets.build(CssParser.parse((String) c[0], VIEWPORT).rules().list());
            assertEquals((int) c[1], sets.hasReach(), (String) c[0]);
            assertEquals((int) c[2], sets.hasSiblingReach(), (String) c[0]);
        }
    }

    @Test
    public void testInvalidationSetsAreEmptyWhenNoRuleReadsMutableState() {
        StyleSheet sheet = CssParser.parse("div { color: red; } p { margin: 1px; }", VIEWPORT);
        assertTrue(InvalidationSets.build(sheet.rules().list()).isEmpty());
    }

    // ---- キーワードの型

    @Test
    public void testKeywordPropertiesAreReadAsEnumsWithRegisteredInitialValue() {
        TestBoxes.Box root = layout("""
                <style>.f { position: relative; box-sizing: border-box; overflow-x: hidden; }</style>
                <div class="f" id="a"></div><div id="b"></div>
                """);
        ComputedStyle styled = find(root, "a").style();
        ComputedStyle plain = find(root, "b").style();
        assertEquals(Position.RELATIVE, styled.typed().box.position);
        assertEquals(CssKeywords.BoxSizing.BORDER_BOX, styled.typed().box.boxSizing);
        assertEquals(Overflow.HIDDEN, styled.overflowX());
        assertEquals(Position.STATIC, plain.typed().box.position);
        assertEquals(Overflow.VISIBLE, plain.overflowY());
    }

    // ---- helpers

    private static List<String> selectorsOf(List<StyleRule> rules) {
        return rules.stream().map(r -> r.selector).collect(Collectors.toList());
    }

    private static String colorOf(StyleSheet sheet, String html) {
        HtmlNode root = HtmlParser.parse(html);
        HtmlNode node = root.getElementById("a");
        assertNotNull(node);
        return StyleResolver.finalizeComputedStyle(
                StyleResolver.resolveDeclarations(node, Map.of(), sheet, SelectorMatcher.STATIC_ATTRIBUTES).toMap(), sheet, Map.of())
                .get(CssProperty.COLOR);
    }

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", VIEWPORT, VIEWPORT);
        return TestBoxes.root(FrameRender.document(doc, VIEWPORT, VIEWPORT, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getId())) return box;
        for (TestBoxes.Box child : TestBoxes.elements(box)) {
            TestBoxes.Box hit = find(child, id);
            if (hit != null) return hit;
        }
        return null;
    }
}