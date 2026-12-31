package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.node_tree.*;
import io.github.bulixengine.core.l2_document.dom.html_parser.*;

import io.github.bulixengine.core.GoldenFiles;
import io.github.bulixengine.core.l2_document.dom.html_parser.MarkdownParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

public class MarkdownParserGoldenTest {

    @Test
    public void testGuidebookGolden() {
        // 実際に同梱している guidebook.md の変換結果をまるごと固定する
        String html = MarkdownParser.toHtml(GoldenFiles.readFixture("guidebook.md"));
        GoldenFiles.assertMatches("guidebook.html", html);
    }

    /** toHtml は末尾に改行を含むため、比較の前に整える */
    private static String md(String markdown) {
        return MarkdownParser.toHtml(markdown).strip();
    }

    @Test
    public void testHeadings() {
        // 見出しにはアンカー用の id が自動付与される
        assertEquals("<h1 id=\"title\">Title</h1>", md("# Title"));
        assertEquals("<h3 id=\"sub\">Sub</h3>", md("### Sub"));
    }

    @Test
    public void testInlineEmphasis() {
        assertEquals("<p><strong>a</strong></p>", md("**a**"));
        assertEquals("<p><em>a</em></p>", md("*a*"));
        assertEquals("<p><del>a</del></p>", md("~~a~~"));
        assertEquals("<p><code>a</code></p>", md("`a`"));
    }

    @Test
    public void testLinkAndImage() {
        assertTrue(md("[x](https://example.com)").contains("<a href=\"https://example.com\""));
        assertTrue(md("![alt](item:minecraft:diamond)").contains("src=\"item:minecraft:diamond\""));
    }

    @Test
    public void testLists() {
        assertEquals("<ul>\n<li>a</li>\n<li>b</li>\n</ul>", md("- a\n- b"));
        assertEquals("<ol>\n<li>a</li>\n<li>b</li>\n</ol>", md("1. a\n2. b"));
    }

    @Test
    public void testFencedCodeBlockIsNotInterpreted() {
        String html = md("```java\nint a = **1**;\n```");
        assertTrue(html.startsWith("<pre"), html);
        assertTrue(html.contains("class=\"language-java\""), html);
        assertTrue(html.contains("**1**"), "コードブロック内の強調は展開されない: " + html);
    }

    @Test
    public void testHorizontalRule() {
        assertEquals("<hr />", md("---"));
    }

    @Test
    public void testEmptyInput() {
        assertEquals("", MarkdownParser.toHtml(""));
        assertEquals("", MarkdownParser.toHtml(null));
    }
}