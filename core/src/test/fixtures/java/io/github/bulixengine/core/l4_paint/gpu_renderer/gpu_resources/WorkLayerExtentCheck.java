package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * BX-313H の番人の手順（{@code RetainedLayersContract} から呼ぶ。使う範囲は、OpenGL は下の縁、Vulkan は上の縁に置く）:
 * 作業用の層の物理寸法を刻みで切り上げ、使う範囲を API の原点の側に置いても、使う範囲どおりに確保した層（刻み 1。修正前の形）と画素が一致する
 * （UV・上下反転・鋏・消す範囲・フィルターの縁を使う範囲に合わせた）。予算をどの値にしても同じ画素で、開けないグループは CPU の層で描き、
 * GPU の層で描いた絵とぼかしの近似の差の内で同じになる。
 */
public final class WorkLayerExtentCheck {
    private WorkLayerExtentCheck() { }

    public static final int W = 400, H = 300;
    private static final int WHITE = 0xFFFFFFFF;

    /** 描画器を作る口（作業用の層の刻み・予算）。 */
    private interface Maker {
        GpuRenderBackend make(int grain, long budget);
    }

    private static Maker maker(GpuUnderTest gpu) {
        return (grain, budget) -> gpu.open(W, H, 1f).clearColor(WHITE).workLayerGrain(grain).workLayerBudget(budget);
    }

    /** 効果を保つ層（{@code will-change}）の中に置いて、作業用の層の使う範囲を主の描画先と違う半端な大きさにする文書。 */
    public static final String EFFECTS = "<html><body style='margin:0;background:linear-gradient(90deg,#fe8,#8cf)'>"
            + "<div style='position:absolute;left:3px;top:5px;width:117px;height:61px;background:#36c;filter:blur(2px);will-change:transform'></div>"
            + "<div style='position:absolute;left:140px;top:4px;width:101px;height:67px;background:#c36;filter:blur(18px);will-change:transform'></div>"
            + "<div style='position:absolute;left:270px;top:10px;width:93px;height:57px;background:#3a3;filter:drop-shadow(9px 7px 3px #024);"
            + "will-change:transform'></div>"
            + "<div style='position:absolute;left:6px;top:95px;width:131px;height:83px;background:#f80;clip-path:circle(45%);opacity:.7;"
            + "will-change:transform'></div>"
            + "<div style='position:absolute;left:150px;top:92px;width:121px;height:79px;background:#0aa;will-change:transform;isolation:isolate'>"
            + "<div style='margin:9px;width:70px;height:40px;background:#f0f;mix-blend-mode:multiply'></div></div>"
            + "<div style='position:absolute;left:290px;top:90px;width:97px;height:89px;background:repeating-linear-gradient(45deg,#000 0 6px,#fff 6px 12px);"
            + "will-change:transform'><div style='margin:12px;width:60px;height:50px;backdrop-filter:blur(3px) invert(1)'></div>"
            + "<div style='position:absolute;right:0;bottom:0;width:30px;height:20px;backdrop-filter:blur(5px)'></div></div>"
            + "<div style='position:absolute;left:10px;top:200px;width:139px;height:73px;background:#539;will-change:transform;"
            + "mask-image:linear-gradient(90deg,#000,transparent)'></div>"
            + "<div style='position:absolute;left:170px;top:205px;width:157px;height:71px;will-change:transform'>"
            + "<div style='display:inline-block;width:40px;height:40px;background:#e33;opacity:.5'></div>"
            + "<div style='display:inline-block;width:40px;height:40px;background:#3e3;opacity:.6;margin-left:6px'></div>"
            + "<div style='display:inline-block;width:40px;height:40px;background:#33e;opacity:.4;margin-left:6px'></div></div>"
            + "<div style='position:absolute;left:340px;top:200px;width:57px;height:95px;background:#000;filter:sepia(1) blur(1px) opacity(.8)'></div>"
            // 画面の縁を越える保つ層（右・左・下）
            + "<div style='position:absolute;left:372px;top:120px;width:90px;height:50px;background:#c0c;filter:blur(4px);will-change:transform'></div>"
            + "<div style='position:absolute;left:-30px;top:180px;width:60px;height:40px;background:#0c0;filter:drop-shadow(6px 5px 2px #222);"
            + "will-change:transform'></div>"
            + "<div style='position:absolute;left:220px;top:283px;width:70px;height:60px;background:#08f;filter:blur(30px);will-change:transform'></div>"
            + "</body></html>";

