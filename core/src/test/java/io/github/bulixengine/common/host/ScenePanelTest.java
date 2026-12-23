package io.github.bulixengine.common.host;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.scene3d.SceneImpl;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.extension.scene3d.Camera;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.extension.scene3d.Scene;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** P6c: 場面の中の板 {@code <ui-panel-3d>} の絵と当たり判定（正投影・100 px = 長さ 1 なので、正面の板は 1 CSS px が 1 画素）。 */
class ScenePanelTest {
    private static final int W = 400, H = 300;
    private static final String STYLE = "<style>body{margin:0;background:#fff}scene-3d{display:block;width:400px;height:300px}"
            + ".card{width:200px;height:100px;background:#204080;color:#fff;font-size:20px}button{border:0;margin:0;padding:0}</style>";

    private final Clock.Manual clock = new Clock.Manual(10_000);
    private final SoftwareRenderBackend canvas = new SoftwareRenderBackend(W, H);
    private double now;

    private StandaloneHost open(String panels) {
        return new StandaloneHost("<html><head>" + STYLE + "</head><body><scene-3d id='s'>" + panels + "</scene-3d></body></html>", W, H, FontResolver.FALLBACK);
    }

    /** 高さ 3（= 300 px）の正投影のカメラを {@code z = 10} に置いた場面。 */
    private Scene scene(StandaloneHost v) {
        v.clock(clock);
        Scene s = SceneImpl.of(v.ui(), v.ui().findNode("s"));
        Camera c = s.createOrthographicCamera(3, 0.1, 100);
        c.setPosition(0, 0, 10);
        s.add(c);
        s.setCamera(c);
        draw(v);
        return s;
    }

    private Pixmap draw(StandaloneHost v) {
        now += 16;
        v.frame(now, canvas, false);
        return canvas.pixmap();
    }

    private static String hit(StandaloneHost v, double x, double y) {
        SceneHit h = v.ui().hitTest(x, y);
        return h == null ? "" : h.baseId();
    }

