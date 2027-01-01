package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.CSSRule;
import io.github.bulixengine.web.CSSStyleRule;
import io.github.bulixengine.web.CharacterData;
import io.github.bulixengine.web.ChildNode;
import io.github.bulixengine.web.Comment;
import io.github.bulixengine.web.CustomEvent;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventTarget;
import io.github.bulixengine.web.HTMLAudioElement;
import io.github.bulixengine.web.HTMLButtonElement;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLFieldSetElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLMediaElement;
import io.github.bulixengine.web.HTMLObjectElement;
import io.github.bulixengine.web.HTMLOutputElement;
import io.github.bulixengine.web.HTMLSelectElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import io.github.bulixengine.web.HTMLVideoElement;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NonDocumentTypeChildNode;
import io.github.bulixengine.web.NonElementParentNode;
import io.github.bulixengine.web.ParentNode;
import io.github.bulixengine.web.PointerEvent;
import io.github.bulixengine.web.Text;
import io.github.bulixengine.web.UIEvent;
import io.github.bulixengine.web.WheelEvent;
import io.github.bulixengine.web.Window;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Web IDL の型の階層（DOM §4・HTML §3.2.2）: 節の型は {@code EventTarget → Node → Element → HTMLElement → HTMLInputElement} と継ぎ、
 * mixin（{@code ParentNode}・{@code ChildNode}・{@code NonDocumentTypeChildNode}・{@code NonElementParentNode}）は Java の
 * インターフェースで表す。同じ種類の要素は、作り方（createElement・HTML の解析・複製・検索）に依らず同じ公開の型を実装する（BX-361A）。
 */
class WebTypeHierarchyTest {

    private static final String PAGE = """
            <html><body>
            <form id="f"><input id="i"><button id="b">go</button><select id="s"></select><textarea id="t"></textarea>
            <output id="o"></output><fieldset id="fs"></fieldset><object id="ob"></object></form>
            <video id="v"></video><audio id="a"></audio><div id="d">text</div>
            </body></html>""";

    /** タグ → その要素が実装する一番狭い公開の型。 */
    private static final Map<String, Class<? extends HTMLElement>> KINDS = Map.ofEntries(
            Map.entry("form", HTMLFormElement.class), Map.entry("input", HTMLInputElement.class), Map.entry("button", HTMLButtonElement.class),
            Map.entry("select", HTMLSelectElement.class), Map.entry("textarea", HTMLTextAreaElement.class),
            Map.entry("output", HTMLOutputElement.class), Map.entry("fieldset", HTMLFieldSetElement.class),
            Map.entry("object", HTMLObjectElement.class), Map.entry("video", HTMLVideoElement.class), Map.entry("audio", HTMLAudioElement.class),
            Map.entry("div", HTMLElement.class));

    @Test
    void interfacesFollowTheIdlInheritanceAndMixins() {
        assertTrue(EventTarget.class.isAssignableFrom(Node.class));
        assertTrue(EventTarget.class.isAssignableFrom(Window.class));
        assertTrue(EventTarget.class.isAssignableFrom(AbortSignal.class));
        assertTrue(Node.class.isAssignableFrom(Element.class));
        assertTrue(Element.class.isAssignableFrom(HTMLElement.class));
        assertTrue(HTMLElement.class.isAssignableFrom(HTMLInputElement.class));
        assertTrue(HTMLMediaElement.class.isAssignableFrom(HTMLVideoElement.class));
        assertTrue(HTMLMediaElement.class.isAssignableFrom(HTMLAudioElement.class));
        assertTrue(Node.class.isAssignableFrom(Document.class));
        assertTrue(Node.class.isAssignableFrom(DocumentFragment.class));
        assertTrue(Node.class.isAssignableFrom(CharacterData.class));
        assertTrue(CharacterData.class.isAssignableFrom(Text.class));
        assertTrue(CharacterData.class.isAssignableFrom(Comment.class));
        for (Class<?> c : List.of(Document.class, DocumentFragment.class, Element.class)) {
            assertTrue(ParentNode.class.isAssignableFrom(c), c + " includes ParentNode");
        }
        for (Class<?> c : List.of(Element.class, CharacterData.class)) {
            assertTrue(ChildNode.class.isAssignableFrom(c), c + " includes ChildNode");
            assertTrue(NonDocumentTypeChildNode.class.isAssignableFrom(c), c + " includes NonDocumentTypeChildNode");
        }
        assertTrue(NonElementParentNode.class.isAssignableFrom(Document.class));
        assertTrue(NonElementParentNode.class.isAssignableFrom(DocumentFragment.class));
        assertFalse(HTMLMediaElement.class.isAssignableFrom(HTMLInputElement.class));
        assertTrue(UIEvent.class.isAssignableFrom(MouseEvent.class));
        assertTrue(MouseEvent.class.isAssignableFrom(PointerEvent.class));
        assertTrue(MouseEvent.class.isAssignableFrom(WheelEvent.class));
        assertTrue(Event.class.isAssignableFrom(CustomEvent.class));
        assertTrue(CSSRule.class.isAssignableFrom(CSSStyleRule.class));
    }

