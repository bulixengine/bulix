package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.DocumentFragment;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DOM Standard §5 の Range と Selection API。
 *
 * 文書:  body > p#a ["Hello ", b["big"], " world"]  + p#b ["Second"]
 */
public class RangeSelectionTest {

    private HtmlDocument doc;
    private HtmlElement body, a, b, bold;
    private Text hello, big, world, second;

    @BeforeEach
    void build() {
        doc = new HtmlDocument();
        body = (HtmlElement) doc.createElement("body");
        a = (HtmlElement) doc.createElement("p");
        a.setId("a");
        b = (HtmlElement) doc.createElement("p");
        b.setId("b");
        bold = (HtmlElement) doc.createElement("b");
        hello = doc.createTextNode("Hello ");
        big = doc.createTextNode("big");
        world = doc.createTextNode(" world");
        second = doc.createTextNode("Second");
        doc.appendChild(body);
        body.appendChild(a);
        body.appendChild(b);
        a.appendChild(hello);
        a.appendChild(bold);
        bold.appendChild(big);
        a.appendChild(world);
        b.appendChild(second);
    }

    // ---- 境界点

    @Test
    void newRangeIsCollapsedAtTheDocumentStart() {
        Range r = doc.createRange();
        assertSame(doc, r.getStartContainer());
        assertEquals(0, r.getStartOffset());
        assertTrue(r.isCollapsed());
        assertSame(doc, r.getCommonAncestorContainer());
    }

    @Test
    void settersKeepStartBeforeEnd() {
        Range r = doc.createRange();
        r.setStart(hello, 2);
        r.setEnd(world, 3);
        assertEquals(a, r.getCommonAncestorContainer());
        assertFalse(r.isCollapsed());

        // 終点より後ろに始点を置くと、終点も同じ位置へ動く
        r.setStart(second, 1);
        assertSame(second, r.getEndContainer());
        assertEquals(1, r.getEndOffset());
        assertTrue(r.isCollapsed());

        // 始点より前に終点を置くと、始点が動く
        r.setEnd(hello, 1);
        assertSame(hello, r.getStartContainer());
        assertEquals(1, r.getStartOffset());
    }

    @Test
    void offsetsAreValidated() {
        Range r = doc.createRange();
        assertThrows(DOMException.class, () -> r.setStart(hello, 7));
        assertThrows(DOMException.class, () -> r.setEnd(a, 4));
        assertThrows(DOMException.class, () -> r.setStart(hello, -1));
        r.setStart(a, 3); // 子は 3 つ
        assertEquals(3, r.getStartOffset());
    }

    @Test
    void selectNodeAndSelectNodeContents() {
        Range r = doc.createRange();
        r.selectNode(bold);
        assertSame(a, r.getStartContainer());
        assertEquals(1, r.getStartOffset());
        assertEquals(2, r.getEndOffset());
        assertEquals("big", r.toString());

        r.selectNodeContents(a);
        assertEquals(0, r.getStartOffset());
        assertEquals(3, r.getEndOffset());
        assertEquals("Hello big world", r.toString());

        assertThrows(DOMException.class, () -> doc.createRange().selectNode(doc));
    }

    @Test
    void collapseGoesToEitherEnd() {
        Range r = doc.createRange();
        r.setStart(hello, 1);
        r.setEnd(world, 2);
        r.collapse(true);
        assertSame(hello, r.getEndContainer());
        assertEquals(1, r.getEndOffset());
        r.setEnd(world, 2);
        r.collapse(false);
        assertSame(world, r.getStartContainer());
        assertEquals(2, r.getStartOffset());
    }

    @Test
    void compareBoundaryPointsAndPoints() {
        Range r1 = doc.createRange();
        r1.setStart(hello, 1);
        r1.setEnd(world, 3);
        Range r2 = doc.createRange();
        r2.setStart(big, 0);
        r2.setEnd(second, 2);

        assertEquals(-1, r1.compareBoundaryPoints(Range.START_TO_START, r2));
        assertEquals(-1, r1.compareBoundaryPoints(Range.END_TO_END, r2));
        assertEquals(1, r1.compareBoundaryPoints(Range.START_TO_END, r2));
        // END_TO_START: この範囲の始点 (big,0) を相手の終点 (world,3) と比べる
        assertEquals(-1, r2.compareBoundaryPoints(Range.END_TO_START, r1));

        assertEquals(0, r1.comparePoint(big, 1));
        assertEquals(-1, r1.comparePoint(hello, 0));
        assertEquals(1, r1.comparePoint(second, 0));
        assertTrue(r1.isPointInRange(bold, 1));
        assertFalse(r1.isPointInRange(second, 0));
        assertTrue(r1.intersectsNode(bold));
        assertFalse(r1.intersectsNode(b));
    }

