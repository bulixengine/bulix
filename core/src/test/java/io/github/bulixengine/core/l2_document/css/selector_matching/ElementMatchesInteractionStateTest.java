package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DOM の {@code matches}・{@code closest}・{@code querySelector(All)} は、要素の対話状態（:hover・:focus など）をスタイルと同じ値で読む
 * （Selectors 4 の利用者の動作の擬似クラス。以前は属性だけの既定の状態で照合し、ポインタが乗った要素にも {@code matches(':hover')} が偽だった。
 * BX-331 の Chrome との比較で終わりの状態を照合して見つけた）。
 */
class ElementMatchesInteractionStateTest {
    private static final String HTML = "<html><head><style>body{margin:0} div{width:100px;height:50px}</style></head>"
            + "<body><section id=s><div id=a>a</div><div id=b>b</div></section></body></html>";

    private static StandaloneHost host() {
        StandaloneHost h = new StandaloneHost(HTML, 200, 200, FontResolver.FALLBACK);
        h.frame(1000, new SoftwareRenderBackend(200, 200), true);
        return h;
    }

    @Test
    void anElementUnderThePointerMatchesHover() {
        StandaloneHost h = host();
        SoftwareRenderBackend be = new SoftwareRenderBackend(200, 200);
        h.mouseMove(50, 75); // #b の上
        h.frame(1016, be, false);
        Document d = h.document();
        Element a = d.getElementById("a"), b = d.getElementById("b");
        assertTrue(b.matches(":hover"), "ポインタの下の要素");
        assertTrue(d.getElementById("s").matches(":hover"), ":hover は祖先にも掛かる");
        assertFalse(a.matches(":hover"), "ポインタの外の要素");
        assertSame(b, d.querySelector("div:hover"));
        assertEquals(1, d.querySelectorAll("div:hover").getLength());
        assertSame(d.getElementById("s"), b.closest("section:hover"));
        h.mouseMove(50, 25); // #a の上へ
        h.frame(1032, be, false);
        assertTrue(a.matches(":hover"));
        assertFalse(b.matches(":hover"));
        h.close();
    }

    /** DOM §4.2.6: {@code querySelector(All)} は自分の子孫だけを返し、自分（文書・要素）を含めない。 */
    @Test
    void queriesReturnDescendantsOnly() {
        StandaloneHost h = host();
        Document d = h.document();
        Element s = d.getElementById("s");
        assertEquals(0, s.querySelectorAll("section").getLength(), "要素自身を含めない");
        assertEquals(null, s.querySelector("section"));
        assertEquals(2, s.querySelectorAll("*").getLength());
        for (int i = 0; i < d.querySelectorAll("*").getLength(); i++) {
            assertTrue(d.querySelectorAll("*").item(i) instanceof Element, "文書の節を含めない");
        }
        h.close();
    }

    @Test
    void theFocusedElementMatchesFocus() {
        StandaloneHost h = new StandaloneHost("<html><body><input id=i><input id=j></body></html>", 200, 200, FontResolver.FALLBACK);
        SoftwareRenderBackend be = new SoftwareRenderBackend(200, 200);
        h.frame(1000, be, true);
        Element i = h.document().getElementById("i");
        h.post(() -> h.ui().edits().focus((HtmlNode) i, false));
        h.frame(1016, be, false);
        assertTrue(i.matches(":focus"));
        assertFalse(h.document().getElementById("j").matches(":focus"));
        assertTrue(h.document().getBody().matches(":focus-within"));
        h.close();
    }
}
