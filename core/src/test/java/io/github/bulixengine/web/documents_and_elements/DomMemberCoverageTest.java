package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CustomEvent;
import io.github.bulixengine.web.CustomEventInit;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DOMTokenList;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.EventInit;
import io.github.bulixengine.web.FormData;
import io.github.bulixengine.web.HTMLCollection;
import io.github.bulixengine.web.Range;
import io.github.bulixengine.web.Selection;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 他の試験が触れない Web IDL のメンバーの期待値（DOM §4.9 の属性の操作・§4.2.10 の HTMLCollection・§7.1 の DOMTokenList・§5 の Range、
 * Selection API §3、HTML §3.1.3 の document.title・head、§4.10.21.6 の FormData の項目、DOM §2.2 の EventInit・CustomEventInit）。
 * {@code web-idl-mapping.txt} の行がこの試験を指す（BX-361A）。
 */
class DomMemberCoverageTest {

    private static final String PAGE = "<html><head><title> Hello   World </title></head><body>"
            + "<div id='d' class='a b' title='t'><p id='p1'>one</p><p id='p2' name='second'>two</p></div></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(100, 100).build();
    }

    @Test
    void documentTitleAndHead() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            assertEquals("head", doc.getHead().getLocalName());
            assertEquals("Hello World", doc.getTitle(), "前後の空白を除き、続く空白を 1 つにまとめる");
            doc.setTitle("New");
            assertEquals("New", doc.getTitle());
            assertEquals("New", doc.querySelector("title").getTextContent());
        }
    }

    @Test
    void elementAttributeOperations() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            Element d = doc.getElementById("d");
            assertEquals(List.of("id", "class", "title"), d.getAttributeNames(), "属性の順");
            assertTrue(d.hasAttributes());
            assertFalse(doc.createElement("i").hasAttributes());
            assertTrue(d.toggleAttribute("hidden"), "無い属性を足すと true");
            assertEquals("", d.getAttribute("hidden"));
            assertFalse(d.toggleAttribute("hidden"), "ある属性を外すと false");
            assertTrue(d.toggleAttribute("title", true), "force=true はあれば残す");
            assertEquals("t", d.getAttribute("title"));
            assertFalse(d.toggleAttribute("title", false));
            assertFalse(d.hasAttribute("title"));
            d.setClassName("x  y");
            assertEquals("x  y", d.getAttribute("class"));
            d.setId("renamed");
            assertEquals("renamed", d.getId());
            assertEquals("renamed", d.getAttribute("id"));
            assertEquals(2, d.getClassList().getLength());

            Element p2 = doc.getElementById("p2");
            p2.setOuterHTML("<span id='s'>S</span><b>B</b>");
            assertNull(doc.getElementById("p2"));
            assertEquals("span", d.getChildren().item(1).getLocalName());
            assertEquals("b", d.getChildren().item(2).getLocalName());
            DOMException noParent = assertThrows(DOMException.class, () -> doc.getDocumentElement().setOuterHTML("<x></x>"));
            assertEquals("NoModificationAllowedError", noParent.getName(), "親が文書なら置き換えられない");
            Element loose = doc.createElement("i");
            loose.setOuterHTML("<b></b>");
            assertEquals("i", loose.getLocalName(), "親の無い要素では何もしない");
        }
    }

    @Test
    void collectionsAndTokenLists() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            Element d = doc.getElementById("d");
            HTMLCollection kids = d.getChildren();
            assertSame(doc.getElementById("p1"), kids.namedItem("p1"), "id で引く");
            assertSame(doc.getElementById("p2"), kids.namedItem("second"), "name で引く");
            assertNull(kids.namedItem("none"));
            DOMTokenList list = d.getClassList();
            assertEquals("a b", list.getValue());
            assertEquals("b", list.item(1));
            assertNull(list.item(5));
            list.setValue("c");
            assertEquals("c", d.getAttribute("class"));
            assertEquals(1, list.getLength());
        }
    }

    @Test
    void rangeBoundaryHelpersAndSelection() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            Element d = doc.getElementById("d");
            Element p1 = doc.getElementById("p1");
            Element p2 = doc.getElementById("p2");
            Range r = doc.createRange();
            r.setStartBefore(p1);
            r.setEndAfter(p2);
            assertSame(d, r.getStartContainer());
            assertEquals(0, r.getStartOffset());
            assertEquals(2, r.getEndOffset());
            assertEquals("onetwo", r.toString());
            r.setStartAfter(p1);
            r.setEndBefore(p2);
            assertTrue(r.isCollapsed(), "p1 の後ろと p2 の前は同じ点");
            r.detach();
            assertEquals(1, r.getStartOffset(), "detach は何もしない（DOM §5.5）");

            Selection sel = doc.getSelection();
            sel.setPosition(p1.getFirstChild(), 1);
            assertEquals("Caret", sel.getType());
            assertEquals(1, sel.getAnchorOffset());
            Range current = sel.getRangeAt(0);
            sel.removeRange(current);
            assertEquals(0, sel.getRangeCount());
            sel.setPosition(p1, 0);
            sel.empty();
            assertEquals("None", sel.getType(), "empty は removeAllRanges と同じ");
            assertThrows(DOMException.class, () -> sel.removeRange(doc.createRange()), "選択に無い範囲は NotFoundError");
        }
    }

    @Test
    void eventInitDictionaries() {
        EventInit init = new EventInit();
        assertFalse(init.isBubbles() || init.isCancelable() || init.isComposed(), "既定は全て false");
        init.setComposed(true);
        assertTrue(init.isComposed());
        CustomEventInit custom = new CustomEventInit().setDetail(42).setCancelable(true).setComposed(true);
        assertEquals(42, custom.getDetail());
        assertTrue(custom.isCancelable());
        try (View s = view()) {
            Window w = s.window();
            CustomEvent ev = w.newCustomEvent("x", custom);
            assertTrue(ev.isComposed());
            assertTrue(ev.isCancelable());
            assertEquals(42, ev.getDetail());
            assertFalse(w.newEvent("y").isComposed());
            List<String> paths = new ArrayList<>();
            w.getDocument().getElementById("d").addEventListener("x", e -> paths.add(String.valueOf(e.isComposed())));
            w.getDocument().getElementById("d").dispatchEvent(ev);
            assertEquals(List.of("true"), paths);
        }
    }

    @Test
    void formDataEntries() {
        FormData.Entry plain = new FormData.Entry("n", "v");
        assertEquals("", plain.filename(), "ファイルでない項目の名前は空");
        FormData.Entry file = new FormData.Entry("f", "data", "a.txt");
        assertEquals("a.txt", file.filename());
        assertEquals(plain, new FormData.Entry("n", "v", ""));
        FormData fd = new FormData(List.of(plain, file));
        assertEquals("v", fd.get("n"));
        assertEquals(2, fd.getAll("n").size() + fd.getAll("f").size());
    }
}
