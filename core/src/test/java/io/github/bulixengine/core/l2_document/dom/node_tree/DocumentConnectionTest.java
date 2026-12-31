package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 木の根の探索は {@link TreeOps#root} の 1 か所、文書につながっているかは {@link DocumentLink#connected} だけで判定する（BX-357 A4。以前は
 * Top Layer・フォーム・既定の動作・範囲・選択・フォーカスがそれぞれ同じ親の辿りを持っていた）。切り離した部分木の節も
 * {@code createElement} の持ち主（所有文書）を持つので、所有文書では接続を判定しない。
 */
class DocumentConnectionTest {

    /** 文書と、文書につないだ body。 */
    private static HtmlDocument document() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement html = create(doc, "html");
        doc.appendChild(html);
        html.appendChild(create(doc, "body"));
        return doc;
    }

    private static HtmlElement body(HtmlDocument doc) {
        return (HtmlElement) doc.getBody();
    }

    private static HtmlElement connected(HtmlDocument doc, String tag, String id) {
        HtmlElement e = create(doc, tag);
        e.setAttribute("id", id);
        body(doc).appendChild(e);
        return e;
    }

    private static HtmlElement create(HtmlDocument doc, String tag) {
        return (HtmlElement) doc.createElement(tag);
    }

    @Test
    void detachedSubtreeHasItsOwnRootButKeepsItsOwnerDocument() {
        HtmlDocument doc = document();
        HtmlElement a = connected(doc, "div", "a");
        HtmlElement holder = create(doc, "div");
        HtmlElement child = create(doc, "span");
        holder.appendChild(child);
        assertSame(holder, TreeOps.root(child), "切り離した部分木の根はその頂点");
        assertSame(holder, child.getRootNode());
        assertNull(DocumentLink.connected(child), "所有文書があっても文書にはつながっていない");
        assertSame(doc, DocumentLink.find(child), "所有文書は引ける");
        a.appendChild(holder);
        assertSame(doc, TreeOps.root(child));
        assertSame(doc, DocumentLink.connected(child));
    }

    @Test
    void showModalInADetachedSubtreeDoesNotJoinTheDocumentsTopLayer() {
        HtmlDocument doc = document();
        HtmlElement holder = create(doc, "div");
        HtmlElement dialog = create(doc, "dialog");
        holder.appendChild(dialog);
        dialog.showModal();
        assertTrue(dialog.hasAttribute("open"));
        assertFalse(doc.interactionState().isModal(dialog), "つながっていない dialog は文書のモーダルにならない");
        dialog.close();
        body(doc).appendChild(holder);
        dialog.showModal();
        assertTrue(doc.interactionState().isModal(dialog), "つないだ後はモーダル");
    }

    @Test
    void radioGroupsAreScopedToTheTreeRoot() {
        HtmlDocument doc = document();
        HtmlElement in = connected(doc, "input", "in");
        in.setAttribute("type", "radio");
        in.setAttribute("name", "r");
        in.setAttribute("checked", "");
        assertEquals(List.of(in), FormRules.radioGroup(in));
        HtmlElement holder = create(doc, "form");
        HtmlElement r1 = create(doc, "input");
        r1.setAttribute("type", "radio");
        r1.setAttribute("name", "r");
        holder.appendChild(r1);
        assertEquals(List.of(r1), FormRules.radioGroup(r1), "切り離した木のラジオは文書の同名の組に入らない");
        HtmlElement r2 = create(doc, "input");
        r2.setAttribute("type", "radio");
        r2.setAttribute("name", "r");
        r2.setAttribute("checked", "");
        holder.appendChild(r2);
        assertEquals(List.of(r1, r2), FormRules.radioGroup(r1), "同じ根の中の組は数える");
    }

    @Test
    void focusAndBlurReachTheConnectedDocument() {
        HtmlDocument doc = document();
        HtmlElement b = connected(doc, "button", "b");
        b.focus();
        assertSame(b, doc.getActiveElement());
        b.blur();
        assertFalse(doc.getActiveElement() == b);
    }
}
