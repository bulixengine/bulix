package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link HtmlNode#isListenedFor} は配送が呼ぶ受け手（節と Window のリスナー・{@code on<type>} 属性）を全て数える（BX-353）。
 * ホバーの境界の事象とスクロールの事象は、これが偽のときに作られずに飛ばされるので、受け手を 1 つでも見落とすと事象が届かなくなる。
 */
class ListenedForTest {

    private static HtmlNode byId(HtmlDocument doc, String id) {
        return doc.getElementById(id);
    }

    @Test
    void noReceiverMeansNotListened() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id=a class=x title=t><span id=b>t</span></div>");
        assertFalse(byId(doc, "b").isListenedFor("mouseover"));
        assertFalse(byId(doc, "a").isListenedFor("scroll"));
    }

    @Test
    void anInlineHandlerOnTheTargetOrAnAncestorIsAReceiver() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(
                "<div id=a onMouseOver='server:hi'><span id=b>t</span></div><div id=c onscroll='server:s'></div><div id=d onmouseover=''></div>");
        assertTrue(byId(doc, "a").isListenedFor("mouseover"));
        assertTrue(byId(doc, "b").isListenedFor("mouseover"), "祖先の属性は泡立ちで呼ばれる");
        assertTrue(byId(doc, "b").isListenedFor("MouseOver"), "種類は大文字小文字を区別しない");
        assertFalse(byId(doc, "b").isListenedFor("mouseout"));
        assertFalse(byId(doc, "b").isListenedFor("mouseoverx"));
        assertTrue(byId(doc, "c").isListenedFor("scroll"));
        assertFalse(byId(doc, "d").isListenedFor("mouseover"), "空の属性は何も呼ばない");
    }

    @Test
    void dataAttributesAreNotReceivers() {
        // BX-365D: 転送の宣言（data-forward）は MOD の側の受け手になった。エンジンは data-* を受け手と数えない（決定 CH）
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(
                "<ul data-forward='mouseenter' data-forward-action='row'><li id=b>t</li></ul>");
        assertFalse(byId(doc, "b").isListenedFor("mouseenter"));
    }

    @Test
    void aCaptureListenerOnAnAncestorIsAReceiver() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id=a><span id=b>t</span></div>");
        AddEventListenerOptions capture = new AddEventListenerOptions(true, false, false, null);
        doc.addEventListener("mouseenter", e -> {}, capture);
        assertTrue(byId(doc, "b").isListenedFor("mouseenter"), "泡立たない事象も、祖先の捕捉の受け手は受ける");
        assertFalse(byId(doc, "b").isListenedFor("mouseleave"));
    }

    @Test
    void aListenerOnTheWindowIsAReceiver() {
        // 配送の経路は Window まで続く。以前は数えず、Window だけに登録した scroll・pointermove が届かなかった
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id=a><span id=b>t</span></div>");
        assertFalse(doc.isListenedFor("scroll"));
        io.github.bulixengine.api.event.EventListener l = e -> {};
        doc.window().addEventListener("scroll", l);
        assertTrue(doc.isListenedFor("scroll"));
        assertTrue(byId(doc, "b").isListenedFor("scroll"));
        assertFalse(byId(doc, "b").isListenedFor("pointermove"));
        doc.window().removeEventListener("scroll", l);
        assertFalse(doc.isListenedFor("scroll"), "外した受け手は数えない");
    }

    @Test
    void valueEventsNeedAReceiverLikeAnyOtherEvent() {
        // BX-365D: 値の部品の input・change を暗黙に転送する宣言を MOD へ移したので、受け手が無ければ数えない
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<input id=i>");
        assertFalse(byId(doc, "i").isListenedFor("input"));
        assertFalse(byId(doc, "i").isListenedFor("change"));
        doc.addEventListener("input", e -> {});
        assertTrue(byId(doc, "i").isListenedFor("input"));
    }
}
