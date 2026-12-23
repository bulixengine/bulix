package io.github.bulixengine.core.paint.gpu;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.text.model.FontResolver;

/**
 * P6c: 3D の板（{@code <ui-panel-3d>}）のフォームを斜めに置いて、ホバー・文字入力・IME・スクロール・カメラの移動・板の大きさの変化を続けて行い、
 * 1 つの GPU の描画器で描いた毎フレームの画素が、同じ操作を CPU の描画器で描いた画素とほぼ同じこと（板の絵を GPU へ送る範囲が足りなければ、
 * 前の絵が残って違う）。GL と Vulkan の試験が同じ列を使う。
 */
public final class ScenePanelCheck {
    public static final int W = 360, H = 280;
    private static final String DOC = "<html><head><style>body{margin:0;background:#fff}scene-3d{display:block;width:360px;height:280px;background:#dde}"
            + ".card{width:220px;background:rgba(255,255,255,.8);border-radius:12px;padding:10px;font-size:16px}input{width:180px;height:26px}"
            + "button{width:80px;height:26px;background:#36c;color:#fff;border:0}button:hover{background:#c33}#o{height:50px;overflow:auto;background:#eef}</style></head><body>"
            + "<scene-3d id='s'><camera-3d id='c' position='0 0 4' fov='45'></camera-3d><mesh-3d geometry='box' position='0 0 -1' color='#4488cc'></mesh-3d>"
            + "<ui-panel-3d id='p' rotation='0 25 0'><div class='card' id='card'><input id='t' value='abc'><button id='b'>Go</button>"
            + "<div id='o'><p>one</p><p>two</p><p>three</p><p>four</p></div></div></ui-panel-3d></scene-3d></body></html>";

    private ScenePanelCheck() { }

    private static final class Run {
        final StandaloneHost host = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK);
        final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
        double now = 10_000;

        Run() { host.clock(clock); }

        void frame(io.github.bulixengine.core.paint.RenderBackend to) {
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
                case 24 -> host.ui().findNode("c").setAttribute("position", "0.5 0.2 3.2");
                case 26 -> host.ui().findNode("card").setAttribute("style", "width:260px");
                case 28 -> host.ui().findNode("p").setAttribute("hidden", "");
                case 30 -> host.ui().findNode("p").removeAttribute("hidden");
                default -> { }
            }
        }
    }

    /** {@code gpu} に続けて描き、毎フレームを CPU の描画器の画素と比べる。 */
    public static void run(GpuRenderBackend gpu) {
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
                for (int i = 0; i < want.pixels().length; i++) if (Scene3DSamples.maxDiff(got.pixels()[i], want.pixels()[i]) > 24) far++;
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
