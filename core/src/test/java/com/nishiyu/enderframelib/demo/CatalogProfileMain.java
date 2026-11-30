package com.nishiyu.enderframelib.demo;

import com.nishiyu.enderframelib.common.StandaloneView;
import com.nishiyu.enderframelib.core.diag.PipelineStage;
import com.nishiyu.enderframelib.core.diag.StageProfiler;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.ProfilingRenderBackend;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * デモの {@link CatalogApp} を窓なしで回し、段ごとの時間を出す（計画書 §3.4 の M3b-4.27）。デモと同じ文書・{@link CatalogApp#wire}・
 * 1280×800・実書体で、時刻はビューの時計（{@link Clock.Manual}）で 1 フレーム 16 ms ずつ進める（毎秒のタイマーも同じ時計で回る）。
 *
 * <pre>
 * ./gradlew :core:catalogProfile -Pcatalog.args="scroll 600"            ポインタをカードの上に置いたままスクロール（毎秒の書き換えを含む）
 * ./gradlew :core:catalogProfile -Pcatalog.args="idle 600"              スクロールせず、毎秒の書き換えとホバーだけ
 * ./gradlew :core:catalogProfile -Pcatalog.args="open 8"                文書を開いて最初のフレームを描くまで（毎回新しいビュー）
 * ./gradlew :core:catalogProfile -Pcatalog.args="scroll 600 gl"         GL の描画器（見えない窓。デモの窓と同じ描画器）。既定は cpu
 * -Pcatalog.jfr=build/catalog.jfr で JFR も取る。-Pcatalog.notransition でカードの transition を外す。-Pcatalog.nopointer でポインタを置かない。
 * -Pcatalog.hovermove でポインタの位置を毎フレーム送り直す（スクロールで下を通るカードへホバーが移る。デモの窓はポインタが止まっていれば送らない）
 * </pre>
 */
public final class CatalogProfileMain {
    private CatalogProfileMain() { }

    static final int W = 1280, H = 800;
    /** 1 フレームの時間（60Hz）。 */
    static final long STEP_MS = 16;
    private static final boolean HOVER_MOVE = Boolean.getBoolean("catalog.hovermove");

    public static void main(String[] args) throws Exception {
        com.nishiyu.enderframelib.core.MeasureEntry.applyWorkerThreads(); // -Denderframe.threads（エンジンの本体は読まない。M3b-4.31）
        String scenario = args.length > 0 ? args[0] : "scroll";
        int frames = args.length > 1 ? Integer.parseInt(args[1]) : 600;
        boolean gl = args.length > 2 && args[2].equals("gl");
        String html = Files.readString(Path.of("core/demo/resources/catalog.html"), StandardCharsets.UTF_8);
        if (Boolean.getBoolean("catalog.notransition")) html = html.replace(" transition: transform .15s, box-shadow .15s;", "");
        StageProfiler.enable(true);
        if (scenario.equals("open")) {
            open(html, frames);
        } else {
            frames(html, scenario, frames, gl);
        }
    }

    private static void open(String html, int rounds) {
        double[] ms = new double[rounds];
        for (int i = 0; i < rounds; i++) {
            long t0 = System.nanoTime();
            StandaloneView view = new StandaloneView(html, W, H);
            CatalogApp.wire(view);
            try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f);
                 RenderBackend backend = new ProfilingRenderBackend(cpu)) {
                view.clock(new Clock.Manual(1_000_000_000L));
                if (i == rounds - 1) StageProfiler.reset();
                view.frame(1000, backend, true);
                ms[i] = (System.nanoTime() - t0) / 1e6;
            } finally {
                view.close();
            }
            System.out.printf(Locale.ROOT, "open round %d: %.1f ms%n", i, ms[i]);
        }
        System.out.println(StageProfiler.report());
        System.out.printf(Locale.ROOT, "CATALOG open first=%.1f ms median(rest)=%.1f ms%n", ms[0],
                rounds > 1 ? median(Arrays.copyOfRange(ms, 1, rounds)) : ms[0]);
    }

    private static void frames(String html, String scenario, int frames, boolean gl) {
        StandaloneView view = new StandaloneView(html, W, H);
        CatalogApp.wire(view);
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        view.clock(clock);
        try (RenderBackend raw = gl ? new com.nishiyu.enderframelib.core.paint.gl.LwjglGlRenderBackend(W, H, 1f) : new SoftwareRenderBackend(W, H, 1f);
             RenderBackend backend = new ProfilingRenderBackend(raw)) {
            String sid = backend.sessionId();
            view.frame(clock.millis(), backend, true);
            if (!Boolean.getBoolean("catalog.nopointer")) view.mouseMove(700, 300, sid); // カードの格子の上（ヘッダー・横の欄の外）
            int warm = Math.max(60, frames / 4);
            double[] ms = new double[frames];
            // フレームの種類ごと: 0 = 静か（補間もタイマーも無い）、1 = 補間が動いている、2 = 箱の木を作り直した
            double[][] byKind = new double[3][frames];
            int[] kinds = new int[3];
            int drawn = 0, rebuilt = 0, animating = 0;
            for (int i = -warm; i < frames; i++) {
                if (i == 0) StageProfiler.reset();
                long before = count(PipelineStage.BOX_TREE);
                if (scenario.equals("scroll")) {
                    // 端に着いたら先頭へ戻す（デモでホイールを回し続ける形）
                    if (!view.scroll(0, -1, sid)) view.scroll(0, 1_000_000, sid);
                }
                if (HOVER_MOVE) view.mouseMove(700, 300, sid);
                clock.advanceMillis(STEP_MS);
                long t0 = System.nanoTime();
                boolean d = view.frame(clock.millis(), backend, false);
                long t1 = System.nanoTime();
                if (i < 0) continue;
                ms[i] = (t1 - t0) / 1e6;
                if (d) drawn++;
                boolean rb = count(PipelineStage.BOX_TREE) > before;
                boolean an = view.ui().interactionState().animator().isRunning(clock.millis());
                if (rb) rebuilt++;
                if (an) animating++;
                int k = rb ? 2 : an ? 1 : 0;
                byKind[k][kinds[k]++] = ms[i];
            }
            double sum = 0;
            for (double v : ms) sum += v;
            double[] s = ms.clone();
            Arrays.sort(s);
            System.out.println(StageProfiler.report());
            System.out.printf(Locale.ROOT, "CATALOG %s frames=%d drawn=%d rebuilt=%d animating=%d mean=%.2f p50=%.2f p95=%.2f p99=%.2f max=%.2f ms%n",
                    scenario, frames, drawn, rebuilt, animating, sum / frames, s[frames / 2], s[(int) (frames * 0.95)],
                    s[Math.min(frames - 1, (int) Math.ceil(frames * 0.99) - 1)], s[frames - 1]);
            String[] names = {"quiet", "animating", "rebuilt"};
            for (int k = 0; k < 3; k++) {
                if (kinds[k] == 0) continue;
                double[] v = Arrays.copyOf(byKind[k], kinds[k]);
                double t = 0;
                for (double x : v) t += x;
                System.out.printf(Locale.ROOT, "  %-9s n=%d mean=%.2f median=%.2f ms%n", names[k], kinds[k], t / kinds[k], median(v));
            }
        } finally {
            view.close();
        }
    }

    private static long count(PipelineStage stage) {
        for (StageProfiler.StageStats s : StageProfiler.snapshot()) if (s.stage() == stage) return s.count();
        return 0;
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return s.length % 2 == 1 ? s[s.length / 2] : (s[s.length / 2 - 1] + s[s.length / 2]) / 2;
    }
}
