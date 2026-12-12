package com.nishiyu.enderframelib.core.paint.gpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * M9-2H の番人の手順（GL の {@code GlWorkLayerExtentTest} と Vulkan の {@code VkWorkLayerExtentTest}〔{@code :core-vulkan}〕が共に使う）:
 * 作業用の層の物理寸法を刻みで切り上げ、使う範囲を API の原点の側に置いても、使う範囲どおりに確保した層（刻み 1。修正前の形）と画素が一致する
 * （UV・上下反転・鋏・消す範囲・フィルターの縁を使う範囲に合わせた）。予算で GPU の層を断ったグループは CPU の層で描き、GPU の層で描いた絵と
 * ぼかしの近似の差の内で同じになる。
 */
public final class WorkLayerExtentCheck {
    private WorkLayerExtentCheck() { }

    public static final int W = 400, H = 300, WHITE = 0xFFFFFFFF;

    /** 描画器を作る口（作業用の層の刻み・予算）と、その会計（{@link GpuRenderBackend#workLayerStats}）を読む口。 */
    public interface Maker {
        RenderBackend make(int grain, long budget);

        long[] stats(RenderBackend backend);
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

    /**
     * CPU へ切り替える比べの文書: 大きなぼかしを画面の上の縁から離す（CPU の縮めたぼかしは画面の縁の行で薄れる。M9-2H とは別の既知の穴で、
     * CPU だけの描画器でも同じ）。
     */
    public static final String AWAY_FROM_EDGES = EFFECTS.replace("left:140px;top:4px;width:101px;height:67px",
            "left:150px;top:64px;width:101px;height:47px");

    /** 幅を 120〜151px へ 1px ずつ広げ、3px ずつ戻すぼかしの保つ層（計画書 §4.5 の負荷）。 */
    public static final String SWEEP = "<html><body style='margin:0;background:#fff'><div id=b style='margin:20px;height:110px;width:120px;"
            + "background:#36c;filter:blur(3px);will-change:transform'></div></body></html>";

    /** 刻みで切り上げた層と使う範囲どおりの層で、効果の全種（縮小ぼかし・影の縁・切り抜き・混合・背景のフィルター・マスク・まとめた兄弟）が同じ画素。 */
    public static void roundedUpLayersMatchExactLayers(Maker maker) {
        Pixmap exact = frames(maker, 1, GpuWorkLayers.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        Pixmap rounded = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuWorkLayers.DEFAULT_BUDGET, EFFECTS, once(), null).get(0);
        int[] d = diff(rounded, exact, 1);
        assertEquals(0, d[0], "刻みで切り上げた層と使う範囲どおりの層の差（最大 " + d[1] + "）");
    }

    /** 幅の掃引（往復）の全フレームで、刻みで切り上げた層が使う範囲どおりの層と同じ画素（端の画素を含む）。 */
    public static void aWidthSweepMatchesExactLayers(Maker maker) {
        List<Pixmap> exact = frames(maker, 1, GpuWorkLayers.DEFAULT_BUDGET, SWEEP, widthSweep(), null);
        List<Pixmap> rounded = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuWorkLayers.DEFAULT_BUDGET, SWEEP, widthSweep(), null);
        for (int i = 0; i < exact.size(); i++) {
            int[] d = diff(rounded.get(i), exact.get(i), 1);
            assertEquals(0, d[0], "フレーム " + i + " の差（最大 " + d[1] + "）");
        }
    }

    /**
     * 予算が足りないとグループを開く前に断り、CPU の層で描く。絵は GPU の層で描いたものとぼかしの近似の差の内で同じ（効果を落とさない）。
     * 保つ層が層割りを諦めて走査をやり直しても、捨てた走査の図形と CPU の画素を重ねない。
     */
    public static void aRefusedGroupFallsBackToTheCpu(Maker maker) {
        Pixmap gpu = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, GpuWorkLayers.DEFAULT_BUDGET, AWAY_FROM_EDGES, once(), null).get(0);
        long[] stats = new long[1];
        Pixmap cpu = frames(maker, GpuWorkLayers.DEFAULT_GRAIN, 4L * W * H, AWAY_FROM_EDGES, once(), s -> stats[0] = s[7]).get(0);
        assertTrue(stats[0] > 0, "予算で断った");
        // CPU と GPU のぼかしの近似の差（最大 8）の内。捨てた走査の図形・CPU の画素を 2 度重ねると 50 を超える（M9-2H で直した）
        int[] d = diff(cpu, gpu, 10);
        assertEquals(0, d[0], "CPU の層へ切り替えた絵の差（最大 " + d[1] + "）");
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

    /** {@code html} を描き、{@code steps} の各手（null は手なし）の後のフレームの画素を集める。{@code stats} は閉じる前の会計を受け取る。 */
    private static List<Pixmap> frames(Maker maker, int grain, long budget, String html, List<Consumer<StandaloneHost>> steps,
            Consumer<long[]> stats) {
        List<Pixmap> out = new ArrayList<>();
        RenderBackend g = maker.make(grain, budget);
        try (g; StandaloneHost h = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (Consumer<StandaloneHost> step : steps) {
                if (step != null) step.accept(h);
                h.frame(t += 16, g, true);
                Pixmap c = new Pixmap(W, H);
                System.arraycopy(g.pixmap().pixels(), 0, c.pixels(), 0, W * H);
                out.add(c);
            }
            if (stats != null) stats.accept(maker.stats(g));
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
