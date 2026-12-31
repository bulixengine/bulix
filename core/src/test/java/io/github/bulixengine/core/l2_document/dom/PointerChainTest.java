package io.github.bulixengine.core.l2_document.dom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code :hover} と {@code :active} の祖先の列は同じ差分の走査で移す（BX-357 B7。{@code InteractionChains#moveChain}）。外れた節だけを外し、
 * 入った節だけを付け、2 つの状態は互いに混ざらない。対象が同じでも親が移れば列を作り直し、null で全て外す。
 */
class PointerChainTest {

    private static HtmlElement el(HtmlDocument doc, String id) {
        HtmlElement e = (HtmlElement) doc.createElement("div");
        e.setAttribute("id", id);
        return e;
    }

    private static boolean has(InteractionState s, HtmlNode n, int bit) {
        return (s.stateBitsOf(n) & bit) != 0;
    }

    private static String states(InteractionState s, List<HtmlNode> nodes) {
        StringBuilder sb = new StringBuilder();
        for (HtmlNode n : nodes) {
            sb.append(has(s, n, ElementState.HOVER) ? 'h' : '-').append(has(s, n, ElementState.ACTIVE) ? 'a' : '-').append(' ');
        }
        return sb.toString().trim();
    }

    @Test
    void hoverAndActiveMoveTheirOwnChains() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement root = el(doc, "root"), a = el(doc, "a"), a1 = el(doc, "a1"), b = el(doc, "b");
        doc.appendChild(root);
        root.appendChild(a);
        a.appendChild(a1);
        root.appendChild(b);
        List<HtmlNode> all = List.of(root, a, a1, b);
        InteractionState s = new InteractionState();

        assertTrue(s.setHoveredNode(a1));
        assertEquals("h- h- h- --", states(s, all), "対象と祖先が hover");
        assertFalse(s.setHoveredNode(a1), "同じ列は何もしない");
        assertTrue(s.setActiveNode(a));
        assertEquals("ha ha h- --", states(s, all), "active は hover と別の列");
        assertTrue(s.setHoveredNode(b));
        assertEquals("ha -a -- h-", states(s, all), "共通の祖先 root は残り、外れた枝だけ外れる。active は変わらない");

        root.removeChild(a);
        b.appendChild(a);
        assertTrue(s.setActiveNode(a), "対象が同じでも親が移れば列を作り直す");
        assertEquals("ha -a -- ha", states(s, all));

        assertTrue(s.setHoveredNode(null));
        assertTrue(s.setActiveNode(null));
        assertEquals("-- -- -- --", states(s, all), "null で全て外す");
        assertFalse(s.setActiveNode(null));
    }
}
