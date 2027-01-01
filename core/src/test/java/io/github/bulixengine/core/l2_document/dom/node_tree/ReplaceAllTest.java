package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.Range;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 子の全ての入れ替え（DOM §4.2.3 replace all。BX-370）: 記録は 1 つで、費用は子の数に比例する。 */
class ReplaceAllTest {
    private final HtmlDocument doc = new HtmlDocument();
    private final HtmlElement root = add(doc, "div"), box = add(root, "div");

    private HtmlElement add(HtmlNode parent, String tag) {
        HtmlElement e = (HtmlElement) doc.createElement(tag);
        parent.appendChild(e);
        return e;
    }

    private List<MutationRecord> records(Runnable change) {
        MutationObserver o = doc.getDefaultView().newMutationObserver((r, x) -> { });
        o.observe(root, MutationObserverInit.builder().childList(true).subtree(true).build());
        change.run();
        List<MutationRecord> out = o.takeRecords();
        o.disconnect();
        return out;
    }

    private static List<Node> nodes(io.github.bulixengine.web.NodeList list) {
        return java.util.stream.IntStream.range(0, list.getLength()).mapToObj(list::item).toList();
    }

    @Test
    void everySetterQueuesOneRecordForTheParent() {
        List<Consumer<HtmlElement>> setters = List.of(e -> e.setInnerHTML("<i>1</i><u>2</u>"), e -> e.setTextContent("x"), e -> e.setInnerText("a\nb"),
                e -> e.replaceChildren(doc.createElement("i"), doc.createElement("u")));
        int[] added = {2, 1, 3, 2};
        for (int k = 0; k < setters.size(); k++) {
            HtmlElement e = add(root, "div");
            List<Node> old = List.of(add(e, "p"), add(e, "p"), add(e, "p"));
            Consumer<HtmlElement> setter = setters.get(k);
            List<MutationRecord> got = records(() -> setter.accept(e));
            assertEquals(1, got.size(), "書き方 " + k);
            MutationRecord m = got.getFirst();
            assertSame(e, m.getTarget());
            assertEquals(old, nodes(m.getRemovedNodes()));
            assertEquals(added[k], m.getAddedNodes().getLength());
            assertEquals(nodes(e.getChildNodes()), nodes(m.getAddedNodes()));
            assertNull(m.getPreviousSibling());
            assertNull(m.getNextSibling());
            for (Node o : old) assertNull(o.getParentNode());
            List<MutationRecord> emptied = records(() -> e.setInnerHTML(""));
            assertEquals(1, emptied.size());
            assertEquals(0, emptied.getFirst().getAddedNodes().getLength());
            assertTrue(records(() -> e.setInnerHTML("")).isEmpty(), "空を空にしても記録しない");
            assertTrue(records(() -> e.setTextContent("")).isEmpty());
        }
    }

    /** 今の子・ほかの所の子・断片を渡した replaceChildren。 */
    @Test
    void replaceChildrenTakesNodesFromWhereTheyAre() {
        HtmlElement a = add(box, "a"), b = add(box, "b"), other = add(root, "p"), c = add(other, "i");
        List<MutationRecord> one = records(() -> box.replaceChildren(b));
        assertEquals(1, one.size(), "今の子 1 つだけなら、外した子にも加えた子にも載る");
        assertEquals(List.of(a, b), nodes(one.getFirst().getRemovedNodes()));
        assertEquals(List.of(b), nodes(one.getFirst().getAddedNodes()));
        box.replaceChildren(a, b);
        List<MutationRecord> many = records(() -> box.replaceChildren(b, c, a, b));
        assertEquals(List.of(c, a, b), nodes(box.getChildNodes()), "同じ節は後の方");
        assertEquals(List.of(c, a, b), nodes(many.getLast().getAddedNodes()));
        assertEquals(0, other.getChildNodes().getLength());
        Node fragment = doc.createDocumentFragment();
        fragment.appendChild(a);
        fragment.appendChild(doc.createTextNode("t"));
        box.replaceChildren(fragment, c);
        assertEquals(3, box.getChildNodes().getLength());
        assertSame(a, box.getFirstChild());
        assertSame(c, box.getLastChild());
        assertEquals(0, fragment.getChildNodes().getLength());
        for (int i = 0; i < 3; i++) assertEquals(i, box.children().get(i).indexInParent());
    }

    @Test
    void rangesInsideTheRemovedChildrenMoveToTheStart() {
        add(box, "p");
        HtmlElement in = add(add(box, "p"), "b");
        add(box, "p");
        Range inside = doc.createRange(), across = doc.createRange();
        inside.setStart(in, 0);
        inside.setEnd(box, 2);
        across.setStart(root, 0);
        across.setEnd(box, 3);
        box.setInnerHTML("<i></i><i></i>");
        assertEquals(List.of(box, 0, box, 0), List.of(inside.getStartContainer(), inside.getStartOffset(), inside.getEndContainer(), inside.getEndOffset()));
        assertEquals(List.of(root, 0, box, 0), List.of(across.getStartContainer(), across.getStartOffset(), across.getEndContainer(), across.getEndOffset()));
    }

    /** 件数の番人: 以前は 64,000 個の子の {@code innerHTML = ""} が 6.5 秒（子の数の二乗）。 */
    @Test
    @Tag("timing")
    void clearingManyChildrenIsLinear() {
        Node fragment = doc.createDocumentFragment();
        for (int i = 0; i < 64_000; i++) fragment.appendChild(doc.createElement("p"));
        box.appendChild(fragment);
        long t = System.nanoTime();
        box.setInnerHTML("");
        long ms = (System.nanoTime() - t) / 1_000_000;
        assertTrue(ms < 1_000, ms + " ms");
    }
}
