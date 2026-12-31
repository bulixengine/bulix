package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 文字の印（{@link TextMark}。BX-393）: 指した文字に、内容ではなく由来で付いて行く。変換の側から見た形は {@code CompositionModelTest}。 */
class TextMarkTest {
    private HtmlDocument document;
    private HtmlElement root;
    private HtmlText text;
    private TextMark mark;

    /** {@code abkacd} の {@code ka}。 */
    @BeforeEach
    void mark() {
        document = new HtmlDocument();
        root = (HtmlElement) document.createElement("div");
        document.appendChild(root);
        text = (HtmlText) document.createTextNode("abkacd");
        root.appendChild(text);
        mark = new TextMark(document);
        mark.add(text, 2, 4);
    }

    private void stands(HtmlNode start, int from, HtmlNode end, int to) {
        assertTrue(mark.stands(root));
        assertEquals(from + "-" + to, mark.start() + "-" + mark.end());
        assertTrue(mark.startNode() == start && mark.endNode() == end);
    }

    /** 新しい頁で {@code change} を行うと、もう何も指さず、元の文字列に戻しても戻らない。 */
    private void lost(Consumer<HtmlText> change) {
        mark();
        change.accept(text);
        assertFalse(mark.stands(root), text.getData());
        assertFalse(mark.emptied());
        text.setData("abkacd");
        assertFalse(mark.stands(root), "書いたのは頁");
    }

    @Test
    void textBesideItIsNotPartOfIt() {
        text.insertData(2, "k");
        stands(text, 3, text, 5);
        text.insertData(5, "ka");
        stands(text, 3, text, 5);
        text.replaceData(0, 3, "");
        stands(text, 0, text, 2);
    }

    /** 中へ入った文字は印ではない。どけば、また続いた 1 つの文字になる（同じ範囲の書き直しは、頁の文字）。 */
    @Test
    void textInsideItSplitsIt() {
        text.insertData(3, "k");
        assertFalse(mark.stands(root));
        assertEquals(2, mark.length());
        text.deleteData(3, 1);
        stands(text, 2, text, 4);
        text.replaceData(3, 0, "");
        text.replaceData(2, 2, "ka");
        assertFalse(mark.stands(root));
    }

    @Test
    void whatThePageRewritesIsThePages() {
        lost(t -> t.replaceData(2, 2, "ka"));
        lost(t -> t.replaceData(3, 1, "a"));
        lost(t -> t.deleteData(1, 2));
        lost(t -> t.setData("abkacX"));
        lost(t -> t.setData(""));
    }

    /** 印より広い所を同じ文字列で書き直したのは、何も変えていない。 */
    @Test
    void aWiderRewriteOfTheSameTextChangesNothing() {
        text.setData("abkacd");
        text.replaceData(1, 3, "bka");
        text.replaceData(2, 3, "kac");
        stands(text, 2, text, 4);
    }

    @Test
    void itFollowsTheNodes() {
        HtmlText tail = (HtmlText) text.splitText(3);
        stands(text, 2, tail, 1);
        HtmlElement bold = (HtmlElement) document.createElement("b");
        root.insertBefore(bold, tail);
        bold.appendChild(tail);
        stands(text, 2, tail, 1);
        HtmlText between = (HtmlText) document.createTextNode("");
        root.insertBefore(between, bold);
        stands(text, 2, tail, 1);
        between.setData("X");
        assertFalse(mark.stands(root));
        between.remove();
        stands(text, 2, tail, 1);
        text.remove();
        assertFalse(mark.stands(root));
        assertTrue(mark.dropped(root));
        root.insertBefore(text, bold);
        stands(text, 2, tail, 1);
    }

    /** 隣の節へまとめても、範囲も印も同じ文字を指す。 */
    @Test
    void joinedTextKeepsItsMarkAndRanges() {
        HtmlText tail = (HtmlText) text.splitText(3);
        HtmlRange range = (HtmlRange) document.createRange();
        range.setStart(tail, 1);
        range.setEnd(tail, 2);
        int at = text.getLength();
        text.edit(at, 0, tail.getData());
        tail.joined(text, at);
        tail.taken();
        tail.remove();
        stands(text, 2, text, 4);
        assertEquals("c", range.toString());
        assertEquals("4-5", range.getStartOffset() + "-" + range.getEndOffset());
    }

    /** 利用者が消した分は縮み、全部を消せば空。頁が壊した後なら、空ではなく、何も指さないまま。 */
    @Test
    void whatTheUserErasesShrinksIt() {
        text.edit(3, 2, "");
        stands(text, 2, text, 3);
        text.edit(1, 2, "");
        assertTrue(mark.emptied());
        mark();
        text.replaceData(3, 1, "X");
        text.edit(0, 6, "");
        assertFalse(mark.emptied());
    }

    @Test
    void anotherDocumentIsOutOfReach() {
        HtmlDocument other = new HtmlDocument();
        HtmlNode elsewhere = (HtmlNode) other.createElement("div");
        other.appendChild(elsewhere);
        elsewhere.appendChild(text);
        root.appendChild(text);
        assertFalse(mark.stands(root));
    }

    /** 欄の値の代入は知らせが無いので、値の全体で分かる。元の値に戻れば、また指す。空の印は、値の中の位置。 */
    @Test
    void aFieldIsComparedAsAWhole() {
        HtmlElement field = (HtmlElement) document.createElement("input");
        root.appendChild(field);
        field.setAttribute("value", "abcd");
        mark = new TextMark(field, 2, 2);
        stands(field, 2, field, 2);
        field.setAttribute("value", "abXcd");
        assertFalse(mark.stands(root));
        field.setAttribute("value", "abcd");
        stands(field, 2, field, 2);
    }
}