    /** 幅を 120〜151px へ 1px ずつ広げ、3px ずつ戻すぼかしの保つ層（計画書 §4.5 の負荷）。 */
    public static final String SWEEP = "<html><body style='margin:0;background:#fff'><div id=b style='margin:20px;height:110px;width:120px;"
            + "background:#36c;filter:blur(3px);will-change:transform'></div></body></html>";

    /** 刻みで切り上げた層と使う範囲どおりの層で、効果の全種（縮小ぼかし・影の縁・切り抜き・混合・背景のフィルター・マスク・まとめた兄弟）が同じ画素。 */
    public static void roundedUpLayersMatchExactLayers(GpuUnderTest gpu) {
        Maker maker = maker(gpu);
        Pixmap exact = frames(maker, 1, GpuLayerPool.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        Pixmap rounded = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        int[] d = diff(rounded, exact, 1);
        assertEquals(0, d[0], "刻みで切り上げた層と使う範囲どおりの層の差（最大 " + d[1] + "）");
    }

    /** 幅の掃引（往復）の全フレームで、刻みで切り上げた層が使う範囲どおりの層と同じ画素（端の画素を含む）。 */
    public static void aWidthSweepMatchesExactLayers(GpuUnderTest gpu) {
        Maker maker = maker(gpu);
        List<Pixmap> exact = frames(maker, 1, GpuLayerPool.DEFAULT_BUDGET, SWEEP, widthSweep(), null);
        List<Pixmap> rounded = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, SWEEP, widthSweep(), null);
        for (int i = 0; i < exact.size(); i++) {
            int[] d = diff(rounded.get(i), exact.get(i), 1);
            assertEquals(0, d[0], "フレーム " + i + " の差（最大 " + d[1] + "）");
        }
    }