    // ---- 内容

    @Test
    void toStringAcrossNodes() {
        Range r = doc.createRange();
        r.setStart(hello, 3);
        r.setEnd(second, 3);
        assertEquals("lo big worldSec", r.toString());

        Range same = doc.createRange();
        same.setStart(hello, 1);
        same.setEnd(hello, 4);
        assertEquals("ell", same.toString());
    }

    @Test
    void cloneContentsLeavesTheDocumentAlone() {
        Range r = doc.createRange();
        r.setStart(hello, 3);
        r.setEnd(world, 3);
        DocumentFragment f = r.cloneContents();
        assertEquals("lo big wo", f.getTextContent());
        assertEquals(3, f.getChildNodes().getLength());
        assertEquals("b", f.getChildNodes().item(1).getNodeName().toLowerCase());
        assertEquals("Hello big world", a.getTextContent(), "複製なので元は変わらない");
    }

    @Test
    void extractContentsMovesNodesAndCollapsesTheRange() {
        Range r = doc.createRange();
        r.setStart(hello, 3);
        r.setEnd(world, 3);
        DocumentFragment f = r.extractContents();
        assertEquals("lo big wo", f.getTextContent());
        assertEquals("Helrld", a.getTextContent());
        assertTrue(r.isCollapsed());
        assertEquals("Hel", hello.getData());
        assertEquals("rld", world.getData());
    }

    @Test
    void deleteContentsWithinOneTextNode() {
        Range r = doc.createRange();
        r.setStart(hello, 1);
        r.setEnd(hello, 5);
        r.deleteContents();
        assertEquals("H ", hello.getData());
        assertTrue(r.isCollapsed());
        assertEquals(1, r.getStartOffset());
    }

    @Test
    void deleteContentsAcrossElements() {
        Range r = doc.createRange();
        r.setStart(big, 1);
        r.setEnd(second, 3);
        r.deleteContents();
        assertEquals("b", big.getData());
        assertEquals("ond", second.getData());
        assertEquals("Hello b", a.getTextContent());
    }

    @Test
    void insertNodeSplitsATextNode() {
        Range r = doc.createRange();
        r.setStart(hello, 3);
        r.setEnd(hello, 3);
        HtmlElement i = (HtmlElement) doc.createElement("i");
        r.insertNode(i);
        assertEquals("Hel", hello.getData());
        assertEquals("i", a.getChildNodes().item(1).getNodeName().toLowerCase());
        assertEquals("lo ", ((Text) a.getChildNodes().item(2)).getData());
        // 折りたたまれた範囲は挿入した節を含むように広がる
        assertSame(i, a.getChildNodes().item(1));
        assertFalse(r.isCollapsed());
    }

    @Test
    void surroundContentsWrapsTheRange() {
        Range r = doc.createRange();
        r.setStart(hello, 0);
        r.setEnd(hello, 5);
        HtmlElement em = (HtmlElement) doc.createElement("em");
        r.surroundContents(em);
        assertSame(a, em.getParentNode());
        assertEquals("Hello", em.getTextContent());
        assertEquals("Hello big world", a.getTextContent());
        assertSame(a, r.getStartContainer());
    }

    @Test
    void cloneRangeIsIndependent() {
        Range r = doc.createRange();
        r.setStart(hello, 1);
        r.setEnd(world, 2);
        Range c = r.cloneRange();
        r.collapse(true);
        assertFalse(c.isCollapsed());
        assertEquals(2, c.getEndOffset());
    }

    // ---- 生きた範囲

    @Test
    void rangeFollowsTextEdits() {
        Range r = doc.createRange();
        r.setStart(hello, 2);
        r.setEnd(hello, 5);
        hello.setData("Hi");
        // 置き換えた文字より後ろの境界は、置き換えの先頭に寄る
        assertEquals(0, r.getStartOffset());
        assertEquals(0, r.getEndOffset());
    }

    @Test
    void rangeFollowsSplitText() {
        Range r = doc.createRange();
        r.setStart(hello, 1);
        r.setEnd(hello, 5);
        Text tail = hello.splitText(3);
        assertSame(hello, r.getStartContainer());
        assertEquals(1, r.getStartOffset());
        assertSame(tail, r.getEndContainer());
        assertEquals(2, r.getEndOffset());
    }

