package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import io.github.bulixengine.core.l4_paint.gpu_renderer.RectStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * バックエンドの GPU 経路（図形を Property Tree で描く）と、図形を全て CPU が描く経路（{@code rectTrees = false}）を、同じ文書で比べる。
 * 画素が（誤差内で）一致すること、新経路が実際に使われること、描画回数の収支を確かめる。
 */
class RectTreesBackendTest {
    private static final long T0 = 10_000L;
    private static final long[] REJ = new long[5];

    private static final String MIXED = "<html><body style='margin:0;font:12px sans-serif'>"
            + "<div style='position:absolute;left:10px;top:10px;width:120px;height:60px;background:#3366cc;border-radius:8px'></div>"
            + "<div style='position:absolute;left:40px;top:30px;width:120px;height:60px;background:rgba(255,128,0,.6)'></div>"
            + "<div style='position:absolute;left:20px;top:80px;width:100px;height:40px;background:#228822;opacity:.5;border-radius:20px'>text</div>"
            + "<div style='position:absolute;left:150px;top:10px;width:60px;height:60px;background:#aa2222;border:3px solid #000;border-radius:10px'></div>"
            + "<div style='position:absolute;left:30px;top:130px;width:90px;height:30px;overflow:hidden;background:#ddd;border-radius:6px'>"
            + "<div style='width:200px;height:20px;background:#888'></div></div>"
            + "</body></html>";

    private static String showcase() throws Exception {
        return Files.readString(Path.of("core/src/testFixtures/resources/documents/demo-showcase.html"));
    }

    private static int[] render(String html, int w, int h, float dpr, boolean trees, long[] stats) {
        return render(html, w, h, dpr, trees, stats, RectStream.ALL_OPS);
    }

    /** 矩形の木に載せる図形の種類を {@code ops} に絞って描く（描画器ごとの設定。BX-245B）。 */
    private static int[] render(String html, int w, int h, float dpr, boolean trees, long[] stats, int ops) {
        // 比べるのは図形の種類ごとの GPU と CPU の描き方。層を保つと、ぼかしの層を縮めて持つ（決定 CM）分だけ CPU の経路（層を保たない）と
        // ずれるので保たない（保つ層の画素は GpuRetainedLayersTest・RealDocumentFramesTest が見る）
        try (GpuRenderBackend g = GpuBackends.gl(w, h, dpr).rectTrees(trees).rectOps(ops).retainLayers(false)) {
            SoftwareRendering.renderHtml(html, w, h, T0, g);
            if (stats != null) {
                stats[0] = 0; // 旧経路は撤去済み。CPU 経路との比較なので GPU の旧描画は常に 0
                stats[1] = g.rectTreeDrawCalls();
                stats[2] = g.rectTreeShapes();
                stats[3] = g.gpuShapeCount();
                if (trees) System.arraycopy(g.rectTreeRejects(), 0, REJ, 0, 5);
            }
            return g.pixmap().pixels().clone();
        }
    }

    private static void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    private static int maxDiff(int[] a, int[] b) {
        assertEquals(a.length, b.length);
        int max = 0;
        for (int i = 0; i < a.length; i++)
            for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
        return max;
    }

