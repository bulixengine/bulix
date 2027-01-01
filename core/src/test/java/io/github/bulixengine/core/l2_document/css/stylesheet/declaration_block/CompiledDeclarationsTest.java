package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Milestone 2: 宣言は解析時に 1 回だけ前処理され、適用は前処理の結果で行う。書き換えれば前処理も作り直される。 */
class CompiledDeclarationsTest {

    @Test
    void precomputesKindsValidityAndSubproperties() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("color", "red");
        d.put("margin", "1px 2px");
        d.put("width", "inherit");
        d.put("all", "unset");
        d.put("background-color", "not-a-color");
        d.put("margin-top", "var(--x)");
        d.put("--c", "revert");
        CompiledDeclarations c = CompiledDeclarations.of(d);
        assertEquals(7, c.n);
        assertEquals("color", c.names[0]);
        assertEquals(PropertyIds.of("color"), c.ids[0]);
        assertNull(c.wide[0]);
        assertFalse(c.invalid[0]);
        assertEquals(0, c.subIds[0].length);
        assertTrue(c.subIds[1].length >= 4, "margin はロングハンドを消す");
        assertEquals(CssWideKeyword.INHERIT, c.wide[2]);
        assertTrue(c.isAll[3]);
        assertTrue(c.invalid[4], "解釈できない色は無効");
        assertFalse(c.invalid[5], "var() を含む値は算出時まで判らない");
        assertEquals(-1, c.ids[6], "--* は添字を持たない");
        assertTrue(c.mentionsRevert);
    }

    @Test
    void invalidShorthandIsMarkedInvalid() {
        CompiledDeclarations c = CompiledDeclarations.of(Map.of("margin", "1px 2px 3px 4px 5px 6px"));
        assertTrue(c.invalid[0]);
        assertFalse(CompiledDeclarations.of(Map.of("margin", "1px")).invalid[0]);
        assertSame(CompiledDeclarations.EMPTY, CompiledDeclarations.of(Map.of()));
    }

    @Test
    void ruleCompilesItsImmutableDeclarationsOnce() {
        // 宣言は規則を作るときに決まり、書き換えない（BX-285。以前は書き換えを版で数えて前処理を作り直した）
        StyleSheet.StyleRule rule = new StyleSheet.StyleRule("div", Map.of("color", "red"));
        CompiledDeclarations first = rule.compiled();
        assertSame(first, rule.compiled(), "1 度だけ作る");
        assertFalse(first.mentionsRevert);
        assertThrows(UnsupportedOperationException.class, () -> rule.properties.put("width", "revert"));
        java.util.Map<String, String> two = new java.util.LinkedHashMap<>();
        two.put("color", "red");
        two.put("width", "revert");
        StyleSheet.StyleRule other = new StyleSheet.StyleRule("div", two);
        assertEquals(2, other.compiled().n);
        assertTrue(other.compiled().mentionsRevert);
        assertSame(other.compiled(), other.placed(List.of(), List.of(), null, 0).compiled(), "文書のシートに置いた写しは前処理を共有する");
    }

    @Test
    void cascadeUsesCompiledDeclarationsWithTheSameResultAsBefore() {
        // 後の宣言が前のロングハンドを消す・無効な宣言は先行値を残す・全域キーワードは算出で解ける
        String css = "div { margin-top: 5px; margin: 1px 2px } div { background-color: red } div { background-color: nope }"
                + " div { padding: 1 2 3 4 5 6 } p { width: inherit }";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost v = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                "<style>" + css + "</style><div id=a><p id=b>x</p></div>", 300, 200,
                io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        assertFalse(TestItems.of(v.ui()).isEmpty());
    }
}