    /** 分けた節の後ろの分は、すぐ後ろにあった境界点の前に入る（DOM Standard §4.10 split の 7）。 */
    @Test
    void aBoundaryAfterASplitTextStaysAfterBothHalves() {
        Range r = doc.createRange();
        r.setStart(a, 1);
        r.setEnd(a, 2);
        Text rest = hello.splitText(2);
        assertEquals("He|llo ", hello.getData() + "|" + rest.getData());
        assertEquals("2-3", r.getStartOffset() + "-" + r.getEndOffset());
        assertSame(bold, a.children().get(r.getStartOffset()));
    }

    /** 範囲と選択は、解析・{@code innerHTML}・複製のどれで作った節の変更にも付いて動く。 */
    @Test
    void rangesFollowNodesHoweverTheyWereMade() {
        HtmlDocument parsed = (HtmlDocument) HtmlParser.parseDocument("<body><p id=p>abcdef<b>gh</b></p><div id=d></div><template id=t><i>one</i></template></body>");
        HtmlNode p = parsed.getNodeById("p"), d = parsed.getNodeById("d");
        ((HtmlElement) d).setInnerHTML("<i>one</i>two");
        HtmlNode copy = (HtmlNode) p.cloneNode(true);
        d.appendChild(copy);
        for (Text t : List.of((Text) p.getFirstChild(), (Text) d.children().get(1), (Text) copy.getFirstChild())) {
            Range r = parsed.createRange();
            r.setStart(t, 1);
            r.setEnd(t, 3);
            t.insertData(0, "__");
            assertEquals("3-5", r.getStartOffset() + "-" + r.getEndOffset(), t.getData());
            HtmlNode parent = (HtmlNode) t.getParentNode();
            int index = parent.children().indexOf((HtmlNode) t);
            parent.removeChild(t);
            assertSame(parent, r.getStartContainer(), "外した節の境界点は親へ移る");
            assertEquals(index, r.getStartOffset());
            assertSame(parsed, t.getOwnerDocument(), "外した節も、自分の文書を覚えている");
        }
        HtmlNode inTemplate = ((HtmlElement) parsed.getNodeById("t")).getContent().children().getFirst();
        assertSame(parsed, inTemplate.getOwnerDocument());
        Selection s = parsed.getSelection();
        Text gh = (Text) p.children().getFirst().getFirstChild();
        s.setBaseAndExtent(gh, 0, gh, 2);
        gh.setTextContent("replaced");
        assertEquals("0-0", s.getAnchorOffset() + "-" + s.getFocusOffset(), "文字を全部替えると、選択は始めに畳む");
        p.remove();
        assertSame(parsed.getBody(), s.getAnchorNode());
    }

    @Test
    void rangeFollowsInsertAndRemoveOfSiblings() {
        Range r = doc.createRange();
        r.setStart(a, 1);
        r.setEnd(a, 3);
        a.insertBefore(doc.createTextNode(">> "), hello);
        assertEquals(2, r.getStartOffset());
        assertEquals(4, r.getEndOffset());

        a.removeChild(hello);
        assertEquals(1, r.getStartOffset());
        assertEquals(3, r.getEndOffset());
    }

    @Test
    void removingTheNodeThatHoldsABoundaryMovesItToTheParent() {
        Range r = doc.createRange();
        r.setStart(big, 1);
        r.setEnd(big, 2);
        int index = 1;
        a.removeChild(bold);
        assertSame(a, r.getStartContainer());
        assertEquals(index, r.getStartOffset());
        assertSame(a, r.getEndContainer());
        assertEquals(index, r.getEndOffset());
    }

    // ---- Selection

    @Test
    void selectionStartsEmpty() {
        Selection s = doc.getSelection();
        assertSame(s, doc.getSelection(), "文書ごとに 1 つ");
        assertEquals(0, s.getRangeCount());
        assertEquals("None", s.getType());
        assertNull(s.getAnchorNode());
        assertTrue(s.isCollapsed());
        assertEquals("", s.toString());
        assertThrows(DOMException.class, () -> s.getRangeAt(0));
    }

    @Test
    void collapseMakesACaretAndExtendMakesARange() {
        Selection s = doc.getSelection();
        s.collapse(hello, 2);
        assertEquals("Caret", s.getType());
        assertEquals(1, s.getRangeCount());
        assertSame(hello, s.getAnchorNode());
        assertEquals(2, s.getFocusOffset());

        s.extend(world, 3);
        assertEquals("Range", s.getType());
        assertEquals("forward", s.getDirection());
        assertEquals("llo big wo", s.toString());
        // anchor は動かない
        assertSame(hello, s.getAnchorNode());
        assertEquals(2, s.getAnchorOffset());
        assertSame(world, s.getFocusNode());
    }

