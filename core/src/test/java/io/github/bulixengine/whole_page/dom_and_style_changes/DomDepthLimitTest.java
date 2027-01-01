package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-351（計画書 §1.8 の 重さ「中」の不具合）: DOM API で作る深い木は、解析と同じ深さの上限（{@code ParseLimits#maxDepth}）で断る
 * （{@code HierarchyRequestError}）。以前は解析の上限 256 が DOM API に掛からず、深さ 1,000 の木でフレームが {@code StackOverflowError} になった。
 */
class DomDepthLimitTest {
    private static final int LIMIT = HtmlParser.defaultLimits().maxDepth();

    /** 要素 {@code e} の深さ（文書の根の直下の {@code html} を 1）。 */
    private static int depth(Element e) {
        int d = 0;
        for (var n = e; n != null; n = n.getParentElement()) d++;
        return d;
    }

    @Test
    void appendingPastTheDepthLimitIsRefusedAndTheFrameStillDraws() {
        try (StandaloneHost v = new StandaloneHost("<div id=r></div>", 200, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(200, 100, 1f)) {
            Document doc = v.document();
            Element cur = doc.getElementById("r");
            DOMException refused = null;
            for (int i = 0; i < 1000 && refused == null; i++) {
                Element el = doc.createElement("div");
                try {
                    cur.appendChild(el);
                    cur = el;
                } catch (DOMException e) {
                    refused = e;
                }
            }
            assertTrue(refused != null, "上限を超える挿入は断る");
            assertEquals("HierarchyRequestError", refused.getName());
            assertEquals(LIMIT, depth(cur), "上限の深さまでは入る");
            assertTrue(v.frame(16, b, true), "上限までの木は描ける（StackOverflowError にならない）");
        }
    }

    @Test
    void aDeepDetachedSubtreeIsRefusedWhereItGrowsPastTheLimit() {
        try (StandaloneHost v = new StandaloneHost("<div id=r></div>", 200, 100, FontResolver.FALLBACK)) {
            Document doc = v.document();
            Element top = doc.createElement("div");
            Element cur = top;
            for (int i = 1; i < LIMIT; i++) {
                Element el = doc.createElement("div");
                cur.appendChild(el);
                cur = el;
            }
            Element deepest = cur;
            assertThrows(DOMException.class, () -> deepest.appendChild(doc.createElement("div")), "外した木でも上限で断る");
            Element r = doc.getElementById("r");
            assertThrows(DOMException.class, () -> r.appendChild(top), "上限の高さの木を深い所へ付けると超えるので断る");
            assertEquals(0, r.getChildElementCount(), "断った挿入は木を変えない");
        }
    }

    @Test
    void innerHtmlBelowADeepElementIsRefusedPastTheLimit() {
        try (StandaloneHost v = new StandaloneHost("<div id=r></div>", 200, 100, FontResolver.FALLBACK)) {
            Document doc = v.document();
            Element cur = doc.getElementById("r");
            while (depth(cur) < LIMIT - 10) {
                Element el = doc.createElement("div");
                cur.appendChild(el);
                cur = el;
            }
            Element at = cur;
            at.setInnerHTML("<b>" + "<i>".repeat(5) + "</i>".repeat(5) + "</b>");
            assertEquals(1, at.getChildElementCount(), "上限の内なら入る");
            assertThrows(DOMException.class, () -> at.setInnerHTML("<span>".repeat(20)), "innerHTML も木の深さで断る");
        }
    }
}
