package com.nishiyu.enderframelib.core.css;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.css.StyleSheet.CascadeOrigin;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M3f-2（計画書 §1.16 の 2・3）: 規則の集合（{@link RuleSet}）は不変の値で、派生（索引・無効化セット・規則の事実）は集合の値の一部。
 * シートの規則が変わると集合ごと替わり、読み手は {@code ==} で比べる（版の数を持たない）。{@code style} 属性は、節が属性の値の
 * 実体と一緒に解いた組を持ち、値の実体が同じ間だけ使う（属性の版を持たない）。
 */
class RuleSetTest {

    private static RuleSet rules(String css) {
        return CssParser.parse(css, 800).rules();
    }

    @Test
    void factsAreDerivedFromTheRules() {
        RuleSet none = rules("p { color: red } .a { width: 10px }");
        assertFalse(none.usesHasSelectors());
        assertFalse(none.usesPositionalSelectors());
        assertFalse(none.usesInheritKeyword());
        assertFalse(none.usesContainerQueries());
        assertFalse(none.declaresContainers());
        assertFalse(none.usesCounters());
        assertFalse(none.usesCapitalize());
        assertEquals(0, none.interactiveRules().length);

        assertTrue(rules(".a:has(.b) { color: red }").usesHasSelectors());
        assertTrue(rules("li + li { color: red }").usesPositionalSelectors());
        assertTrue(rules("li:nth-child(2) { color: red }").usesPositionalSelectors());
        assertTrue(rules("td { border-color: INHERIT }").usesInheritKeyword());
        assertTrue(rules("@container (min-width: 10px) { .a { color: red } }").usesContainerQueries());
        assertTrue(rules(".c { container-type: inline-size }").declaresContainers());
        assertTrue(rules(".c { container: x / size }").declaresContainers());
        assertTrue(rules("h2 { counter-increment: section }").usesCounters());
        assertTrue(rules("p::before { content: counter(x) }").usesCounters());
        assertFalse(CssParser.parse("ol { counter-reset: list-item } summary { counter-increment: list-item 0 }", 800, CascadeOrigin.USER_AGENT)
                .rules().usesCounters(), "UA の暗黙の list-item だけなら使わない扱い");
        // 作者が list-item を増減・設定する文書は Counters が数える（番号の数え直しは暗黙の規則しか知らない。M8-16 ⑧）
        assertTrue(rules("ol { counter-reset: list-item 3 }").usesCounters());
        assertTrue(rules("li { counter-increment: list-item 0 }").usesCounters());
        assertFalse(rules("li { counter-increment: none }").usesCounters());
        assertTrue(rules("p { text-transform: Capitalize }").usesCapitalize());
        assertEquals(2, rules(".a:hover { color: red } .b:focus-visible { color: red } .c { color: red }").interactiveRules().length);
    }

    @Test
    void derivedValuesBelongToTheSetAndChangeOnlyWithIt() {
        StyleSheet sheet = CssParser.parse(".a { color: red }", 800);
        RuleSet before = sheet.rules();
        assertSame(before, sheet.rules(), "変わらなければ同じ集合");
        assertSame(sheet.index(), sheet.index(), "派生は集合の値の一部で、1 度だけ解く");
        assertSame(sheet.invalidationSets(), sheet.invalidationSets());
        StyleSheet.RuleIndex oldIndex = sheet.index();
        assertFalse(before.usesHasSelectors());

        sheet.merge(CssParser.parse(".x:has(.y) { color: blue }", 800));
        sheet.sortCascade();
        RuleSet after = sheet.rules();
        assertNotSame(before, after, "規則が変わったら集合ごと替わる");
        assertNotSame(oldIndex, sheet.index());
        assertTrue(after.usesHasSelectors());
        assertEquals(2, after.size());
        assertFalse(before.usesHasSelectors(), "前の集合の派生は変わらない（前の集合を持つ読み手は前の値を読む）");
        assertSame(oldIndex, before.index());
        assertEquals(1, before.size());
    }

    @Test
    void mediaChangesDoNotRebuildTheSet() {
        StyleSheet sheet = CssParser.parse("@media (min-width: 500px) { .w { color: red } } .a { color: blue }", 800);
        RuleSet before = sheet.rules();
        StyleSheet.RuleIndex index = sheet.index();
        assertTrue(sheet.updateMediaEnvironment(CssParser.MediaEnvironment.of(300, 300)));
        assertSame(before, sheet.rules(), "@media の有効・無効は集合の外の状態（派生は読まない）");
        assertSame(index, sheet.index());
        assertEquals(1, sheet.activeRuleCount());
    }

    @Test
    void emptySheetsShareTheEmptySet() {
        assertSame(RuleSet.EMPTY, new StyleSheet().rules());
        assertSame(RuleSet.EMPTY, CssParser.parse("", 800).rules());
        assertFalse(RuleSet.EMPTY.usesInheritKeyword());
        assertEquals(0, RuleSet.EMPTY.index().size());
    }

    @Test
    void importedRulesJoinTheSameSet() {
        CssParser.MediaEnvironment env = CssParser.MediaEnvironment.of(800, 600)
                .withImportResolver(url -> url.equals("x.css") ? ".imported:has(.b) { color: red }" : null);
        StyleSheet sheet = CssParser.parse("@import url(x.css); .own { color: blue }", env, CascadeOrigin.AUTHOR);
        assertEquals(List.of(".own", ".imported:has(.b)"), sheet.rules().stream().map(r -> r.selector).toList(), "カスケード順（詳細度）");
        assertTrue(sheet.usesHasSelectors());
    }

    @Test
    void styleAttributesAreParsedOncePerWrittenValue() {
        // 節は解いた組を属性の値の文字列と一緒に持ち、値の実体が同じ間だけ使う（版の数を持たない）
        com.nishiyu.enderframelib.core.dom.node.HtmlElement el = new com.nishiyu.enderframelib.core.dom.node.HtmlElement("div");
        DeclarationMemo memo = new StyleSheet().declarationMemo;
        el.setAttribute("style", "color: red; width: 10px !important");
        InlineDeclarations a = InlineDeclarations.of(el, el.getAttribute("style"), memo);
        assertSame(a, InlineDeclarations.of(el, el.getAttribute("style"), memo), "同じ値の間は解き直さない");
        assertEquals(1, a.normal().n);
        assertEquals(1, a.important().n);
        assertFalse(a.normalRevert());

        el.setAttribute("style", new String("color: red; width: 10px !important")); // 同じ字句でも書き直した値は別の実体
        InlineDeclarations b = InlineDeclarations.of(el, el.getAttribute("style"), memo);
        assertNotSame(a, b, "書き直した値は解き直す");
        assertSame(a.normal().values[0], b.normal().values[0], "宣言の値は文書の宣言の記憶（L1）で共有する");

        el.setAttribute("style", "width: revert-layer");
        InlineDeclarations c = InlineDeclarations.of(el, el.getAttribute("style"), memo);
        assertTrue(c.normalRevert());
        assertNull(c.important());

        el.removeAttribute("style");
        assertNull(InlineDeclarations.of(el, el.getAttribute("style"), memo));
        assertNull(el.inlineStyle(), "属性を消したら組も外す");
    }
}