    @Test
    void backwardSelectionKeepsAnchorAtTheEnd() {
        Selection s = doc.getSelection();
        s.setBaseAndExtent(world, 3, hello, 2);
        assertEquals("backward", s.getDirection());
        assertSame(world, s.getAnchorNode());
        assertEquals(3, s.getAnchorOffset());
        assertSame(hello, s.getFocusNode());
        assertEquals("llo big wo", s.toString());
        Range r = s.getRangeAt(0);
        assertSame(hello, r.getStartContainer());
        assertSame(world, r.getEndContainer());
    }

    @Test
    void selectAllChildrenAndCollapseToEnds() {
        Selection s = doc.getSelection();
        s.selectAllChildren(a);
        assertEquals("Hello big world", s.toString());
        s.collapseToEnd();
        assertEquals("Caret", s.getType());
        assertSame(a, s.getFocusNode());
        assertEquals(3, s.getFocusOffset());
        s.selectAllChildren(b);
        s.collapseToStart();
        assertEquals(0, s.getFocusOffset());
    }

    @Test
    void addRangeOnlyWhenEmptyAndRemoveAllRangesClears() {
        Selection s = doc.getSelection();
        Range r1 = doc.createRange();
        r1.selectNodeContents(a);
        s.addRange(r1);
        assertEquals(1, s.getRangeCount());
        assertSame(r1, s.getRangeAt(0));

        Range r2 = doc.createRange();
        r2.selectNodeContents(b);
        s.addRange(r2); // 範囲を持っているときは無視される（Chrome と同じ）
        assertSame(r1, s.getRangeAt(0));

        s.removeAllRanges();
        assertEquals(0, s.getRangeCount());
        assertEquals("None", s.getType());
    }

    @Test
    void deleteFromDocumentAndContainsNode() {
        Selection s = doc.getSelection();
        s.setBaseAndExtent(hello, 0, world, 6);
        assertTrue(s.containsNode(bold, false));
        assertFalse(s.containsNode(b, false));
        assertTrue(s.containsNode(a, true));
        s.deleteFromDocument();
        assertEquals("", a.getTextContent());
        assertTrue(s.isCollapsed());
    }

    @Test
    void selectionTracksDomMutations() {
        Selection s = doc.getSelection();
        s.setBaseAndExtent(hello, 1, hello, 4);
        hello.splitText(2);
        assertEquals("ell", s.toString(), "分割しても選択範囲の文字列は変わらない");
        a.removeChild(world);
        assertEquals("ell", s.toString());
    }

    @Test
    void selectionChangeEventIsDispatched() {
        List<String> events = new ArrayList<>();
        Selection s = doc.getSelection();
        doc.addEventListener("selectionchange", e -> events.add(e.getType() + " " + s.getRangeCount()));
        s.collapse(hello, 1);
        s.extend(hello, 3);
        assertEquals(List.of(), events, "変えた所では送らない");
        doc.window().performMicrotaskCheckpoint();
        assertEquals(List.of("selectionchange 1"), events, "続けて変えても 1 回");
        s.removeAllRanges();
        doc.window().performMicrotaskCheckpoint();
        s.removeAllRanges(); // 変わらないので送らない
        doc.window().performMicrotaskCheckpoint();
        assertEquals(List.of("selectionchange 1", "selectionchange 0"), events);
    }

    /** 受け手が選択を同じ所へ置き直しても、知らせは続かない。 */
    @Test
    void selectingTheSamePlaceAgainIsNotAChange() {
        int[] heard = {0};
        Selection s = doc.getSelection();
        doc.addEventListener("selectionchange", e -> {
            heard[0]++;
            if (s.isCollapsed()) {
                s.collapse(hello, 2);
                s.collapseToEnd();
            } else {
                s.setBaseAndExtent(hello, 3, hello, 1);
            }
        });
        s.setBaseAndExtent(hello, 3, hello, 1);
        doc.window().performMicrotaskCheckpoint();
        assertEquals(1, heard[0]);
        assertEquals("backward", s.getDirection());
        s.setBaseAndExtent(hello, 1, hello, 3); // 向きだけが違うのも変更（受け手が元の向きへ戻すので 2 回）
        doc.window().performMicrotaskCheckpoint();
        assertEquals(3, heard[0]);
        s.collapse(hello, 2);
        doc.window().performMicrotaskCheckpoint();
        assertEquals(4, heard[0]);
        assertFalse(doc.window().hasPendingMicrotasks());
    }

    @Test
    void nodesOutsideTheDocumentCannotBeSelected() {
        Selection s = doc.getSelection();
        HtmlElement orphan = (HtmlElement) doc.createElement("div");
        Text t = doc.createTextNode("x");
        orphan.appendChild(t);
        s.collapse(t, 0);
        assertEquals(0, s.getRangeCount());
        assertNull(((HtmlNode) orphan).getParentNode());
    }
}
