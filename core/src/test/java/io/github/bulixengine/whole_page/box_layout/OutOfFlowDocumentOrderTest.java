package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ②: 包含ブロックが置いた流れの外の層は、子の並びの文書の順の位置へ入る（z-index: auto の位置指定の箱は文書の順に重なる。CSS 2.2
 * 付録 E）。順はレイアウトが流れの外の箱を持ち上げた子（{@code PlacedFragment#via}）から決め、DOM の {@code compareDocumentPosition} を
 * 引かない。前の子の中の絶対配置の箱は、後ろの相対配置の兄弟の下に描く（末尾に足すと上に出る）。
 */
class OutOfFlowDocumentOrderTest {
    private static final String RED = "position:absolute;left:0;top:0;width:40px;height:40px;background:#ff0000";
    private static final String GREEN = "position:relative;display:block;width:40px;height:40px;background:#00ff00";

    @Test
    void anAbsoluteBoxInsideAnEarlierBlockChildPaintsUnderALaterRelativeSibling() {
        String html = "<style>body{margin:0}</style><div style=position:relative>"
                + "<div id=a><div><div style='" + RED + "'></div></div></div>"
                + "<div id=b style='" + GREEN + "'></div></div>";
        assertEquals(0xFF00FF00, pixel(html, v -> { }, 20, 20));
    }

    @Test
    void anAbsoluteBoxInsideAnEarlierInlineChildPaintsUnderALaterRelativeSibling() {
        String html = "<style>body{margin:0;font-size:10px}</style><div style=position:relative>"
                + "<span>x<b><i style='" + RED + "'></i></b></span>"
                + "<span id=b style='" + GREEN + "'></span></div>";
        assertEquals(0xFF00FF00, pixel(html, v -> { }, 20, 20));
    }

    @Test
    void aLaterAbsoluteBoxPaintsOverAnEarlierRelativeSibling() {
        String html = "<style>body{margin:0}</style><div style=position:relative>"
                + "<div id=b style='" + GREEN + "'></div>"
                + "<div><div style='" + RED + "'></div></div></div>";
        assertEquals(0xFFFF0000, pixel(html, v -> { }, 20, 20));
    }

    @Test
    void movingTheAbsoluteBoxAfterTheSiblingReordersThemIncrementally() {
        String html = "<style>body{margin:0}</style><div id=cb style=position:relative>"
                + "<div id=a><div id=red style='" + RED + "'></div></div>"
                + "<div id=b style='" + GREEN + "'></div><div id=c></div></div>";
        int moved = pixel(html, v -> byId(v, "c").appendChild(byId(v, "red")), 20, 20);
        assertEquals(0xFFFF0000, moved, "後ろの子へ移した絶対配置の箱は兄弟の上");
        String fresh = "<style>body{margin:0}</style><div id=cb style=position:relative>"
                + "<div id=a></div><div id=b style='" + GREEN + "'></div><div id=c><div id=red style='" + RED + "'></div></div></div>";
        assertEquals(pixel(fresh, v -> { }, 20, 20), moved, "増分のフレームは最初から開いたのと同じ");
    }

    private static HtmlNode byId(StandaloneHost v, String id) {
        return (HtmlNode) ((HtmlDocument) v.root().nodeDocument()).getElementById(id);
    }

    private static int pixel(String html, Consumer<StandaloneHost> change, int x, int y) {
        try (StandaloneHost v = new StandaloneHost(html, 64, 64, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(64, 64, 1f).clearColor(0xFFFFFFFF)) {
            v.frame(1000, sw, true);
            change.accept(v);
            v.frame(1016, sw, true);
            return sw.pixmap().getStraight(x, y);
        }
    }
}
