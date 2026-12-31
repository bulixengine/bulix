package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * DOM の属性の名前は ASCII の小文字で持ち、{@code setAttribute}・{@code getAttribute}・{@code hasAttribute}・{@code removeAttribute}・
 * {@code toggleAttribute} は名前を小文字にして読む（HTML の文書の要素の規則。パーサは SVG の要素の属性も小文字で持つ）。以前は名前をそのまま持ち、
 * {@code setAttribute("preserveAspectRatio", …)} が描き手の読む {@code preserveaspectratio} と別の属性になって効かず（デモの「試す」の節で
 * 見つけた）、{@code getAttribute("viewBox")} は読み込んだ文書の値を引けなかった。
 */
class AttributeNameCaseTest {
    private static HtmlNode first(HtmlNode n, String tag) {
        if (n.nodeType == NodeType.ELEMENT && n.tag.equals(tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode f = first(c, tag);
            if (f != null) return f;
        }
        return null;
    }

    @Test
    void namesAreLowercasedOnEveryEntry() {
        HtmlNode svg = first(HtmlParser.parse("<svg viewBox='0 0 10 10'><image/></svg>"), "svg");
        assertEquals("0 0 10 10", svg.getAttribute("viewBox"), "パーサが小文字で持つ属性を大文字混じりの名前で引ける");
        assertTrue(svg.hasAttribute("VIEWBOX"));
        HtmlNode image = first(svg, "image");
        image.setAttribute("preserveAspectRatio", "none");
        assertEquals("none", image.getAttribute("preserveaspectratio"));
        assertEquals(List.of("preserveaspectratio"), image.getAttributeNames(), "別の名前の属性を作らない");
        image.setAttribute("PRESERVEASPECTRATIO", "xMinYMin slice");
        assertEquals(1, image.getAttributeNames().size());
        assertEquals("xMinYMin slice", image.getAttributeOr("preserveAspectRatio", null), "値の大文字は変えない");
        assertTrue(image.toggleAttribute("Data-On"));
        assertTrue(image.hasAttribute("data-on"));
        image.removeAttribute("Data-On");
        assertFalse(image.hasAttribute("data-on"));
        image.removeAttribute("preserveAspectRatio");
        assertNull(image.getAttribute("preserveaspectratio"));
        String lower = "already-lower";
        assertSame(lower, NodeAttributes.lower(lower), "小文字だけの名前は確保しない");
    }

    /** 大文字混じりの名前で書いた SVG の属性も描き手が読む（以前は別の属性になり、描き直しても meet のままだった）。 */
    @Test
    void aCamelCaseSvgAttributeReachesTheRenderer() {
        String img = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 2 1'%3E%3Crect width='2' height='1' fill='red'/%3E%3C/svg%3E";
        String html = "<style>html,body{margin:0;background:#fff}</style><svg width='100' height='100' style='display:block'>"
                + "<image id='i' href=\"" + img + "\" width='100' height='100'/></svg>";
        try (StandaloneHost v = new StandaloneHost(html, 100, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(100, 100, 1f)) {
            v.frame(1000, cpu, true);
            assertEquals(0xFFFFFFFF, cpu.pixmap().getStraight(50, 10), "meet: 2:1 は縦の中央（25..75）だけ");
            v.document().getElementById("i").setAttribute("preserveAspectRatio", "none");
            v.frame(1016, cpu, true);
            assertNotEquals(0xFFFFFFFF, cpu.pixmap().getStraight(50, 10), "none: 枠いっぱいに伸ばす");
        }
    }
}
