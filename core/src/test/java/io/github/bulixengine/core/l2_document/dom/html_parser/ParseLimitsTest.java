package io.github.bulixengine.core.l2_document.dom.html_parser;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l2_document.dom.html_parser.ParseLimits;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** パーサーの資源上限: 既定で実用サイズを通し、超過は strict で例外、lenient で切り捨て。 */
public class ParseLimitsTest {

    private static int count(HtmlNode n, String tag) {
        int c = tag.equals(n.tag) ? 1 : 0;
        for (HtmlNode ch : n.children()) c += count(ch, tag);
        return c;
    }

    @Test
    void defaultLimitsKeepTenThousandRows() {
        StringBuilder sb = new StringBuilder("<ul>");
        for (int i = 0; i < 10_000; i++) sb.append("<li>row</li>");
        HtmlNode root = HtmlParser.parse(sb.toString());
        assertEquals(10_000, count(root, "li"));
    }

    @Test
    void defaultDepthKeeps150Levels() {
        String html = "<div>".repeat(150) + "<span>leaf</span>" + "</div>".repeat(150);
        assertEquals(1, count(HtmlParser.parse(html), "span"));
    }

    @Test
    void lenientTruncates() {
        ParseLimits small = new ParseLimits(10, 256, false);
        HtmlNode root = HtmlParser.parse("<p>a</p>".repeat(100), small);
        assertTrue(count(root, "p") < 100);
    }

    @Test
    void strictTokenLimitThrows() {
        ParseLimits small = new ParseLimits(10, 256, true);
        assertThrows(ParseLimits.HtmlLimitExceededException.class,
                () -> HtmlParser.parse("<p>a</p>".repeat(100), small));
    }

    @Test
    void strictDepthLimitThrows() {
        ParseLimits shallow = new ParseLimits(1000, 5, true);
        assertThrows(ParseLimits.HtmlLimitExceededException.class,
                () -> HtmlParser.parse("<div>".repeat(20), shallow));
    }

    private static HtmlNode first(HtmlNode n, String tag) {
        if (tag.equals(n.tag)) return n;
        for (HtmlNode ch : n.children()) {
            HtmlNode f = first(ch, tag);
            if (f != null) return f;
        }
        return null;
    }

    /**
     * BX-351: 本文・属性・{@code <textarea>}・{@code <style>} の中身を長さで黙って切らない（以前は属性 4,096 字・文字の節 16,384 字・
     * 生の文字 1 MiB で切っていた。標準にも Chrome にも無い制限）。
     */
    @Test
    void longTextAndAttributesSurviveWhole() {
        String body = "x".repeat(50_003);
        String attr = "a".repeat(100 * 1024);
        String area = "t".repeat(50_000);
        String css = "/*" + "c".repeat(1 << 21) + "*/";
        HtmlNode doc = HtmlParser.parseDocument("<style>" + css + "</style><p data-x=\"" + attr + "\">" + body + "</p><textarea>" + area + "</textarea>");
        HtmlNode p = first(doc, "p");
        assertEquals(50_003, p.children().getFirst().text().length(), "50,000 字の本文がそのまま残る");
        assertEquals(attr.length(), p.getAttribute("data-x").length(), "100 KB の属性がそのまま残る");
        assertEquals(50_000, first(doc, "textarea").getAttribute("value").length(), "<textarea> の値を切らない");
        assertEquals(css.length(), first(doc, "style").children().getFirst().text().length(), "<style> の中身を切らない");
    }

    /** BX-351: 入力の長さの上限は {@code ParseLimits} の 1 か所で、超えたら途中で切らずに解析を断って知らせる（strict でなくても）。 */
    @Test
    void inputOverTheCharacterLimitIsRefusedNotCut() {
        ParseLimits tiny = new ParseLimits(1000, 256, false, 64);
        assertEquals(1, count(HtmlParser.parse("<p>" + "y".repeat(50) + "</p>", tiny), "p"), "上限の内なら読む");
        var e = assertThrows(ParseLimits.HtmlLimitExceededException.class,
                () -> HtmlParser.parseDocument("<p>" + "y".repeat(100) + "</p>", tiny));
        assertTrue(e.getMessage().contains("64"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new ParseLimits(10, 10, false, 0), "0 字の上限は作れない");
    }
}
