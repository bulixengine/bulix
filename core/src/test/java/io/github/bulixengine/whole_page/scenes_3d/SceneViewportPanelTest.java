package io.github.bulixengine.whole_page.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.extension.scene3d.OrthographicCamera;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-213 §4.2: 1 枚の HTML の板を何枚もの窓で映したときの、絵・当たり・文字の入力・IME・位置の問い。窓 a は 400 × 200（1 CSS px が 1 画素）、窓 b は
 * 200 × 200（2 CSS px が 1 画素）で、どちらも板の中心を窓の中心に写す。
 */
class SceneViewportPanelTest {
    private static final int W = 600, H = 300;
    private static final String PAGE = "<html><head><style>body{margin:0;background:#fff}viewport-3d{position:absolute;top:0;height:200px;background:#dde}"
            + "#a{left:0;width:400px}#b{left:400px;width:200px}</style></head><body><viewport-3d id='a'></viewport-3d><viewport-3d id='b'></viewport-3d>%s</body></html>";
    private static final String CARD = "<div id='c' style='position:relative;width:200px;height:100px;background:#246'>"
            + "<input id='t' value='hello' style='position:absolute;box-sizing:border-box;margin:0;left:20px;top:20px;width:120px;height:30px'>"
            + "<div id='o' style='position:absolute;left:20px;top:60px;width:120px;height:30px;overflow:auto;background:#fff'><div style='height:300px'></div></div></div>";

    private final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
    private final SoftwareRenderBackend canvas = new SoftwareRenderBackend(W, H);
    private double now = 10_000;

    private StandaloneHost open(String extra) {
        StandaloneHost v = new StandaloneHost(PAGE.formatted(extra), W, H, FontResolver.FALLBACK);
        v.clock(clock);
        return v;
    }

    private static Viewport3D window(StandaloneHost v, String id) { return TestScenes.api(v).viewport(id).orElseThrow(); }

    private static void look(Scene s, Viewport3D v, double height) {
        OrthographicCamera c = s.createOrthographicCamera(height, 0.1, 100);
        c.setPosition(0, 0, 10);
        v.setScene(s);
        v.setCamera(c);
    }

    /** 2 枚の窓に同じ世界と板を映す。 */
    private Panel3D card(StandaloneHost v) {
        Scene s = TestScenes.api(v).createScene();
        look(s, window(v, "a"), 2);
        look(s, window(v, "b"), 4);
        Panel3D p = s.createPanel();
        p.getElement().setInnerHTML(CARD);
        s.add(p);
        draw(v);
        draw(v);
        return p;
    }

    private Pixmap draw(StandaloneHost v) {
        now += 16;
        clock.advanceMillis(16);
        v.frame(now, canvas, false);
        return canvas.pixmap();
    }

    private static String hit(StandaloneHost v, double x, double y) {
        var h = v.ui().hitTest(x, y);
        return h == null ? "" : h.baseId();
    }

    private static void press(StandaloneHost v, double x, double y) {
        v.mouseMove(x, y);
        v.mouseButton(true, 0);
        v.mouseButton(false, 0);
    }

    private static DOMRect rect(StandaloneHost v, String id) { return ((Element) v.ui().findNode(id)).getBoundingClientRect(); }

    @Test
    void thePanelIsDrawnAndHitInEveryViewport() {
        try (StandaloneHost v = open("")) {
            card(v);
            Pixmap p = draw(v);
            assertEquals(0xFF224466, p.getStraight(105, 55));
            assertEquals(0xFF224466, p.getStraight(500 - 48, 100 - 23), "窓 b では半分の大きさ");
            assertEquals(0xFFDDDDEE, p.getStraight(500 - 52, 100 - 23));
            assertEquals("t", hit(v, 100 + 30, 50 + 30));
            assertEquals("t", hit(v, 450 + 15, 75 + 15));
            assertEquals("c", hit(v, 450 + 5, 75 + 5));
            assertEquals("b", hit(v, 410, 10));
            var h = v.ui().hitTest(450 + 15, 75 + 15);
            assertEquals(10, h.localX(), 1e-3);
            assertEquals(v.ui().findNode("b").nodeId(), h.viewport());
        }
    }

    @Test
    void typingAndTheImeRectFollowTheViewportThatWasPressed() {
        try (StandaloneHost v = open("")) {
            card(v);
            press(v, 450 + 60, 75 + 17);
            v.charTyped('X');
            draw(v);
            assertTrue(v.ui().findNode("t").getAttribute("value").contains("X"));
            float[] b = v.imeCursorRect();
            assertTrue(b[0] >= 460 && b[0] <= 520 && b[1] >= 80 && b[1] <= 100, "窓 b の上: " + b[0] + "," + b[1]);
            press(v, 100 + 120, 50 + 35);
            v.compositionStart();
            v.compositionUpdate("\u304b", 1);
            draw(v);
            float[] a = v.imeCursorRect();
            assertTrue(a[0] >= 120 && a[0] <= 240 && a[1] >= 70 && a[1] <= 100, "窓 a の上: " + a[0] + "," + a[1]);
            assertEquals(2, a[3] / b[3], 0.3, "窓 b では半分の高さ");
        }
    }

