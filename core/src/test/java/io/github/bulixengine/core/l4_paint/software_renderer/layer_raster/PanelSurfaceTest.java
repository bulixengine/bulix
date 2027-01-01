package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import com.sun.management.ThreadMXBean;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelImage;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** BX-213J: 3D の板の絵 — 変わらない板は画素に触れず、変わった板は変わった範囲だけを描く。 */
class PanelSurfaceTest {
    private final SoftwareRenderBackend canvas = new SoftwareRenderBackend(400, 300);
    private double now;

    private static StandaloneHost open(int w, int h) {
        StandaloneHost v = new StandaloneHost("<html><body style='margin:0'><viewport-3d id='s' style='display:block;width:400px;height:300px'></viewport-3d></body></html>",
                400, 300, FontResolver.FALLBACK);
        Scene s = TestScenes.api(v).createScene();
        TestScenes.api(v).viewport("s").orElseThrow().setScene(s);
        Panel3D p = s.createPanel();
        p.getElement().setInnerHTML("<div id='c' style='width:" + w + "px;height:" + h + "px;background:#248'><div id='k' style='width:20px;height:10px;background:#fff'></div></div>");
        s.add(p);
        return v;
    }

    private void draw(StandaloneHost v) {
        now += 16;
        v.frame(now, canvas, false);
    }

    private static ViewportSnapshot world(RenderFrame f, StandaloneHost v) {
        return f.scene().scene3d().get(v.ui().findNode("s").nodeId());
    }

    @Test
    void anUnchangedPanelKeepsItsPixelsForAFixedCost() {
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        long[] cost = new long[2];
        for (int k = 0; k < 2; k++) {
            try (StandaloneHost v = open(k == 0 ? 60 : 380, k == 0 ? 40 : 280)) {
                for (int i = 0; i < 4; i++) draw(v);
                SceneWorlds worlds = canvas.raster().worlds;
                RenderFrame f = v.committedFrame();
                ViewportSnapshot view = world(f, v);
                PanelImage image = worlds.image(view.world().panel(view.world().panelNode(0)));
                long version = image.version(), t0 = 0;
                assertTrue(image.pixels().width() >= 60);
                for (int i = 0; i < 6000; i++) {
                    if (i == 5000) t0 = mx.getThreadAllocatedBytes(id);
                    worlds.begin(f);
                    worlds.panels(view, 400, 300);
                }
                cost[k] = (mx.getThreadAllocatedBytes(id) - t0) / 1000;
                assertSame(image, worlds.image(view.world().panel(view.world().panelNode(0))));
                assertEquals(version, image.version(), "変わらない板は描き直さない");
            }
        }
        System.out.println("SCENE3D still panel: " + Arrays.toString(cost) + " B/frame (60x40, 380x280)");
        assertTrue(cost[0] < 4_000, Arrays.toString(cost));
        assertTrue(Math.abs(cost[1] - cost[0]) < 200, "板の大きさに依らない: " + Arrays.toString(cost));
    }

    /** 毎フレーム確定する頁（3D のゲーム）で、板の入力欄にフォーカスがあるだけでは描き直さない。描くのは打ったときとキャレットの点滅だけ。 */
    @Test
    void aFocusedFieldInThePanelDoesNotRedrawItEveryFrame() {
        try (StandaloneHost v = open(200, 100)) {
            HtmlMarkup.replaceInner(((HtmlNode) v.ui().findNode("c")), "<input id='in' style='width:120px'>");
            for (int i = 0; i < 4; i++) draw(v);
            v.document().getElementById("in").focus();
            draw(v);
            ViewportSnapshot view = world(v.committedFrame(), v);
            PanelImage image = canvas.raster().worlds.image(view.world().panel(view.world().panelNode(0)));
            assertNotNull(v.committedFrame().inPanel(), "キャレットがある");
            long version = image.version();
            for (int i = 0; i < 10; i++) {
                now += 16;
                v.frame(now, canvas, true);
            }
            assertTrue(image.version() - version <= 1, "10 フレームで描き直した回数: " + (image.version() - version));
            version = image.version();
            v.charTyped('x');
            draw(v);
            assertTrue(image.version() > version, "打てば描く");
        }
    }

    @Test
    void aChangeInThePanelRedrawsItsRangeOnly() {
        try (StandaloneHost v = open(200, 100)) {
            for (int i = 0; i < 4; i++) draw(v);
            ViewportSnapshot view = world(v.committedFrame(), v);
            PanelImage image = canvas.raster().worlds.image(view.world().panel(view.world().panelNode(0)));
            long version = image.version();
            ((HtmlNode) v.ui().findNode("k")).setAttribute("style", "width:20px;height:10px;background:#f00");
            draw(v);
            assertEquals(version + 1, image.version());
            int scale = image.pixels().width() / 200;
            assertTrue(image.x1() - image.x0() <= 64 && image.y1() - image.y0() <= 64, // 描き直しの範囲はタイルに揃う
                    "変わった範囲 " + image.x0() + "," + image.y0() + "〜" + image.x1() + "," + image.y1());
            assertEquals(0xFFFF0000, image.pixels().getStraight(image.x0() + 2 * scale, image.y0() + 2 * scale));
        }
    }
}
