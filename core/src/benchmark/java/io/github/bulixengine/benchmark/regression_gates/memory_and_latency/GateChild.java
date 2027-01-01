package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.MeasureEntry;
import io.github.bulixengine.benchmark.stage_profiling.PaintSampleCategories;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.live_view.V3HeapBreakdownMain;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.NoPaintRenderer;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

/** 子 JVM の入口: 場面 1 つを測り、結果を 1 行で出す（{@link MeasuredBuild} が読む）。 */
public final class GateChild {
    private static final int VIEWPORT_W = GateScenario.VIEWPORT_W, VIEWPORT_H = GateScenario.VIEWPORT_H;
    /** 保持ヒープの場面で進めるフレームの数と、画素つきの場面で描くフレームの数（16 ms ずつ時刻を進める）。 */
    private static final int HEAP_FRAMES = 100, PIXEL_FRAMES = 120;
    /** 基準の仕事の測り方（{@link ReferenceWork#medianMs}）: 暖機の回数と測る回数。 */
    private static final int REF_WARMUP = 80, REF_REPS = 41;
    private static final List<ZipFile> HELD_JARS = new ArrayList<>();

    private GateChild() { }

    /** 引数: {@code heap <文書> <場面>}・{@code heap-pixels …}・{@code heap-stages …}・{@code latency <文書> <場面> <inc|full> <暖機> <フレーム>}。 */
    public static void main(String[] args) throws Exception {
        MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（エンジンの本体は読まない。BX-241）
        String doc = args[1], scenario = args[2];
        switch (args[0]) {
            case "heap" -> printHeap(heap(doc, scenario));
            case "heap-pixels" -> printHeap(heapWithPixels(doc));
            case "heap-stages" -> {
                holdClasspathJars();
                printHeap(V3HeapBreakdownMain.engineStagesMb(doc, scenario));
            }
            case "latency" -> latency(doc, scenario, args[3].equals("full"), Integer.parseInt(args[4]), Integer.parseInt(args[5]));
            default -> throw new IllegalArgumentException("未知の測り方: " + Arrays.toString(args));
        }
    }

    private static void printHeap(double mb) { System.out.printf(Locale.ROOT, "HEAP mb=%.3f%n", mb); }

    /** 場面を進めた後に、文書とビューが持つヒープ（MB）。 */
    private static double heap(String doc, String scenario) throws IOException {
        holdClasspathJars();
        warmUp();
        long before = usedBytesAfterGc();
        StandaloneHost view = GateScenario.played(doc, scenario, HEAP_FRAMES, new NoPaintRenderer());
        double mb = heldSince(before);
        if (view.root() == null) throw new IllegalStateException("root null");
        view.close();
        return mb;
    }

    /** CPU の描画器（層を保つ）で時刻を進めて描いた後に、文書・ビュー・描画器が持つヒープ（MB）。 */
    private static double heapWithPixels(String doc) throws IOException {
        holdClasspathJars();
        warmUp();
        long before = usedBytesAfterGc();
        var renderer = new SoftwareRenderBackend(VIEWPORT_W, VIEWPORT_H, 1f);
        StandaloneHost view = new StandaloneHost(GateDocuments.html(doc), VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK);
        var clock = new Clock.Manual(5_000_000_000L);
        view.clock(clock);
        long now = 5000;
        for (int i = 0; i < PIXEL_FRAMES; i++) {
            clock.advanceMillis(16);
            view.frame(now += 16, renderer, true);
        }
        double mb = heldSince(before);
        if (view.root() == null) throw new IllegalStateException("root null");
        view.close();
        renderer.close();
        return mb;
    }

    /**
     * ヒープの基準を取る前に、エンジンの型と 1 度きりの表を読み込む。開いて閉じるビューは、このメソッドの中だけに置く（呼び手の局所変数に残すと、
     * 閉じたビューの残りが基準に入り、測る文書の分から引かれる。BX-382 まで約 0.14 MB 小さく出ていた）。
     */
    private static void warmUp() throws IOException {
        try (StandaloneHost warm = new StandaloneHost(GateDocuments.html("large-list-50"), VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK)) {
            warm.frame(1000, new NoPaintRenderer(), true);
        }
    }

    /** クラスパスの JAR を開いたままにする（GC が閉じたり開いたりして使用量が揺れないように）。 */
    private static void holdClasspathJars() {
        for (String e : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (!e.endsWith(".jar")) continue;
            try { HELD_JARS.add(new ZipFile(e)); } catch (IOException ignored) { /* 読めない JAR は無視 */ }
        }
    }

    private static long usedBytesAfterGc() {
        for (int i = 0; i < 4; i++) {
            System.gc();
            try { Thread.sleep(60); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }

    private static double heldSince(long before) { return Math.max(0.0, (usedBytesAfterGc() - before) / 1048576.0); }

    private static void latency(String doc, String scenario, boolean full, int warmup, int frames) throws IOException {
        // 基準の仕事は場面の前に、まだ何も持たない JVM で測る（場面の後だと、重い文書の残したヒープの形が基準を 1〜2 割ずらした。決定 T）。
        // エンジンの型も JDK の共有の呼び出し口も使わないので、場面の側の JIT の型の記録を汚さない
        double refMs = ReferenceWork.medianMs(REF_WARMUP, REF_REPS);
        System.gc();
        // 描画まで含めた 1 フレーム（BX-225。CPU の描画器で差分描画する。-Pgate.backend=gl は内訳を見るときだけ）
        RenderBackend renderer = "gl".equals(System.getProperty("gate.backend"))
                ? GpuBackends.gl(VIEWPORT_W, VIEWPORT_H, 1f) : new SoftwareRenderBackend(VIEWPORT_W, VIEWPORT_H, 1f);
        GateScenario running = new GateScenario(doc, scenario, renderer);
        double[] ms = new double[frames];
        // -Pgate.categories: 1 フレームの仕事の種類（走査・描き直す範囲・ラスタ・GPU の記録ほか）の標本の割合（BX-294。判定には使わない）
        PaintSampleCategories.Sampler sampler = Boolean.getBoolean("gate.categories") ? new PaintSampleCategories.Sampler(Thread.currentThread()) : null;
        for (int i = -warmup; i < frames; i++) {
            if (i == 0 && GateStages.WANTED) GateStages.start();
            if (sampler != null) sampler.sampling(i >= 0);
            long t0 = System.nanoTime();
            running.step(i, full);
            long t1 = System.nanoTime();
            if (sampler != null) sampler.sampling(false);
            if (i >= 0) ms[i] = (t1 - t0) / 1e6;
        }
        if (GateStages.WANTED) GateStages.stop();
        PaintSampleCategories categories = sampler == null ? null : sampler.stop();
        running.close();
        renderer.close();
        double mean = Arrays.stream(ms).sum() / frames;
        Arrays.sort(ms);
        System.out.printf(Locale.ROOT, "LATENCY scenario=%s:%s mode=%s meanMs=%.4f p50Ms=%.4f p99Ms=%.4f refMs=%.4f%n",
                doc, scenario, full ? "full" : "inc", mean, ms[frames / 2], ms[Math.min(frames - 1, (int) Math.ceil(frames * 0.99) - 1)], refMs);
        if (GateStages.WANTED) System.out.println(GateStages.line(doc + ":" + scenario, frames, mean));
        if (categories != null) System.out.print(categories.report(mean));
    }
}