    @Test
    void rectsAnswerInTheViewportOfTheEventAndThenOfTheLastPress() {
        try (StandaloneHost v = open("")) {
            card(v);
            assertEquals(120, rect(v, "t").getX(), 1e-2, "押すまでは先に映した窓");
            List<Double> seen = new ArrayList<>();
            v.ui().findNode("c").addEventListener("mousemove", e -> seen.add((double) Math.round(rect(v, "t").getX())));
            v.mouseMove(450 + 20, 75 + 20);
            clock.advanceMillis(100); // 移動のイベントは 50 ms ごとに間引く
            v.mouseMove(100 + 40, 50 + 40);
            assertEquals(List.of(460.0, 120.0), seen, "イベントの間は、ポインタのある窓");
            press(v, 450 + 5, 75 + 5);
            assertEquals(460, rect(v, "t").getX(), 1e-2);
            assertEquals(60, rect(v, "t").getWidth(), 1e-2);
            v.ui().findNode("b").parent().removeChild(v.ui().findNode("b"));
            draw(v);
            assertEquals(120, rect(v, "t").getX(), 1e-2, "押した窓が消えたら、残りの窓");
        }
    }

    @Test
    void scrollbarsAndWheelWorkInTheSmallViewport() {
        try (StandaloneHost v = open("")) {
            card(v);
            HtmlNode o = v.ui().findNode("o");
            v.mouseMove(450 + 10 + 58, 75 + 32);
            v.mouseButton(true, 0);
            v.mouseMove(450 + 10 + 58, 75 + 40);
            v.mouseButton(false, 0);
            float dragged = v.ui().scrollState().getScrollY(o);
            assertTrue(dragged > 50, "つまみのドラッグ: " + dragged);
            v.mouseMove(450 + 30, 75 + 35);
            v.scroll(0, 2);
            for (int i = 0; i < 40; i++) draw(v);
            assertTrue(v.ui().scrollState().getScrollY(o) < dragged);
        }
    }

    @Test
    void htmlAboveOneViewportCoversOnlyThatOne() {
        try (StandaloneHost v = open("<div id='hud' style='position:absolute;left:90px;top:40px;width:220px;height:120px;background:rgba(255,0,0,.5)'></div>")) {
            card(v);
            assertEquals("hud", hit(v, 130, 80));
            assertEquals("t", hit(v, 465, 90));
            assertEquals(0xFF224466, draw(v).getStraight(455, 80));
            assertNotEquals(0xFF224466, draw(v).getStraight(105, 55));
        }
    }

    /** 長い文書を送った先の窓でも、板は同じに写り、当たる。 */
    @Test
    void panelsWorkOnAScrolledPage() {
        try (StandaloneHost v = open("<div style='height:4000px'></div>")) {
            card(v);
            int[] top = draw(v).pixels().clone();
            for (String id : List.of("a", "b")) v.ui().findNode(id).setAttribute("style", "top:3000px");
            v.document().getDocumentElement().scrollTo(0, 3000);
            for (int i = 0; i < 3; i++) draw(v);
            assertEquals(3000, v.document().getDocumentElement().getScrollTop(), 1);
            int[] down = draw(v).pixels();
            int far = 0;
            for (int y = 0; y < 200; y++) for (int x = 0; x < W - 20; x++) if (top[y * W + x] != down[y * W + x]) far++;
            assertEquals(0, far, "同じ絵");
            assertEquals("t", hit(v, 130, 80));
            assertEquals(120, rect(v, "t").getX(), 1e-2);
            assertEquals(70, rect(v, "t").getY(), 1e-2);
        }
    }

    /** 板の中に置いた窓: 世界は映るが板は映さない（自分を映しても巡らない）。 */
    @Test
    void aViewportInsideAPanelShowsTheWorldWithoutPanels() {
        try (StandaloneHost v = open("")) {
            Scene s = TestScenes.api(v).createScene();
            s.setBackground(0xFF101820);
            look(s, window(v, "a"), 2);
            Panel3D p = s.createPanel();
            p.getElement().setInnerHTML("<div id='c' style='width:200px;height:100px;background:#246'><viewport-3d id='in' style='position:absolute;left:100px;top:0;width:100px;height:100px'></viewport-3d></div>");
            s.add(p);
            var cube = s.createMesh(s.createBoxGeometry(0.5, 0.5, 0.5), s.createMaterial().setColor(0xFF0000).setUnlit(true));
            cube.setPosition(0, 0, -3);
            s.add(cube);
            look(s, window(v, "in"), 2);
            for (int i = 0; i < 4; i++) draw(v);
            Pixmap at = draw(v);
            assertEquals(0xFF224466, at.getStraight(110, 60));
            assertEquals(0xFF101820, at.getStraight(205, 60), "中の窓の背景");
            assertEquals(0xFFFF0000, at.getStraight(250, 100), "中の窓に映る箱（板は映らない）");
            assertEquals("in", hit(v, 250, 100));
            assertEquals("c", hit(v, 110, 60));
            assertFalse(v.needsFrame(), "巡って描き直し続けない");
            cube.getMaterial().setColor(0x00FF00);
            draw(v);
            assertEquals(0xFF00FF00, draw(v).getStraight(250, 100), "中の窓の世界の変化も板へ届く");
        }
    }
}
