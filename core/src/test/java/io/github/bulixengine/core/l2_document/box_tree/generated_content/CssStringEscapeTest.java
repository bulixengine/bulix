package io.github.bulixengine.core.l2_document.box_tree.generated_content;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 生成内容の文字列のエスケープ（CSS Syntax 3 §4.3.5・§4.3.7。BX-345 ⑨）: {@code content}・{@code quotes}・{@code list-style-type} の
 * {@code <string>} と {@code counters()} の区切りは字句の読み手が解いた値で描く。以前は値を 1 字ずつ手で切り出し、{@code content} は
 * {@code \} の次の 1 字をそのまま出し（{@code "\A"} が {@code A}、{@code "\627 "} が {@code 627 }）、{@code list-style-type} は
 * {@code \} ごと出した。期待値は WPT（CSS2/generated-content の content-newline-001・content-white-space-00x・content-171〜174、
 * css-lists の list-style-type-string-005a・-005b・-006・-007・list-marker-rtl-string-width）に合わせる。
 * マーカーの {@code text-align} は項目から継がない（複数行のマーカーで表に出た。css-pseudo/marker-text-align-001）。
 */
class CssStringEscapeTest {

    private static SpikeView view(String css, String body) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>", 600, 400);
        v.frame();
        return v;
    }

    private static BoxNode find(BoxNode b, HtmlNode n) {
        if (b.node == n && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode r = find(b.children.get(i), n);
            if (r != null) return r;
        }
        return null;
    }

    private static String before(SpikeView v, String id) {
        BoxNode b = find(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        BoxNode p = b.pseudoChild(BoxNode.Pseudo.BEFORE);
        assertNotNull(p, id + "::before");
        return p.children.get(0).text;
    }

    private static String marker(SpikeView v, String id) {
        BoxNode b = find(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        BoxNode m = b.marker();
        assertNotNull(m, id + "::marker");
        return m.children.get(0).text;
    }

    @Test
    void contentStringsDecodeHexEscapesQuotesAndLineContinuations() {
        SpikeView v = view("#hex::before{content:\"\\627 \\644 x\"}"
                        + " #quote::before{content:\"a\\\"b\\\\c\" 'd\\'e'}"
                        + " #cont::before{content:\"a\\\nb\"}"
                        + " #nl::before{content:\"x\\A y\";white-space:pre}"
                        + " #nl6::before{content:\"x\\00000Ay\";white-space:pre}"
                        + " #plain::before{content:\"\\41 B\"}",
                "<p id=hex></p><p id=quote></p><p id=cont></p><p id=nl></p><p id=nl6></p><p id=plain></p>");
        assertEquals("\u0627\u0644x", before(v, "hex"), "16 進のエスケープの後ろの空白 1 つはエスケープの一部");
        assertEquals("a\"b\\cd'e", before(v, "quote"));
        assertEquals("ab", before(v, "cont"), "文字列の中の \\ と改行は行継続（何も出さない）");
        assertEquals("x\ny", before(v, "nl"), "\\A は改行（white-space: pre で保つ）");
        assertEquals("x\ny", before(v, "nl6"), "6 桁の 16 進");
        assertEquals("AB", before(v, "plain"));
    }

    @Test
    void escapedNewlineCollapsesToASpaceUnderNormalWhiteSpace() {
        SpikeView v = view("#p::before{content:\"one\\Atwo\"}", "<p id=p></p>");
        assertEquals("one two", before(v, "p"));
    }

    @Test
    void quotesPropertyDecodesEscapes() {
        SpikeView v = view("p{quotes:\"\\201C\" \"\\201D\" '\\2018' '\\2019'} q::before{content:open-quote} q::after{content:close-quote}",
                "<p><q id=q>x<q id=i>y</q></q></p>");
        assertEquals("\u201C", before(v, "q"));
        assertEquals("\u2018", before(v, "i"), "2 段目の組");
    }

    @Test
    void listStyleTypeStringDecodesEscapes() {
        SpikeView v = view("li{list-style-type:\"\\627 \\644 \"} #b{list-style-type:'\\2022  '} #c{list-style-type:\"#\"}",
                "<ol><li id=a>a</li><li id=b>b</li><li id=c>c</li></ol>");
        assertEquals("\u0627\u0644", marker(v, "a").trim());
        assertEquals("\u2022", marker(v, "b").trim());
        assertEquals("#", marker(v, "c").trim());
    }

    @Test
    void markerDoesNotTakeTextAlignFromTheItemOrItsOwnRule() {
        // 複数行のマーカー（\A が改行になって初めてできる）の揃えは項目の text-align に依らない（css-pseudo/marker-text-align-001）
        SpikeView v = view("li{text-align:end;text-align-last:end;white-space:pre} #b::marker{text-align:center;text-align-last:right}"
                + " ol{list-style-type:\"[m]\\A longtext\"}", "<ol><li id=a>a</li><li id=b>b</li></ol>");
        for (String id : List.of("a", "b")) {
            BoxNode m = find(v.boxRoot(), v.byId(id)).marker();
            assertNotNull(m, id);
            assertEquals("[m]\nlongtext", m.children.get(0).text);
            assertEquals(TextAlign.START, m.style.inherited.textAlign, id);
            assertEquals(PropertyKeywords.TextAlignLast.AUTO, m.style.inherited.textAlignLast, id);
        }
    }

    @Test
    void countersSeparatorAndCounterStyleStillResolve() {
        SpikeView v = view("ol{counter-reset:c} li{counter-increment:c}"
                        + " li::before{content:counters(c, \"\\2D \") ' ' counter(c, upper-roman)}",
                "<ol><li>x<ol><li id=n>y</li><li id=m>z</li></ol></li></ol>");
        assertEquals(List.of("1-1 I", "1-2 II"), List.of(before(v, "n"), before(v, "m")));
    }

    @Test
    void alternativeTextAfterTheSlashIsNotRendered() {
        SpikeView v = view("#p::before{content:\"shown\" / \"alt\"} #q::before{content:\"a\" attr(data-x) / attr(title)}",
                "<p id=p></p><p id=q data-x=B title=T></p>");
        assertEquals("shown", before(v, "p"));
        assertEquals("aB", before(v, "q"));
    }
}
