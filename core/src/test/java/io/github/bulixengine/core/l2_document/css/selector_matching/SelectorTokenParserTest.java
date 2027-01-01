package io.github.bulixengine.core.l2_document.css.selector_matching;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 字句から読むセレクタの解析（BX-312A）。CSS Syntax 3 の字句（注釈・エスケープ・{@code An+B} の字句の規則）・CSSOM の {@code selectorText}
 * の直列化・Selectors 4 の有効性（寛容なリスト・{@code :has()} の入れ子・擬似要素の後ろ）・DOM の {@code SyntaxError} を外から見る。
 */
class SelectorTokenParserTest {

    private static String text(String selector) {
        Selector s = SelectorParser.parse(selector);
        assertTrue(s.isValid(), () -> selector + " は有効のはず");
        return s.text();
    }

    private static boolean valid(String selector) {
        return SelectorParser.parse(selector).isValid();
    }

    private static int rules(String css) {
        return CssParser.parse(css, 800, CascadeOrigin.AUTHOR).rules().list().size();
    }

    @Test
    void commentsAreDroppedByTheTokenizerNotByTextReplacement() {
        // 注釈は字句の境目になるだけで空白ではない: a/**/.b は 1 つの複合セレクタ
        assertEquals("a.b", text("a/**/.b"));
        assertEquals("a .b", text("a /**/ .b"));
        assertEquals(1, rules("a/**/.b{color:red}"));
        // 文字列の中の注釈らしき字は値のまま
        assertEquals("[title=\"/**/\"]", text("[title='/**/']"));
    }

    @Test
    void anPlusBFollowsTheTokenRulesAndSerializesCanonically() {
        assertEquals(":nth-child(2n+1)", text(":nth-child(odd)"));
        assertEquals(":nth-child(2n)", text(":nth-child(even)"));
        assertEquals(":nth-child(-n+3)", text(":nth-child(-n+3)"));
        assertEquals(":nth-child(3n-2)", text(":nth-child( +3n - 2 )"));
        assertEquals(":nth-child(n)", text(":nth-child(1n+0)"));
        assertEquals(":nth-child(5)", text(":nth-child(0n+5)"));
        // + の後ろに空白は置けない。符号つきの数の後ろに符号は重ねない
        assertFalse(valid(":nth-child(+ 2n)"));
        assertFalse(valid(":nth-child(2n + -1)"));
        assertFalse(valid(":nth-child(2.5n)"));
        assertFalse(valid(":nth-child()"));
        // of S は nth-child だけ。nth-of-type には書けない
        assertEquals(":nth-child(2n+1 of .a)", text(":nth-child(odd of .a)"));
        assertFalse(valid(":nth-of-type(odd of .a)"));
    }

    @Test
    void serializationFollowsCssom() {
        assertEquals("div > p", text("div>p"));
        assertEquals("a + b ~ c d", text("a+b~c   d"));
        assertEquals(".a", text("*.a"));
        assertEquals("*", text("*"));
        assertEquals("[a=\"v\" i]", text("[a=v i]"));
        assertEquals("[a]", text("[ a ]"));
        assertEquals("::before", text(":before"));
        assertEquals(".a::after", text(".a::after"));
        assertEquals("#\\31 23", text("#\\31 23"));
        assertEquals(":is(.a, .b)", text(":is(.a,.b)"));
        // 寛容なリストの読めない引数は前後の空白を除いてそのまま
        assertEquals(":is(.a, :made-up)", text(":is(.a, :made-up )"));
    }

    @Test
    void forgivingListsKeepTheSelectorButSupportsSeesTheDroppedArgument() {
        Selector s = SelectorParser.parse(":is(:made-up, .a)");
        assertTrue(s.isValid(), "寛容なリストは読めない引数を捨てて残す");
        assertFalse(s.isSupported(), "捨てた引数があれば @supports selector() は偽");
        assertTrue(SelectorParser.parse(":is(.a)").isSupported());
        assertEquals(1, rules("@supports selector(:is(.a)) { a { color: red } }"));
        assertEquals(0, rules("@supports selector(:is(:made-up, .a)) { a { color: red } }"));
        // :not() と :has() は寛容でない
        assertFalse(valid(":not(:made-up, .a)"));
        assertFalse(valid(":has(:made-up, .a)"));
        // 壊れた字句（対の無い閉じ括弧）は寛容なリストでも救わない
        assertFalse(valid(":is(.a ] )"));
        // 規則の前置きのリストは 1 つでも無効なら規則ごと捨てる
        assertEquals(0, rules(".a, :made-up { color: red }"));
        assertNull(SelectorParser.parseList(".a, :made-up"));
        assertNull(SelectorParser.parseList(""));
    }

