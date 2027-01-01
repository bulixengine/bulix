package io.github.bulixengine.core.l2_document.dom.html_parser;

import io.github.bulixengine.core.l2_document.dom.BoundValues;
import io.github.bulixengine.core.l2_document.dom.ReactiveDomBinder;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlDocumentFragment;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-024: {@code <template>} の中身を不活性な {@link HtmlDocumentFragment} に置く。
 * 期待値は Edge 156 の {@code template.content} / {@code innerHTML} / {@code outerHTML} / {@code cloneNode}。
 * （BX-365H で MOD テストから :core へ移設）
 */
public class TemplateElementTest {

    @Test
    public void parserPutsContentsInSeparateFragment() {
        HtmlNode root = HtmlParser.parseFragment(
                "<template id=t><div id=inside>hi</div><span>there</span></template>", "body");
        HtmlElement template = (HtmlElement) root.getElementById("t");

        assertNotNull(template);
        assertTrue(template.children().isEmpty(), "template 要素自身は子を持たない");
        HtmlDocumentFragment content = template.getContent();
        assertNotNull(content);
        assertNull(content.getParentNode(), "content は要素の子ではない");
        assertEquals(2, content.children().size());
        assertEquals("div", content.children().get(0).tag);
        assertEquals("inside", content.children().get(0).getId());
        assertEquals("hi", content.children().get(0).getTextContent());
        assertEquals("span", content.children().get(1).tag);
        assertEquals("", template.getTextContent(), "template.textContent は中身を返さない");
    }

    @Test
    public void nestedTemplateHasItsOwnFragment() {
        HtmlNode root = HtmlParser.parseFragment(
                "<template id=outer><template id=inner><b>x</b></template></template>", "body");
        HtmlElement outer = (HtmlElement) root.getElementById("outer");
        HtmlElement inner = (HtmlElement) outer.getContent().children().get(0);

        assertEquals(1, outer.getContent().children().size());
        assertTrue(inner.children().isEmpty());
        assertEquals(1, inner.getContent().children().size());
        assertEquals("b", inner.getContent().children().get(0).tag);
    }

    @Test
    public void parserClosesTemplateWithOpenDescendants() {
        HtmlNode root = HtmlParser.parseFragment(
                "<template id=t><div>a</template><p>after</p>", "body");
        HtmlElement template = (HtmlElement) root.getElementById("t");

        assertEquals(1, template.getContent().children().size());
        assertEquals("div", template.getContent().children().get(0).tag);
        assertEquals("p", root.children().get(1).tag, "</template> の後の要素は template の外");
    }

    @Test
    public void templateInnerHtmlAllowsTableParts() {
        HtmlElement template = HtmlElement.create("template");
        template.setInnerHTML("<tr><td>x</td></tr>");

        assertTrue(template.children().isEmpty());
        assertEquals(1, template.getContent().children().size());
        assertEquals("tr", template.getContent().children().get(0).tag);
    }

    @Test
    public void innerAndOuterHtmlSerializeContent() {
        HtmlElement template = HtmlElement.create("template");
        template.getContent().appendChild(HtmlElement.create("b"));

        assertEquals("<b></b>", template.getInnerHTML());
        assertEquals("<template><b></b></template>", template.getOuterHTML());

        template.setInnerHTML("<i>y</i>");
        assertTrue(template.children().isEmpty());
        assertEquals(1, template.getContent().children().size());
        assertEquals("i", template.getContent().children().get(0).tag);
        assertEquals("y", template.getContent().children().get(0).getTextContent());
    }

    @Test
    public void textContentReadsEmptyAndWritesContent() {
        HtmlElement template = HtmlElement.create("template");
        template.getContent().appendChild(HtmlElement.create("b"));
        assertEquals("", template.getTextContent());

        template.setTextContent("x");
        assertTrue(template.children().isEmpty(), "setTextContent は要素の子を作らない");
        assertEquals("x", template.getContent().getTextContent());
        assertEquals("", template.getTextContent());
    }

    @Test
    public void cloneNodeCopiesContentOnlyWhenDeep() {
        HtmlElement template = HtmlElement.create("template");
        HtmlElement item = HtmlElement.create("span");
        item.setTextContent("x");
        template.getContent().appendChild(item);

        HtmlElement shallow = (HtmlElement) template.cloneNode(false);
        assertTrue(shallow.children().isEmpty());
        assertTrue(shallow.getContent().children().isEmpty(), "浅い複製は中身を持たない");

        HtmlElement deep = (HtmlElement) template.cloneNode(true);
        assertTrue(deep.children().isEmpty());
        assertEquals(1, deep.getContent().children().size());
        assertNotSame(item, deep.getContent().children().get(0));
        assertEquals("span", deep.getContent().children().get(0).tag);
        assertEquals("x", deep.getContent().children().get(0).getTextContent());
    }

    @Test
    public void listRowsAreMadeFromTheTemplateContent() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id=list data-list=items><template><span>{{name}}</span></template></div>");
        ReactiveDomBinder.applyAll(doc, new BoundValues(new HashMap<>(), Map.of("items", List.of(Map.of("name", "A"), Map.of("name", "B")))));
        assertEquals("<template><span>{{name}}</span></template><span data-row-key=\"0_0\">A</span><span data-row-key=\"1_0\">B</span>",
                doc.getElementById("list").getInnerHTML());
    }

    @Test
    public void documentQueriesDoNotSeeTemplateContent() {
        HtmlNode documentRoot = HtmlParser.parseDocument("<template id=t><div id=inside>x</div></template>");
        assertNull(documentRoot.getElementById("inside"), "文書の id 索引に template の中身は入らない");
        HtmlElement template = (HtmlElement) documentRoot.querySelector("template");
        assertNotNull(template);
        assertEquals("inside", template.getContent().children().get(0).getId());
        assertInstanceOf(HtmlDocument.class, documentRoot);
    }
}