    @Test
    void theSameKindOfElementHasTheSameTypeHoweverItIsObtained() {
        try (View s = BulixEngine.html(PAGE).size(200, 200).build()) {
            Document doc = s.window().getDocument();
            for (var e : KINDS.entrySet()) {
                String tag = e.getKey();
                Class<? extends HTMLElement> kind = e.getValue();
                Element made = doc.createElement(tag);
                assertInstanceOf(kind, made, "createElement(" + tag + ")");
                Element parsed = doc.querySelector(tag);
                assertInstanceOf(kind, parsed, "解析した " + tag);
                assertInstanceOf(kind, parsed.cloneNode(true), "複製した " + tag);
                Element viaInner = doc.createElement("div");
                viaInner.setInnerHTML("<" + tag + "></" + tag + ">");
                assertInstanceOf(kind, viaInner.getFirstElementChild(), "innerHTML の " + tag);
                assertEquals(tag.toUpperCase(), made.getTagName(), "tagName は大文字");
                assertEquals(tag, made.getLocalName());
                if (kind == HTMLElement.class) {
                    assertFalse(made instanceof HTMLMediaElement || made instanceof HTMLFormElement || made instanceof HTMLInputElement,
                            tag + " は部品の型を持たない");
                }
            }
            assertInstanceOf(HTMLElement.class, doc.createElement("x-custom"), "知らないタグも HTMLElement");
        }
    }

    @Test
    void mixinMembersWorkThroughTheirInterfaces() {
        try (View s = BulixEngine.html(PAGE).size(200, 200).build()) {
            Document doc = s.window().getDocument();
            NonElementParentNode byId = doc;
            Element div = byId.getElementById("d");
            ParentNode parent = div;
            assertEquals(0, parent.getChildElementCount());
            Text text = assertInstanceOf(Text.class, div.getFirstChild());
            Comment comment = doc.createComment("c");
            div.appendChild(comment);
            assertInstanceOf(Comment.class, text.getNextSibling());
            assertEquals("c", comment.getData());
            NonDocumentTypeChildNode sibling = text;
            assertNull(sibling.getNextElementSibling(), "後ろに要素は無い");
            ChildNode child = comment;
            child.remove();
            assertNull(text.getNextSibling(), "ChildNode#remove");
            ChildNode moved = div;
            moved.before(doc.createTextNode("x"));
            assertEquals("x", div.getPreviousSibling().getTextContent(), "before は自分の前に入れる");
            assertSame(doc.getElementById("a"), div.getPreviousElementSibling(), "Text を挟んでも前の要素");
            DocumentFragment frag = doc.createDocumentFragment();
            ParentNode fragParent = frag;
            fragParent.append(doc.createElement("p"), doc.createElement("p"));
            assertEquals(2, fragParent.getChildElementCount());
            parent.replaceChildren(frag);
            assertEquals(2, div.getChildElementCount());
            assertEquals(0, frag.getChildElementCount(), "断片の子は移る");
            Element clone = (Element) div.cloneNode(true);
            assertNotSame(div, clone);
            assertEquals(2, clone.getChildElementCount());
        }
    }

    @Test
    void characterDataEditsTheDataInPlace() {
        try (View s = BulixEngine.html(PAGE).size(200, 200).build()) {
            Document doc = s.window().getDocument();
            Text t = doc.createTextNode("hello");
            CharacterData data = t;
            data.appendData(" world");
            assertEquals("hello world", data.getData());
            data.insertData(5, ",");
            assertEquals("hello, world", data.getData());
            data.deleteData(5, 1);
            data.replaceData(0, 5, "HELLO");
            assertEquals("HELLO world", data.getData());
            assertEquals("world", data.substringData(6, 100), "長すぎる count は末尾まで");
            assertEquals(11, data.getLength());
            assertEquals("IndexSizeError", org.junit.jupiter.api.Assertions.assertThrows(DOMException.class, () -> data.substringData(12, 1)).getName());
            Element p = doc.createElement("p");
            p.appendChild(t);
            Text second = t.splitText(5);
            assertEquals("HELLO", t.getData());
            assertEquals(" world", second.getData());
            assertEquals("HELLO world", second.getWholeText(), "隣り合う Text をつないだ文字");
        }
    }
}