    @Test
    void hasCannotNestEvenThroughIs() {
        assertTrue(valid(":has(> .a, + .b)"));
        assertFalse(valid(":has(:has(.a))"));
        // :is() は寛容なので中の :has() を捨てて残る（@supports では偽）
        assertTrue(valid(":has(:is(:has(.a)))"));
        assertFalse(SelectorParser.parse(":has(:is(:has(.a)))").isSupported());
        assertFalse(valid(":has(::before)"));
    }

    @Test
    void pseudoElementsComeLastAndOnlyUserActionPseudoClassesFollowThem() {
        assertFalse(valid("::before .a"), "擬似要素は最後の複合セレクタだけ");
        assertFalse(valid("::before.a"));
        assertTrue(valid("::before:hover"));
        assertFalse(valid("::before:first-child"));
        assertFalse(SelectorParser.parse(":is(::before)").isSupported(), "擬似要素は :is() の引数に書けない（捨てる）");
        assertFalse(valid("::before::before"));
        Selector marker = SelectorParser.parse("::before::marker");
        assertTrue(marker.isValid(), "::before と ::after の後ろは ::marker（CSS Pseudo 4）");
        assertEquals(PseudoType.BEFORE, SelectorParser.parse("li::before").pseudoElement());
        assertTrue(valid("::part(foo):state(x)"));
        assertTrue(valid("::part(foo):checked"));
        assertFalse(valid("::part(foo):first-child"));
        assertTrue(valid("::slotted(.a)::before"));
        assertFalse(valid("::slotted(.a):hover"));
        assertFalse(valid("::made-up"));
    }

    @Test
    void onlyTheAnyAndNoNamespacePrefixesAreAccepted() {
        assertTrue(valid("*|a"));
        assertTrue(valid("|a"));
        assertTrue(valid("[*|title]"));
        assertFalse(valid("svg|rect"), "@namespace を持たないので接頭辞は宣言されていない");
        assertEquals("|a", text("|a"));
    }

    @Test
    void scopeOutsideAtScopeIsTheRootAndInsideIsTheScopingRoot() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(
                "<html><body><div class=card><p class=t>in</p></div><p class=t>out</p></body></html>");
        HtmlElement html = (HtmlElement) doc.getDocumentElement();
        assertTrue(html.matches(":scope"));
        assertEquals((0 << 16) | (1 << 8), spec(SelectorParser.parse(":scope")), ":scope は擬似クラス 1 つ分");
        // @scope の中の :scope は根の要素（:where(root) を指し、規則の詳細度は :scope の擬似クラス 1 つ分だけ足す）
        List<StyleSheet.StyleRule> list = CssParser.parse("@scope (.card) { :scope > .t { color: red } }", 800,
                CascadeOrigin.AUTHOR).rules().list();
        assertEquals(1, list.size());
        Selector s = list.getFirst().parsedSelector();
        HtmlElement in = (HtmlElement) doc.querySelector(".card > .t");
        HtmlElement out = (HtmlElement) doc.querySelector("body > .t");
        assertTrue(s.matches(in));
        assertFalse(s.matches(out));
        assertEquals((0 << 16) | (2 << 8), spec(s));
    }

    private static int spec(Selector s) {
        return (s.specificity().id() << 16) | (s.specificity().clazz() << 8) | s.specificity().type();
    }

    @Test
    void domQueriesThrowSyntaxErrorForInvalidSelectors() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<html><body><p id=a class=x>p</p></body></html>");
        HtmlElement p = (HtmlElement) doc.getElementById("a");
        for (String bad : List.of("", "  ", "p:made-up", "p >", "::before .a", "svg|rect", ":nth-child(+ 2n)")) {
            DOMException e = assertThrows(DOMException.class, () -> doc.querySelector(bad), bad);
            assertEquals("SyntaxError", e.getName(), bad);
            assertEquals(DOMException.SYNTAX_ERR, e.getCode(), bad);
            assertThrows(DOMException.class, () -> doc.querySelectorAll(bad), bad);
            assertThrows(DOMException.class, () -> p.matches(bad), bad);
            assertThrows(DOMException.class, () -> p.closest(bad), bad);
        }
        assertSame(p, doc.querySelector("p.x"));
        assertTrue(p.matches(":is(:made-up, p)"), "寛容なリストは投げない");
        assertFalse(p.matches("p::before"), "擬似要素を含むセレクタは要素に一致しない");
        assertNotNull(p.closest("body"));
    }
}