    @Test
    void mixedDocumentMatchesTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(MIXED, 240, 180, dpr, true, st);
            int[] off = render(MIXED, 240, 180, dpr, false, null);
            assertTrue(st[2] > 0, "新経路が使われる dpr=" + dpr);
            assertTrue(maxDiff(on, off) <= 2, "新経路と従来経路の差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    private static final String BORDERS = "<html><body style='margin:0;background:#eee'>"
            + "<div style='position:absolute;left:10px;top:10px;width:80px;height:50px;border:4px solid #c00'></div>"
            + "<div style='position:absolute;left:110px;top:10px;width:80px;height:50px;border:6px solid #06c;border-radius:14px'></div>"
            + "<div style='position:absolute;left:10px;top:80px;width:80px;height:50px;border-style:solid;border-width:2px 8px 5px 12px;"
            + "border-color:#c00 #0a0 #00c #cc0;background:#fff'></div>"
            + "<div style='position:absolute;left:110px;top:80px;width:80px;height:50px;border:5px solid rgba(0,0,0,.5);"
            + "border-radius:30px/12px;background:#9cf'></div>"
            + "<div style='position:absolute;left:10px;top:150px;width:6px;height:6px;border:5px solid #333;border-radius:50%'></div>"
            + "<div style='position:absolute;left:60px;top:150px;width:80px;height:20px;border:3px solid #333;opacity:.5;"
            + "border-radius:8px;background:#fc0'></div>"
            + "<div style='position:absolute;left:150px;top:150px;width:60px;height:20px;border-top:4px solid #f00;"
            + "border-bottom:4px solid #00f;border-radius:10px 0 10px 0'></div>"
            + "</body></html>";

    @Test
    void bordersMatchTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(BORDERS, 240, 190, dpr, true, st);
            int[] off = render(BORDERS, 240, 190, dpr, false, null);
            assertTrue(st[2] >= 7, "枠線が新経路に載る dpr=" + dpr + " (" + st[2] + ")");
            assertTrue(maxDiff(on, off) <= 2, "枠線の差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    private static final String CLIPPED = "<html><body style='margin:0;background:#fafafa'>"
            + "<div style='position:absolute;left:10px;top:10px;width:90px;height:60px;overflow:hidden;border-radius:16px;background:#ddd'>"
            + "<div style='position:absolute;left:-20px;top:-10px;width:80px;height:50px;background:#c33;border:3px solid #600'></div>"
            + "<div style='position:absolute;left:50px;top:30px;width:80px;height:50px;background:rgba(0,0,200,.6);border-radius:12px'></div>"
            + "</div>"
            + "<div style='position:absolute;left:120px;top:10px;width:90px;height:60px;overflow:hidden;border-radius:30px 5px'>"
            + "<div style='width:60px;height:60px;overflow:hidden;border-radius:20px'>"
            + "<div style='width:200px;height:200px;background:#393;border:4px solid #060'></div></div></div>"
            + "<div style='position:absolute;left:10px;top:90px;width:100px;height:40px;overflow:hidden;opacity:.7'>"
            + "<div style='width:150px;height:25px;margin-left:-30px;background:#a0a;border-radius:10px'></div></div>"
            + "</body></html>";

    @Test
    void clippedShapesMatchTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(CLIPPED, 240, 150, dpr, true, st);
            int[] off = render(CLIPPED, 240, 150, dpr, false, null);
            assertTrue(st[2] >= 5, "クリップつきも新経路に載る dpr=" + dpr + " (" + st[2] + ")");
            assertTrue(maxDiff(on, off) <= 2, "クリップつきの差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    private static final String GRADIENTS = "<html><body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:10px;top:10px;width:100px;height:50px;background:linear-gradient(90deg,#f00,#00f)'></div>"
            + "<div style='position:absolute;left:120px;top:10px;width:100px;height:50px;border-radius:14px;"
            + "background:linear-gradient(135deg,#ff0 0%,#0c0 40%,#06c 100%)'></div>"
            + "<div style='position:absolute;left:10px;top:70px;width:100px;height:50px;border-radius:25px;"
            + "background:radial-gradient(circle at 30% 30%,#fff,#369)'></div>"
            + "<div style='position:absolute;left:120px;top:70px;width:100px;height:50px;"
            + "background:conic-gradient(from 20deg,#f00,#ff0,#0f0,#0ff,#00f,#f0f,#f00)'></div>"
            + "<div style='position:absolute;left:10px;top:130px;width:100px;height:20px;opacity:.6;"
            + "background:repeating-linear-gradient(45deg,#000 0 4px,#fff 4px 8px)'></div>"
            + "<div style='position:absolute;left:120px;top:130px;width:100px;height:20px;overflow:hidden;border-radius:8px;"
            + "background:linear-gradient(#fff,#aaa)'></div>"
            + "</body></html>";

    private static final String SHADOWS = "<html><body style='margin:0;background:#f4f4f4'>"
            + "<div style='position:absolute;left:20px;top:20px;width:80px;height:50px;background:#fff;box-shadow:0 4px 10px rgba(0,0,0,.4)'></div>"
            + "<div style='position:absolute;left:130px;top:20px;width:80px;height:50px;background:#fff;border-radius:14px;"
            + "box-shadow:3px 5px 8px 2px rgba(200,0,0,.5)'></div>"
            + "<div style='position:absolute;left:20px;top:100px;width:80px;height:50px;background:#fff;border-radius:10px;"
            + "box-shadow:inset 0 3px 8px rgba(0,0,0,.5)'></div>"
            + "<div style='position:absolute;left:130px;top:100px;width:80px;height:50px;background:#9cf;"
            + "box-shadow:0 0 12px #06c,inset 0 0 6px #fff'></div>"
            + "<div style='position:absolute;left:20px;top:170px;width:80px;height:20px;background:#fff;opacity:.7;"
            + "box-shadow:0 2px 6px rgba(0,0,0,.5)'></div>"
            + "</body></html>";

    @Test
    void gradientsMatchTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(GRADIENTS, 240, 160, dpr, true, st);
            int[] off = render(GRADIENTS, 240, 160, dpr, false, null);
            assertTrue(st[2] >= 5, "グラデーションが新経路に載る dpr=" + dpr + " (" + st[2] + ")");
            assertTrue(maxDiff(on, off) <= 2, "グラデーションの差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    @Test
    void shadowsMatchTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(SHADOWS, 240, 200, dpr, true, st);
            int[] off = render(SHADOWS, 240, 200, dpr, false, null);
            assertTrue(st[2] >= 6, "影が新経路に載る dpr=" + dpr + " (" + st[2] + ")");
            assertTrue(maxDiff(on, off) <= 2, "影の差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    private static final String DASHED = "<html><body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:10px;top:10px;width:90px;height:50px;border:3px dashed #c00'></div>"
            + "<div style='position:absolute;left:120px;top:10px;width:90px;height:50px;border:3px dotted #06c;border-radius:16px'></div>"
            + "<div style='position:absolute;left:10px;top:80px;width:90px;height:50px;border:5px dashed #090;border-radius:25px/12px'></div>"
            + "<div style='position:absolute;left:120px;top:80px;width:90px;height:50px;border:2px dashed #333;opacity:.6;background:#fe8'></div>"
            + "<div style='position:absolute;left:10px;top:150px;width:90px;height:30px;border-style:dashed;border-width:2px 6px 4px 8px;"
            + "border-color:#c00 #0a0 #00c #cc0;overflow:hidden;border-radius:6px'></div>"
            + "</body></html>";

    @Test
    void dashedBordersMatchTheCpuPath() {
        requireGl();
        for (float dpr : new float[]{1f, 2f}) {
            long[] st = new long[4];
            int[] on = render(DASHED, 240, 200, dpr, true, st);
            int[] off = render(DASHED, 240, 200, dpr, false, null);
            assertTrue(st[2] >= 5, "破線枠が新経路に載る dpr=" + dpr + " (" + st[2] + ")");
            assertTrue(maxDiff(on, off) <= 2, "破線枠の差 dpr=" + dpr + ": " + maxDiff(on, off));
        }
    }

    @Test
    void showcaseMatchesTheCpuPath() throws Exception {
        requireGl();
        String html = showcase();
        long[] on = new long[4], off = new long[4];
        int[] a = render(html, 900, 700, 1f, true, on);
        // 基準は図形を全部 CPU で描く版（図形の種類 0）。矩形の木を切ると、祖先の切り抜きの中のフィルターのグループも CPU の層に変わる
        // （覆い率の層を塗る口が無い。BX-322 ①）ので、比べたい図形の種類の外の差が混ざる
        int[] b = render(html, 900, 700, 1f, true, off, 0);
        System.out.println("RECT-TREES showcase: rects on trees=" + on[2] + ", draws legacy-path " + on[0] + " + tree " + on[1]
                + " (all-legacy draws " + off[0] + ", shapes " + off[3] + ", glyphs/images n/a), rejects[pose,grid,corner,cap]=" + java.util.Arrays.toString(REJ) + " clip=" + REJ[4] + ", maxDiff=" + maxDiff(a, b));
        for (int bit = 0; bit < 12; bit++) {
            int[] only = render(html, 900, 700, 1f, true, null, 1 << bit);
            int w = 0, n = 0;
            for (int i = 0; i < only.length; i++) {
                int dm = 0;
                for (int sh = 0; sh < 32; sh += 8) dm = Math.max(dm, Math.abs(((only[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
                if (dm > 2) n++;
                w = Math.max(w, dm);
            }
            System.out.println("RECT-TREES op" + bit + " only: worst " + w + ", pixels>2 " + n);
            // 残りは CPU が描く。GPU と CPU の層を重ねるたびの 8 bit の丸めで、影のぼかしなどで少数の画素が 3〜4 になりうる（全種類のときの上限と同じ）。
            // BX-302 で CPU のぼかし（σ ≥ 12 は縮めた格子）と勾配の表が倍精度の基準から最大 3 ずれてよくなり、勾配だけを GPU にしたとき 151 → 219 画素
            assertTrue(w <= 4 && n <= 300, "図形の種類 " + bit + " だけを GPU にした差: worst " + w + ", pixels>2 " + n);
        }
        int worst = 0, wi = -1, bad = 0;
        for (int i = 0; i < a.length; i++) {
            int dmax = 0;
            for (int sh = 0; sh < 32; sh += 8) dmax = Math.max(dmax, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
            if (dmax > 2) bad++;
            if (dmax > worst) { worst = dmax; wi = i; }
        }
        System.out.println("RECT-TREES worst diff " + worst + " at (" + wi % 900 + "," + wi / 900 + ") trees=" + Integer.toHexString(a[wi])
                + " legacy=" + Integer.toHexString(b[wi]) + " pixels>2: " + bad);
        // 全種類を GPU にすると、CPU 描画との間で影のぼかし・層ごとの 8 bit の丸めが違い、約 0.1%（630,000 画素中 500 前後）の画素が 3〜4 になる
        assertTrue(worst <= 4 && bad <= 800, "全種類の差: worst " + worst + ", 2 超の画素 " + bad);
    }

    /** 定常状態のフレーム（同じ文書を描き直す）の CPU 時間と GPU への転送量を、CPU 経路と GPU 経路で比べて出す（診断。数値は環境による）。 */
    @Test
    @Tag("slow") // CPU・GPU の両経路で計 260 フレームを描く診断。
    void steadyFrameCostComparedWithTheCpuPath() throws Exception {
        requireGl();
        String html = showcase();
        double[] ms = new double[2];
        for (int mode = 0; mode < 2; mode++) {
            try (GpuRenderBackend g = GpuBackends.gl(900, 700).rectTrees(mode == 1)) {
                for (int i = 0; i < 30; i++) SoftwareRendering.renderHtml(html, 900, 700, T0, g);
                long t0 = System.nanoTime();
                int n = 100;
                for (int i = 0; i < n; i++) SoftwareRendering.renderHtml(html, 900, 700, T0, g);
                g.pixmap(); // GPU の仕事の完了まで含める
                ms[mode] = (System.nanoTime() - t0) / 1e6 / n;
            }
        }
        System.out.println("RECT-TREES frame: cpu " + String.format("%.2f", ms[0]) + " ms; gpu trees "
                + String.format("%.2f", ms[1]) + " ms (instance data is written in place by the persistent mapping)");
    }

    @Test
    void steadyFramesUploadNothingToTheTrees() {
        requireGl();
        try (GpuRenderBackend g = GpuBackends.gl(240, 180)) {
            SoftwareRendering.renderHtml(MIXED, 240, 180, T0, g);
            int[] first = g.pixmap().pixels().clone();
            long shapes = g.rectTreeShapes();
            SoftwareRendering.renderHtml(MIXED, 240, 180, T0, g);
            assertArrayEquals(first, g.pixmap().pixels());
            assertEquals(shapes * 2, g.rectTreeShapes(), "2 回目も同じ数を受け付ける");
        }
    }

    /**
     * BX-241: 矩形の木の切り替えは描画器ごとの設定（以前はプロセス共有の {@code GL_RECT_TREES}）。切った描画器と既定の描画器を同時に持って
     * 交互に描いても、互いに漏れない。切った側は図形を全て CPU の画素へ描き、絵は既定の側と小さな差の内で同じ。
     */
    @Test
    void rectTreesSettingBelongsToTheBackend() {
        requireGl();
        try (GpuRenderBackend trees = GpuBackends.gl(240, 180);
             GpuRenderBackend cpuOnly = GpuBackends.gl(240, 180).rectTrees(false)) {
            for (int i = 0; i < 2; i++) {
                SoftwareRendering.renderHtml(MIXED, 240, 180, T0, trees);
                SoftwareRendering.renderHtml(MIXED, 240, 180, T0, cpuOnly);
                int[] a = trees.pixmap().pixels().clone(), b = cpuOnly.pixmap().pixels().clone();
                assertTrue(maxDiff(a, b) <= 2, "矩形の木の有無で絵が変わった: " + maxDiff(a, b));
            }
            assertTrue(trees.rectTreeShapes() > 0, "既定の描画器は矩形の木で描く");
            assertEquals(0, cpuOnly.rectTreeShapes(), "切った描画器は矩形の木を持たない");
            // 切り直すと矩形の木を開き直す（最初のフレームの前に呼ぶ設定だが、作り直しても壊れない）
            cpuOnly.rectTrees(true);
            SoftwareRendering.renderHtml(MIXED, 240, 180, T0, cpuOnly);
            assertTrue(cpuOnly.rectTreeShapes() > 0, "入れ直した描画器は矩形の木で描く");
            assertTrue(maxDiff(trees.pixmap().pixels(), cpuOnly.pixmap().pixels()) <= 2);
        }
    }
}