    @Test
    void aFrontPanelLooksLikeTheSameHtmlOnThePage() {
        String card = "<div class='card'>Panel <b>text</b><button id='k' style='position:absolute;left:20px;top:50px;width:60px;height:30px;background:#c33'></button></div>";
        try (StandaloneHost v = open("<ui-panel-3d>" + card + "</ui-panel-3d>");
             StandaloneHost flat = new StandaloneHost("<html><head>" + STYLE + "</head><body><div style='position:absolute;left:100px;top:100px'>" + card
                     + "</div></body></html>", W, H, FontResolver.FALLBACK)) {
            scene(v);
            Pixmap a = draw(v).copy();
            SoftwareRenderBackend other = new SoftwareRenderBackend(W, H);
            flat.frame(16, other, true);
            Pixmap b = other.pixmap();
            int far = 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    for (int s = 0; s < 24; s += 8) if (Math.abs((a.getStraight(x, y) >> s & 255) - (b.getStraight(x, y) >> s & 255)) > 3) { far++; break; }
                }
            }
            assertEquals(0xFF204080, a.getStraight(290, 110));
            assertEquals(0xFFCC3333, a.getStraight(150, 165));
            assertTrue(far < 20, "ページに置いた同じ HTML と同じ絵: 違う画素 " + far);
        }
    }

    @Test
    void hitsLandOnTheProjectedContent() {
        try (StandaloneHost v = open("<ui-panel-3d id='p' position='0.5 0 0'><div class='card' id='c'><button id='k' style='position:absolute;left:20px;top:50px;"
                + "width:60px;height:30px'></button></div></ui-panel-3d>")) {
            scene(v);
            assertEquals("k", hit(v, 150 + 25, 100 + 55));
            assertEquals("c", hit(v, 150 + 5, 100 + 5));
            assertEquals("s", hit(v, 145, 105), "板の外は場面");
            SceneHit h = v.ui().hitTest(175, 155);
            assertEquals(5, h.localX(), 1e-3);
            assertEquals(5, h.localY(), 1e-3);
            assertEquals(20, h.absX(), 1e-3, "板の中の位置は、場面の左上に置いた文書の座標");
            SceneHit local = v.ui().localCoords("k", 175, 155);
            assertEquals(5, local.localX(), 1e-3);
            assertEquals("k", v.drawnFrame().hit(175, 155).baseId(), "描いたフレームの当たりも同じ");
        }
    }

    @Test
    void aTurnedPanelIsHitInPerspective() {
        try (StandaloneHost v = open("<camera-3d position='0 0 4' fov='50'></camera-3d><ui-panel-3d id='p' rotation='0 50 0'><div class='card' id='c'>"
                + "<button id='k' style='position:absolute;left:170px;top:70px;width:30px;height:30px;background:#c33'></button></div></ui-panel-3d>")) {
            v.clock(clock);
            draw(v);
            Pixmap a = draw(v);
            int red = 0, wrong = 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    boolean onRed = a.getStraight(x, y) == 0xFFCC3333;
                    if (onRed) red++;
                    if (onRed && !hit(v, x + 0.5, y + 0.5).equals("k")) wrong++;
                }
            }
            assertTrue(red > 200, "赤いボタンが写る: " + red);
            assertEquals(0, wrong, "ボタンに見える画素は、どれもボタンに当たる");
        }
    }

    @Test
    void nearerThingsHideThePanelAndPointerEventsNoneLetsThePointThrough() {
        try (StandaloneHost v = open("<ui-panel-3d id='far' position='0 0 -1'><div class='card' id='b'></div></ui-panel-3d>"
                + "<ui-panel-3d id='near' style='pointer-events:none'><div style='width:200px;height:100px'><div class='card' id='a' style='width:50px;pointer-events:auto'></div></div></ui-panel-3d>")) {
            Scene s = scene(v);
            assertEquals("a", hit(v, 110, 110));
            assertEquals("b", hit(v, 250, 110), "手前の板の pointer-events: none の所は奥の板へ通す");
            Mesh box = s.createMesh(s.createBoxGeometry(0.4, 0.4, 0.4), s.createMaterial());
            box.setPosition(0.5, 0.3, 2);
            s.add(box);
            draw(v);
            assertEquals("s", hit(v, 250, 110), "手前のメッシュに隠れた所は板に当たらない");
            assertSame(box, s.pick(250, 110).object());
            assertNull(s.pick(110, 110), "板の中身に当たる所では物を選ばない");
            box.setPosition(0.5, 0.3, -3);
            draw(v);
            assertEquals("b", hit(v, 250, 110));
        }
    }

    @Test
    void changesInThePanelAreRedrawnWithoutTouchingThePage() {
        try (StandaloneHost v = open("<ui-panel-3d><div class='card' id='c'></div></ui-panel-3d>")) {
            scene(v);
            draw(v);
            assertFalse(v.needsFrame(), "静止した板はフレームを組まない");
            v.ui().findNode("c").setAttribute("style", "background:#0a0");
            assertTrue(v.needsFrame());
            long full = canvas.fullFrames();
            assertEquals(0xFF00AA00, draw(v).getStraight(200, 150));
            v.ui().findNode("c").setAttribute("style", "background:#0a0;width:300px");
            assertEquals(0xFF00AA00, draw(v).getStraight(60, 150), "中身が広がれば板も広がる");
            assertEquals(full, canvas.fullFrames());
            v.ui().findNode("c").parent().setAttribute("hidden", "");
            assertEquals(0xFFFFFFFF, draw(v).getStraight(200, 150));
            assertEquals("s", hit(v, 200, 150));
        }
    }

    @Test
    void aPanelMadeInJavaMovesWithItsParent() {
        try (StandaloneHost v = open("")) {
            Scene s = scene(v);
            Panel3D p = s.createPanel();
            p.getElement().setInnerHTML("<div class='card' id='c' style='width:100px'></div>");
            assertSame(s, p.getScene());
            draw(v);
            assertEquals("s", hit(v, 200, 150), "場面に足すまで写らない");
            Mesh box = s.createMesh(s.createBoxGeometry(0.1, 0.1, 0.1), s.createMaterial());
            box.setPosition(1, 0, 0);
            box.add(p);
            p.setPosition(0, 0.5, 0);
            s.add(box);
            draw(v);
            assertEquals("c", hit(v, 300, 100));
            assertEquals("s", hit(v, 300, 45));
            p.setPixelsPerUnit(50);
            draw(v);
            assertEquals("c", hit(v, 300, 5), "1 px が 2 画素になる");
            assertEquals(50, p.getPixelsPerUnit());
            assertThrows(IllegalArgumentException.class, () -> p.setPixelsPerUnit(0));
            HtmlNode e = (HtmlNode) p.getElement();
            p.dispose();
            assertTrue(p.isDisposed());
            assertNull(e.parent(), "捨てると要素も外れる");
            draw(v);
            assertEquals("s", hit(v, 300, 100));
        }
    }

    /** 止まった場面は描かない（板があっても、起きたフレームの確保は板の大きさに依らない）。 */
    @Test
    void aStillPanelIsNotRedrawn() {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        try (StandaloneHost v = open("<ui-panel-3d><div class='card' style='width:390px;height:290px'>text</div></ui-panel-3d>")) {
            scene(v);
            for (int i = 0; i < 3000; i++) draw(v);
            long t0 = mx.getThreadAllocatedBytes(id);
            for (int i = 0; i < 100; i++) {
                now += 16;
                assertFalse(v.frame(now, canvas, false), "止まった場面は描かない");
            }
            long still = (mx.getThreadAllocatedBytes(id) - t0) / 100;
            assertTrue(still < 1500, "止まったフレーム " + still + " B");
        }
    }

    @Test
    void removingTheElementDisposesThePanel() {
        try (StandaloneHost v = open("<ui-panel-3d id='p'><div class='card' id='c'></div></ui-panel-3d>")) {
            Scene s = scene(v);
            Panel3D p = (Panel3D) s.getObjectByName("p");
            assertSame(v.ui().findNode("p"), p.getElement());
            assertThrows(IllegalStateException.class, p::dispose, "文書の要素の寿命は文書が決める");
            Panel3D q = s.createPanel();
            s.add(q);
            draw(v);
            p.getElement().remove();
            q.getElement().remove();
            draw(v);
            assertTrue(p.isDisposed());
            assertTrue(q.isDisposed());
            assertEquals("s", hit(v, 200, 150));
            assertEquals(List.of(), new ArrayList<>(s.getChildren()).stream().filter(o -> o instanceof Panel3D).toList());
        }
    }
}