    /**
     * 予算をどの値にしても画素は同じで、CPU では描かない（BX-403。以前は足りないとグループを断り、CPU の層で描いた: 遅く、ぼかしの近似も違った）。描き
     * 終えたら、作業用の層は予算まで返す。
     */
    public static void theBudgetNeverChangesThePicture(GpuUnderTest gpu) {
        Maker maker = maker(gpu);
        Pixmap plenty = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        for (long budget : new long[]{0, 4L * W * H, 16L * W * H}) {
            Pixmap tight = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, budget, EFFECTS, once(), g -> {
                long[] s = g.workLayerStats();
                assertTrue(s[7] > 0, "予算を超えて借りた");
                assertTrue(s[1] <= budget, "予算まで返した: " + s[1] + " > " + budget);
                assertEquals(0, g.cpuOverlayFlushCount(), "CPU では描かない");
            }).get(0);
            int[] d = diff(tight, plenty, 0);
            assertEquals(0, d[0], "予算 " + budget + " の絵の差（最大 " + d[1] + "）");
        }
    }

    /**
     * 開けないグループ（ここでは層の深さの上限を 0 枚にする。ほかには、装置が層を作れないとき）は CPU の層で描く。絵は GPU の層で描いたものとぼかしの近似の差の内で同じ（効果を落とさ
     * ない）。保つ層が層割りを諦めて走査をやり直しても、捨てた走査の図形と CPU の画素を重ねない。大きなぼかしは画面の上の縁から 4px（BX-313G まで CPU の
     * 縮めたぼかしは縁の行で薄れたので、縁から離した文書で比べていた）。
     */
    public static void aRefusedGroupFallsBackToTheCpu(GpuUnderTest gpu) {
        Maker maker = maker(gpu);
        Pixmap onGpu = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        Maker shallow = (grain, budget) -> maker.make(grain, budget).maxLayerDepth(1);
        Pixmap onCpu = frames(shallow, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, EFFECTS, once(),
                g -> assertTrue(g.cpuOverlayFlushCount() > 0, "CPU の層で描いた")).get(0);
        // CPU と GPU のぼかしの近似の差（最大 8）の内。捨てた走査の図形・CPU の画素を 2 度重ねると 50 を超える（BX-313H で直した）
        int[] d = diff(onCpu, onGpu, 10);
        assertEquals(0, d[0], "CPU の層へ切り替えた絵の差（最大 " + d[1] + "）");
    }

    /** 画面の縁の近くの黒い箱（左・上・幅・高さ。左の縁から 2px・上の縁から 4px・右の縁から 3px）。 */
    private static final int[][] EDGE_BOXES = {{2, 110, 50, 60}, {150, 4, 100, 60}, {W - 63, 150, 60, 70}};

    /**
     * 画面の縁の近くの箱の大きなぼかし（縮めた格子で描く）が、縁の行・列まで箱のガウスの覆い率に従う（BX-313G。CPU の {@code Blur} と同じ規則:
     * 格子の外は端の画素。以前は縮めた格子の端の升〈中身と透明の混ざった平均〉を外へ繰り返し、左の縁から 2px の箱の σ=30 で縁が約 45 濃かった）。
     * 白地に黒い箱を別々のグループで重ねるので、期待の濃さは {@code 255 × (1 − Π(1 − 覆い率))}。
     */
    public static void aBlurNearTheScreenEdgesFollowsTheGaussian(GpuUnderTest gpu) {
        Maker maker = maker(gpu);
        for (int sigma : new int[]{16, 30, 60}) {
            StringBuilder html = new StringBuilder("<html><body style='margin:0;background:#fff'>");
            for (int[] b : EDGE_BOXES) {
                html.append("<div style='position:absolute;left:").append(b[0]).append("px;top:").append(b[1]).append("px;width:").append(b[2])
                        .append("px;height:").append(b[3]).append("px;background:#000;filter:blur(").append(sigma).append("px)'></div>");
            }
            Pixmap got = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuLayerPool.DEFAULT_BUDGET, html.append("</body></html>").toString(), once(), null).get(0);
            double worst = 0;
            int wx = 0, wy = 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    double clear = 1;
                    for (int[] b : EDGE_BOXES) {
                        clear *= 1 - (phi((b[0] + b[2] - x - .5) / sigma) - phi((b[0] - x - .5) / sigma))
                                * (phi((b[1] + b[3] - y - .5) / sigma) - phi((b[1] - y - .5) / sigma));
                    }
                    double d = Math.abs(255 - (got.pixels()[y * W + x] & 0xFF) - 255 * (1 - clear));
                    if (d > worst) {
                        worst = d;
                        wx = x;
                        wy = y;
                    }
                }
            }
            System.out.println("blur の縁 σ=" + sigma + ": ガウスとの最大の差 " + String.format("%.1f", worst) + " (" + wx + "," + wy + ")");
            assertTrue(worst <= 10, "σ=" + sigma + " のガウスとの差 " + worst + " (" + wx + "," + wy + ")");
        }
    }

    /** 標準正規分布の累積分布（Abramowitz–Stegun 7.1.26。誤差 1.5e-7）。 */
    private static double phi(double z) {
        double x = Math.abs(z) / Math.sqrt(2), t = 1 / (1 + 0.3275911 * x);
        double erf = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-x * x);
        return 0.5 * (1 + (z >= 0 ? erf : -erf));
    }

    private static List<Consumer<StandaloneHost>> once() {
        List<Consumer<StandaloneHost>> steps = new ArrayList<>();
        steps.add(null);
        return steps;
    }

    private static List<Consumer<StandaloneHost>> widthSweep() {
        List<Consumer<StandaloneHost>> steps = new ArrayList<>();
        for (int w = 120; w <= 151; w++) steps.add(width(w));
        for (int w = 150; w >= 121; w -= 3) steps.add(width(w));
        return steps;
    }

    private static Consumer<StandaloneHost> width(int px) {
        return h -> {
            Element b = h.document().getElementById("b");
            b.setAttribute("style", b.getAttribute("style").replaceAll("width:\\d+px", "width:" + px + "px"));
        };
    }

    /** {@code html} を描き、{@code steps} の各手（null は手なし）の後のフレームの画素を集める。{@code last} は閉じる前の描画器を受け取る。 */
    private static List<Pixmap> frames(Maker maker, int grain, long budget, String html, List<Consumer<StandaloneHost>> steps,
            Consumer<GpuRenderBackend> last) {
        List<Pixmap> out = new ArrayList<>();
        GpuRenderBackend g = maker.make(grain, budget);
        try (g; StandaloneHost h = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (Consumer<StandaloneHost> step : steps) {
                if (step != null) step.accept(h);
                h.frame(t += 16, g, true);
                Pixmap c = new Pixmap(W, H);
                System.arraycopy(g.pixmap().pixels(), 0, c.pixels(), 0, W * H);
                out.add(c);
            }
            if (last != null) last.accept(g);
        }
        return out;
    }

    /** 各チャネルの差が {@code tol} を超える画素の数と最大の差。 */
    private static int[] diff(Pixmap a, Pixmap b, int tol) {
        int over = 0, max = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int p = a.get(x, y), q = b.get(x, y), m = 0;
                for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs(((p >>> s) & 0xFF) - ((q >>> s) & 0xFF)));
                max = Math.max(max, m);
                if (m > tol) over++;
            }
        }
        return new int[]{over, max};
    }
}
