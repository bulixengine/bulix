package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CSSRule;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MediaError;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.Range;
import io.github.bulixengine.web.WheelEvent;
import org.junit.jupiter.api.Test;

/** Web IDL の定数（{@code const}）の値は仕様の表と同じ（DOM §2.2・§4.4・§5.2、CSSOM §6.4.1、UI Events §5.6・§6.2）。 */
class IdlConstantsTest {

    @Test
    void nodeTypesAndDocumentPositions() {
        assertEquals(1, Node.ELEMENT_NODE);
        assertEquals(2, Node.ATTRIBUTE_NODE);
        assertEquals(3, Node.TEXT_NODE);
        assertEquals(4, Node.CDATA_SECTION_NODE);
        assertEquals(5, Node.ENTITY_REFERENCE_NODE);
        assertEquals(6, Node.ENTITY_NODE);
        assertEquals(7, Node.PROCESSING_INSTRUCTION_NODE);
        assertEquals(8, Node.COMMENT_NODE);
        assertEquals(9, Node.DOCUMENT_NODE);
        assertEquals(10, Node.DOCUMENT_TYPE_NODE);
        assertEquals(11, Node.DOCUMENT_FRAGMENT_NODE);
        assertEquals(12, Node.NOTATION_NODE);
        assertEquals(0x01, Node.DOCUMENT_POSITION_DISCONNECTED);
        assertEquals(0x02, Node.DOCUMENT_POSITION_PRECEDING);
        assertEquals(0x04, Node.DOCUMENT_POSITION_FOLLOWING);
        assertEquals(0x08, Node.DOCUMENT_POSITION_CONTAINS);
        assertEquals(0x10, Node.DOCUMENT_POSITION_CONTAINED_BY);
        assertEquals(0x20, Node.DOCUMENT_POSITION_IMPLEMENTATION_SPECIFIC);
    }

    @Test
    void realNodesReportTheirTypesAndPositions() {
        try (View s = BulixEngine.html("<html><body><div id='a'><p id='b'>t</p></div></body></html>").size(50, 50).build()) {
            Document doc = s.window().getDocument();
            Element a = doc.getElementById("a");
            Element b = doc.getElementById("b");
            assertEquals(Node.DOCUMENT_NODE, doc.getNodeType());
            assertEquals(Node.ELEMENT_NODE, a.getNodeType());
            assertEquals(Node.TEXT_NODE, b.getFirstChild().getNodeType());
            assertEquals(Node.COMMENT_NODE, doc.createComment("c").getNodeType());
            assertEquals(Node.DOCUMENT_FRAGMENT_NODE, doc.createDocumentFragment().getNodeType());
            assertEquals(Node.DOCUMENT_POSITION_CONTAINED_BY | Node.DOCUMENT_POSITION_FOLLOWING, a.compareDocumentPosition(b));
            assertEquals(Node.DOCUMENT_POSITION_CONTAINS | Node.DOCUMENT_POSITION_PRECEDING, b.compareDocumentPosition(a));
            Element loose = doc.createElement("i");
            assertTrue((a.compareDocumentPosition(loose) & Node.DOCUMENT_POSITION_DISCONNECTED) != 0);
            assertTrue((a.compareDocumentPosition(loose) & Node.DOCUMENT_POSITION_IMPLEMENTATION_SPECIFIC) != 0);
            assertTrue(a.isConnected());
            assertTrue(!loose.isConnected(), "文書に繋がっていない");
            assertTrue(a.hasChildNodes());
            assertTrue(!loose.hasChildNodes());
        }
    }

    /** HTML §4.8.11.1 MediaError。 */
    @Test
    void mediaErrorCodes() {
        assertEquals(1, MediaError.MEDIA_ERR_ABORTED);
        assertEquals(2, MediaError.MEDIA_ERR_NETWORK);
        assertEquals(3, MediaError.MEDIA_ERR_DECODE);
        assertEquals(4, MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED);
    }

    @Test
    void eventPhasesAndUiEventConstants() {
        assertEquals(0, Event.NONE);
        assertEquals(1, Event.CAPTURING_PHASE);
        assertEquals(2, Event.AT_TARGET);
        assertEquals(3, Event.BUBBLING_PHASE);
        assertEquals(0, KeyboardEvent.DOM_KEY_LOCATION_STANDARD);
        assertEquals(1, KeyboardEvent.DOM_KEY_LOCATION_LEFT);
        assertEquals(2, KeyboardEvent.DOM_KEY_LOCATION_RIGHT);
        assertEquals(3, KeyboardEvent.DOM_KEY_LOCATION_NUMPAD);
        assertEquals(0, WheelEvent.DOM_DELTA_PIXEL);
        assertEquals(1, WheelEvent.DOM_DELTA_LINE);
        assertEquals(2, WheelEvent.DOM_DELTA_PAGE);
    }

    @Test
    void rangeAndCssRuleConstants() {
        assertEquals(0, Range.START_TO_START);
        assertEquals(1, Range.START_TO_END);
        assertEquals(2, Range.END_TO_END);
        assertEquals(3, Range.END_TO_START);
        assertEquals(1, CSSRule.STYLE_RULE);
        assertEquals(3, CSSRule.IMPORT_RULE);
        assertEquals(4, CSSRule.MEDIA_RULE);
        assertEquals(5, CSSRule.FONT_FACE_RULE);
        assertEquals(6, CSSRule.PAGE_RULE);
        assertEquals(7, CSSRule.KEYFRAMES_RULE);
        assertEquals(8, CSSRule.KEYFRAME_RULE);
        assertEquals(10, CSSRule.NAMESPACE_RULE);
        assertEquals(12, CSSRule.SUPPORTS_RULE);
    }

    @Test
    void domExceptionLegacyCodes() {
        assertEquals(1, DOMException.INDEX_SIZE_ERR);
        assertEquals(3, DOMException.HIERARCHY_REQUEST_ERR);
        assertEquals(4, DOMException.WRONG_DOCUMENT_ERR);
        assertEquals(5, DOMException.INVALID_CHARACTER_ERR);
        assertEquals(7, DOMException.NO_MODIFICATION_ALLOWED_ERR);
        assertEquals(8, DOMException.NOT_FOUND_ERR);
        assertEquals(9, DOMException.NOT_SUPPORTED_ERR);
        assertEquals(10, DOMException.INUSE_ATTRIBUTE_ERR);
        assertEquals(11, DOMException.INVALID_STATE_ERR);
        assertEquals(12, DOMException.SYNTAX_ERR);
        assertEquals(13, DOMException.INVALID_MODIFICATION_ERR);
        assertEquals(14, DOMException.NAMESPACE_ERR);
        assertEquals(15, DOMException.INVALID_ACCESS_ERR);
        assertEquals(20, DOMException.ABORT_ERR);
        assertEquals(DOMException.HIERARCHY_REQUEST_ERR, new DOMException("", "HierarchyRequestError").getCode());
        assertEquals(DOMException.INVALID_CHARACTER_ERR, new DOMException("", "InvalidCharacterError").getCode());
        assertEquals(DOMException.WRONG_DOCUMENT_ERR, new DOMException("", "WrongDocumentError").getCode());
    }
}
