package io.github.bulixengine.core.l2_document.css.stylesheet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import org.junit.jupiter.api.Test;

/**
 * BX-312B: 無効化セットの範囲は、規則の主語の特徴で子孫・兄弟の的を絞り（Blink の invalidation set の特徴）、兄弟は {@code +} の段の数までに
 * 限る。状態は全 31 ビットをビットごとの表で引く。以前は子孫・兄弟を関係の種類だけで持ち、部分木・後続の兄弟を全て解き直していた。
 */
class InvalidationScopeTest {

    private static InvalidationSets sets(String css) {
        return InvalidationSets.build(CssParser.parse(css, 800).rules().list());
    }

    /** class {@code a} を変えたときの範囲の、テストで読む形（{@link InvalidationScope#toString}）。 */
    private static String forA(String css) {
        return sets(css).forClass("a").toString();
    }

    @Test
    void descendantAndSiblingScopesCarryTheSubjectFeature() {
        String[][] cases = {
                {".a .b { color: red }", "desc[.b]"},
                {".a > .b { color: red }", "desc[.b]"},
                {".a .b .c { color: red }", "desc[.c]"},
                {".a div.b { color: red }", "desc[.b]"},          // 最も絞れる 1 つ（class はタグより先）
                {".a span { color: red }", "desc[span]"},
                {".a #k { color: red }", "desc[#k]"},
                {".a [data-x] { color: red }", "desc[[data-x]]"},
                {".a :is(.x, .y) { color: red }", "desc[.x,.y]"},  // :is() の選択肢が全て特徴を持てばその和
                {".a :where(.x, span) { color: red }", "desc[.x,span]"},
                {".a :is(.x, *) { color: red }", "desc[*]"},       // 1 つでも特徴が無ければ部分木の全て
                {".a :not(.x) { color: red }", "desc[*]"},         // 否定は的にならない
                {".a * { color: red }", "desc[*]"},
                {".a :hover { color: red }", "desc[*]"},
                {".a .b::before { content: 'x' }", "desc[.b]"},    // 擬似要素の持ち主
                {".a + .b { color: red }", "sib1[.b]"},
                {".a ~ .b { color: red }", "sib~[.b]"},
                {".a + .b + .c { color: red }", "sib2[.c]"},
                {".a ~ .b + .c { color: red }", "sib~[.c]"},
                {".a + .b .c { color: red }", "sibsub1[.b > .c]"},
                {".a ~ :is(.b, .d) > .c { color: red }", "sibsub~[.b,.d > .c]"},
                {".z .a + .b { color: red }", "sib1[.b]"},
                {".a + .b .c, .a .d { color: red }", "desc[.d] sibsub1[.b > .c]"},
                {".a { color: red }", "self"},
                {".a.b { color: red }", "self"},
                {".p:has(.a) { color: red }", "ancestors"},
                {".p:has(+ .a) { color: red }", "ancestors preceding1"},
                {".p:has(+ .x + .a) { color: red }", "ancestors preceding2"},
                {".p:has(~ .a) { color: red }", "ancestors preceding"},
                {".p:has(.a) .q { color: red }", "whole"},
        };
        for (String[] c : cases) assertEquals(c[1], forA(c[0]), c[0]);
    }

    @Test
    void inheritedLanguageReachesTheSubjectsInTheSubtree() {
        assertEquals("self desc[p]", sets("p:lang(en) { color: red }").forAttribute("lang").toString());
        assertEquals("self desc[.x]", sets(":lang(en) .x { color: red }").forAttribute("lang").toString());
        assertEquals("self desc[*] ancestors", sets(".o:has(:dir(rtl)) { color: red }").forAttribute("dir").toString());
    }

    /**
     * {@code of S} の中の変化は、自身の一致と兄弟の数える位置を変える。主語なら自身と主語の特徴を持つ兄弟、主語でなければ（S に一致した要素の
     * 子孫・兄弟の子孫に及ぶ）文書全体（以前は自身だけを書き、{@code :nth-child(1 of .a) .y} の子孫を古いまま残した）。
     */
    @Test
    void ofSelectorReachesThePositionPeers() {
        assertEquals("self sib~[li] preceding", forA("li:nth-child(1 of .a) { color: red }"));
        assertEquals("whole", forA("li:nth-child(1 of .a) .y { color: red }"));
    }

    /** 状態は全 31 ビットを引く（以前の組ごとの表は下位 6 ビットだけで、それより上は問い合わせのたびに作り直していた）。 */
    @Test
    void everyStateBitHasItsOwnScope() {
        InvalidationSets s = sets("""
                .t:hover .x { color: red }
                details:open + .y { color: red }
                .pop:popover-open .z { color: red }
                dialog:modal ~ .w { color: red }
                """);
        assertEquals("desc[.x]", s.forState(ElementState.HOVER).toString());
        assertEquals("sib1[.y]", s.forState(ElementState.OPEN).toString());
        assertEquals("desc[.z]", s.forState(ElementState.POPOVER_OPEN).toString());
        assertEquals("sib~[.w]", s.forState(ElementState.MODAL).toString());
        assertEquals("desc[.x,.z]", s.forState(ElementState.HOVER | ElementState.POPOVER_OPEN).toString());
        assertTrue(s.forState(ElementState.FOCUS).isEmpty());
        assertFalse(s.isEmpty());
    }

    @Test
    void targetsMatchLikeTheSelectorMatcher() {
        HtmlNode root = HtmlParser.parse("<div id=r><p id=k class='b  c'>x</p><span data-x=''>y</span><i>z</i></div>");
        HtmlNode p = root.getElementById("k"), span = p.parent().children().get(1), i = p.parent().children().get(2);
        InvalidationTarget c = sets(".a .c { color: red }").forClass("a").descendants();
        assertTrue(c.matches(p));
        assertFalse(c.matches(span));
        InvalidationTarget attr = sets(".a [data-x] { color: red }").forClass("a").descendants();
        assertTrue(attr.matches(span));
        assertFalse(attr.matches(p));
        InvalidationTarget tag = sets(".a i, .a #k { color: red }").forClass("a").descendants();
        assertEquals("#k,i", tag.toString());
        assertTrue(tag.matches(i), "タグ");
        assertTrue(tag.matches(p), "id");
        assertFalse(tag.matches(span));
        // 子孫の Bloom の足切り: 的の class を持つ節が部分木に無ければ飛ばす（属性の特徴は足切りしない）
        HtmlNode r = root.getElementById("r");
        assertFalse(c.rejectsSubtree(r));
        String absent = null; // Bloom は偽陽性を許すので、部分木の Bloom に確実に無い名前を選ぶ
        for (int n = 0; absent == null && n < 100; n++) {
            long bits = io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex.nameBits("nowhere" + n);
            if (!io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex.mayContain(
                    io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex.subtreeBloom(r), bits)) absent = "nowhere" + n;
        }
        assertTrue(sets(".a ." + absent + " { color: red }").forClass("a").descendants().rejectsSubtree(r), absent);
        assertFalse(sets(".a [nowhere] { color: red }").forClass("a").descendants().rejectsSubtree(r));
        assertFalse(InvalidationTarget.ANY.rejectsSubtree(r));
    }
}
