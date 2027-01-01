package io.github.bulixengine.test_support.renderer_checks.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.PixelDifference;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Viewport3D;

/**
 * BX-213J: 3D の板のフォームを斜めに置いて、ホバー・文字入力・IME・スクロール・カメラの移動・板の大きさの変化を続けて行い、
 * 1 つの GPU の描画器で描いた毎フレームの画素が、同じ操作を CPU の描画器で描いた画素とほぼ同じこと（板の絵を GPU へ送る範囲が足りなければ、
 * 前の絵が残って違う）。GL と Vulkan の試験が同じ列を使う。
 */
public final class ScenePanelCheck {
    public static final int W = 360, H = 280;
    private static final String DOC = "<html><head><style>body{margin:0;background:#fff}viewport-3d{display:block;width:360px;height:280px;background:#dde}"
            + ".card{width:220px;background:rgba(255,255,255,.8);border-radius:12px;padding:10px;font-size:16px}input{width:180px;height:26px}"
            + "button{width:80px;height:26px;background:#36c;color:#fff;border:0}button:hover{background:#c33}#o{height:50px;overflow:auto;background:#eef}</style></head><body>"
            + "<viewport-3d id='s'></viewport-3d></body></html>";
    private static final String CARD = "<div class='card' id='card'><input id='t' value='abc'><button id='b'>Go</button>"
            + "<div id='o'><p>one</p><p>two</p><p>three</p><p>four</p></div></div>";

    private ScenePanelCheck() { }

    private static final class Run {
        final StandaloneHost host = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK);
        final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
        final PerspectiveCamera camera;
        final Panel3D panel;
        double now = 10_000;

        Run() {
            host.clock(clock);
            Scene3D api = TestScenes.api(host);
            Scene s = api.createScene();
            Viewport3D v = api.viewport("s").orElseThrow();
            v.setScene(s);
            camera = s.createPerspectiveCamera(45, 0.1, 100);
            camera.setPosition(0, 0, 4);
            v.setCamera(camera);
            Mesh box = s.createMesh(s.createBoxGeometry(1, 1, 1), s.createMaterial().setColor(0x4488CC));
            box.setPosition(0, 0, -1);
            s.add(box);
            panel = s.createPanel();
            panel.setRotation(0, Math.toRadians(25), 0);
            panel.getElement().setInnerHTML(CARD);
            s.add(panel);
        }

        void frame(io.github.bulixengine.core.l4_paint.RenderBackend to) {
            now += 16;
            clock.advanceMillis(16);
            host.frame(now, to, false);
        }

        double[] at(String id) {
            var r = ((io.github.bulixengine.web.Element) host.ui().findNode(id)).getBoundingClientRect();
            return new double[]{r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2};
        }

        void step(int k) {
            switch (k) {
                case 2 -> { double[] p = at("b"); host.mouseMove(p[0], p[1]); }
                case 4 -> {
                    double[] p = at("t");
                    host.mouseMove(p[0], p[1]);
                    host.mouseButton(true, 0);
                    host.mouseButton(false, 0);
                }
                case 6 -> { host.charTyped('X'); host.charTyped('Y'); }
                case 8 -> { host.compositionStart(); host.compositionUpdate("\u304b\u306a", 2); }
                case 10 -> host.compositionEnd("\u4eee");
                case 12 -> { double[] p = at("o"); host.mouseMove(p[0], p[1]); host.scroll(0, -1); }
                case 24 -> camera.setPosition(0.5, 0.2, 3.2);
                case 26 -> host.ui().findNode("card").setAttribute("style", "width:260px");
                case 28 -> panel.setVisible(false);
                case 30 -> panel.setVisible(true);
                default -> { }
            }
        }
    }

    /** {@code gpu} に続けて描き、毎フレームを CPU の描画器の画素と比べる。 */
    public static void everyFrameOfAForm(GpuRenderBackend gpu) {
        Run a = new Run(), b = new Run();
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H);
        try (a.host; b.host) {
            int worst = 0;
            int[] before = null;
            for (int k = 0; k < 34; k++) {
                a.step(k);
                b.step(k);
                a.frame(gpu);
                b.frame(cpu);
                Pixmap got = gpu.pixmap(), want = cpu.pixmap();
                int far = 0;
                for (int i = 0; i < want.pixels().length; i++) if (PixelDifference.channel(got.pixels()[i], want.pixels()[i]) > 24) far++;
                worst = Math.max(worst, far);
                assertTrue(far < W * H * 0.004, "操作 " + k + " の後の画素が CPU と違う: " + far);
                if (k == 2 || k == 6 || k == 8 || k == 24 || k == 26 || k == 28 || k == 30) {
                    assertNotEquals(0, changed(before, want.pixels()), "操作 " + k + " は絵を変える");
                }
                before = want.pixels().clone();
            }
            assertEquals("abcXY\u4eee".length(), a.host.ui().findNode("t").getAttribute("value").length());
            assertEquals(b.host.ui().findNode("t").getAttribute("value"), a.host.ui().findNode("t").getAttribute("value"));
            System.out.println("[scene panel] worst pixels differing by >24: " + worst + " of " + W * H);
        }
    }

    private static int changed(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < b.length; i++) if (a[i] != b[i]) n++;
        return n;
    }
}
