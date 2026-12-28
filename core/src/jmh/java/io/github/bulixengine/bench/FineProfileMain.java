package io.github.bulixengine.bench;
import io.github.bulixengine.common.view.InvalidationLevel;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuBackends;

import io.github.bulixengine.common.host.TestItems;
import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.PaintSampleCategories;
import io.github.bulixengine.core.diag.StageProfiler;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.common.view.TestItem;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.text.model.FontResolver;

import java.util.Arrays;
import java.util.List;

/**
 * 実フレームの経路（{@link StandaloneHost#frame}）を、シナリオ別に回して、フレーム全体の分布・段別の時間・確保量を出す。
 *
 * <pre>
 * ./gradlew :core:profile -Pprofile.main=io.github.bulixengine.bench.FineProfileMain \
 *     -Pprofile.args="&lt;scenario&gt; &lt;doc&gt; &lt;frames&gt; &lt;null|cpu|gl&gt;" [-Pprofile.jfr=out.jfr]
 * </pre>
 * シナリオ: idle / hover / scroll / text / style（1 要素の style 属性）/ inherited（body の継承プロパティ）/ inheriteduniq（同。毎フレーム新しい値）/
 * child（子の挿入と削除）/ relayout（全体の再レイアウト要求）/ resize / open（文書を開く: 解析 + 初回フレーム）/ cold（open の、JVM で最初の 1 回だけ）。
 * バックエンド: {@code null} は描画しない（パイプラインだけ）、{@code cpu} は CPU ラスタまで含める、
 * {@code gl} は GL の GPU バックエンド（Vulkan は Java 25 の {@code :core-vulkan} にあり、この Java 21 の計測からは外した。M6c ⑤）。
 * 内訳の口（M3d-10。どれも判定には使わない）: {@code -Dprofile.size=1152x768@2}（ビューの大きさと倍率。MOD の面）・
 * {@code -Dprofile.gpuTime=true}（GL のタイマークエリで GPU の段を記録する）・{@code -Dprofile.categories=true}
 * （標本を仕事の種類に分ける {@link PaintSampleCategories}）。
 */
public final class FineProfileMain {

    /** 測るビューに渡す計測器（M6f-4C で計測器がビューごとになった。描画の段はビューが StandaloneHost#drawFrame で測るので、包みは記録しない）。 */
    static final StageProfiler PROFILER = new StageProfiler();
    private FineProfileMain() { }

    /**
     * {@code -Dprofile.font=<family>}（Gradle では {@code -Pprofile.font=Arial}）: OS の実書体で測る。文書の全要素へ同じ
     * {@code font-family} を強制し（{@link Workloads#withFont}。Chrome との比較は {@code CompareRunMain}・{@code chrome-trial.js} が同じ文書の本文を書き出して使う）、
     * 文字の測定と描画をアウトライン書体の経路に通す。指定が無ければ従来どおり {@link FontResolver#FALLBACK}（文字幅の表だけの簡易書体）。
     */
    private static final String FONT = System.getProperty("profile.font");
    private static final FontResolver FONTS = FONT == null ? FontResolver.FALLBACK : io.github.bulixengine.core.text.font.SystemFonts.system();

    /**
     * {@code -Dprofile.size=<幅>x<高さ>[@<倍率>]}（例 {@code 1152x768@2}。MOD のディスプレイブロックの面）: ビューの CSS の大きさと描画器の倍率。
     * 指定が無ければ {@link Workloads#VIEWPORT_W}×{@link Workloads#VIEWPORT_H}・倍率 1（M3d-10）。
     */
    private static final String SIZE = System.getProperty("profile.size", Workloads.VIEWPORT_W + "x" + Workloads.VIEWPORT_H);
    private static final int VW = Integer.parseInt(SIZE.split("[x@]")[0]);
    private static final int VH = Integer.parseInt(SIZE.split("[x@]")[1]);
    private static final float DPR = SIZE.contains("@") ? Float.parseFloat(SIZE.substring(SIZE.indexOf('@') + 1)) : 1f;

    /** 描かないバックエンド（パイプラインのコストだけを見る）。 */
    private static final class NullBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.paint.PreparedFrame frame) { }
        @Override public Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    private static long D_STAT(Class<?> c, String name) {
        try {
            return ((java.util.concurrent.atomic.LongAdder) c.getField(name).get(null)).sum();
        } catch (ReflectiveOperationException e) {
            return -1;
        }
    }

    /**
     * {@code -Dprofile.disable=DisplayListBuilder.STACKING_PATCH_ENABLED,PaintOrder.STICKY_IN_SCROLL_NODE}: テストだけが切り替える
     * static な近道の印（起動時のスイッチを持たないもの）を false にしてから走らせる。回帰ゲート（{@link CostGateMain}）が、
     * 近道を 1 つ切ると実文書の行が赤になることを確かめるために使う（エンジン側に起動時のスイッチを足さない。近道のスイッチ数のラチェット）。
     * クラス名は {@code io.github.bulixengine.core.} からの相対（{@code paint.DisplayListBuilder}）か、単純名なら {@code core.paint} の下。
     */
    static void applyDisabledFlags(String spec) {
        if (spec == null || spec.isBlank()) return;
        for (String entry : spec.split(",")) {
            String e = entry.trim();
            int dot = e.lastIndexOf('.');
            if (dot <= 0) throw new IllegalArgumentException("profile.disable の書式は Class.FIELD: " + e);
            String cls = e.substring(0, dot), field = e.substring(dot + 1);
            String fqn = cls.startsWith("com.") ? cls : cls.contains(".") ? "io.github.bulixengine.core." + cls
                    : "io.github.bulixengine.core.paint." + cls;
            try {
                java.lang.reflect.Field f = Class.forName(fqn).getDeclaredField(field);
                f.setAccessible(true);
                f.setBoolean(null, false);
                System.out.println("DISABLED " + fqn + "." + field);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalArgumentException("profile.disable: 切り替えられない印 " + e, ex);
            }
        }
    }

    public static void main(String[] args) {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（エンジンの本体は読まない。M3b-4.31）
        applyDisabledFlags(System.getProperty("profile.disable"));
        String scenario = args.length > 0 ? args[0] : "idle";
        String doc = args.length > 1 ? args[1] : Workloads.SHOWCASE;
        int frames = args.length > 2 ? Integer.parseInt(args[2]) : 2000;
        String backendName = args.length > 3 ? args[3] : "null";
        boolean cpu = backendName.equals("cpu");
        int warmup = Integer.getInteger("profile.warmup", scenario.equals("open") ? 300 : 600);
        String html = Workloads.html(doc);
        if (FONT != null) {
            html = Workloads.withFont(html, FONT);
            System.out.println("FONT " + FONT + " face=" + FONTS.resolve(FONT).getClass().getSimpleName());
        }
        System.out.println("THREADS workers=" + io.github.bulixengine.core.layout.LayoutTaskPool.workerCount());
        if (scenario.equals("cold")) {
            cold(html);
            return;
        }
        if ((scenario.equals("hover") || scenario.equals("scrollhover")) && Workloads.isList(doc)) html = html.replace("</style>", " li:hover { background: #eef; }</style>");

        try (RenderBackend raw = switch (backendName) {
            case "cpu" -> { var b = new SoftwareRenderBackend(VW, VH, DPR); yield FONT == null ? b : b.fonts(FONTS); }
            case "gl" -> { var b = io.github.bulixengine.core.paint.gpu.GpuBackends.gl(VW, VH, DPR); yield FONT == null ? b : b.fonts(FONTS); }
            default -> new NullBackend();
        }) {
            // 描画バックエンド呼び出し（CPU 側の描画・GL 送出・索引走査を含む）を PAINT 段として計るため包む。種別判定は raw で行う
            RenderBackend backend = new io.github.bulixengine.core.paint.ProfilingRenderBackend(raw, StageProfiler.OFF);
            // -Dprofile.gpuTime=true: GL のタイマークエリで GPU の時間を GPU の段へ記録する（数フレーム遅れて届く。M3d-10）
            if (Boolean.getBoolean("profile.gpuTime")) {
                boolean on = switch (raw) {
                    case io.github.bulixengine.core.paint.gpu.GpuRenderBackend g -> g.surface().enableGpuTiming();
                    default -> false;
                };
                System.out.println("GPUTIME " + (on ? "on" : "unsupported"));
            }
            StandaloneHost[] view = {newView(html)};
            long[] now = {1000};
            view[0].frame(now[0], backend, true);
            Target t = Target.find(view[0], doc);

            com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long tid = Thread.currentThread().getId();
            // -Dprofile.sample=true: 別スレッドから main のスタックを 50µs ごとに採って、上位を出す（JFR が短いフレームを取りこぼすため）
            final java.util.concurrent.atomic.AtomicBoolean sampling = new java.util.concurrent.atomic.AtomicBoolean(false);
            final java.util.Map<String, int[]> topHits = new java.util.concurrent.ConcurrentHashMap<>(), inclHits = new java.util.concurrent.ConcurrentHashMap<>();
            final int[] sampleTotal = {0};
            // -Dprofile.categories=true: 標本を仕事の種類（走査・描き直す範囲・ラスタ・GPU の記録・GPU の API・段）に分けて数える（M3d-10）
            final PaintSampleCategories categories = Boolean.getBoolean("profile.categories") ? new PaintSampleCategories() : null;
            Thread mainThread = Thread.currentThread();
            Thread sampler = null;
            if (Boolean.getBoolean("profile.sample") || categories != null) {
                sampler = new Thread(() -> {
                    while (!Thread.currentThread().isInterrupted()) {
                        if (sampling.get()) {
                            StackTraceElement[] st = mainThread.getStackTrace();
                            if (st.length > 0) {
                                if (categories != null) categories.add(st);
                                sampleTotal[0]++;
                                topHits.computeIfAbsent(st[0].getClassName() + "." + st[0].getMethodName(), k -> new int[1])[0]++;
                                java.util.Set<String> seen = new java.util.HashSet<>();
                                for (StackTraceElement e : st) {
                                    String k = e.getClassName() + "." + e.getMethodName();
                                    if (seen.add(k)) inclHits.computeIfAbsent(k, kk -> new int[1])[0]++;
                                }
                            }
                        }
                        PaintSampleCategories.pause50us(); // parkNanos は Windows で約 15 ms 寝る
                    }
                }, "sampler");
                sampler.setDaemon(true);
                sampler.start();
            }
            double[] ms = new double[frames];
            long allocTotal = 0;
            int rendered = 0;

            io.github.bulixengine.core.paint.gpu.GpuRenderBackend gpuBackend = switch (raw) {
                case io.github.bulixengine.core.paint.gpu.GpuRenderBackend g0 -> g0;
                default -> null;
            };
            long flushes0 = 0, draws0 = 0;
            for (int i = -warmup; i < frames; i++) {
                if (i == 0) {
                    if (gpuBackend != null) { // G0/G3: 計測区間（ウォームアップ後）の GPU 被覆率
                        io.github.bulixengine.core.paint.port.GpuCoverage.reset();
                        io.github.bulixengine.core.paint.port.GpuCoverage.enable(true);
                        flushes0 = gpuBackend.cpuOverlayFlushCount();
                        draws0 = gpuBackend.drawCallCount();
                    }
                    PROFILER.reset();
                    PROFILER.trackAllocations(Boolean.getBoolean("profile.stagealloc"));
                    PROFILER.enable(true);
                }
                long a0 = mx.getThreadAllocatedBytes(tid);
                long t0 = System.nanoTime();
                if (i >= 0) sampling.set(true);
                boolean drew = step(scenario, view, backend, t, now, i, i + warmup, html);
                sampling.set(false);
                long t1 = System.nanoTime();
                if (i >= 0) {
                    ms[i] = (t1 - t0) / 1e6;
                    allocTotal += mx.getThreadAllocatedBytes(tid) - a0;
                    if (drew) rendered++;
                }
            }
            if (sampler != null) {
                sampler.interrupt();
                try { sampler.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            if (sampler != null && Boolean.getBoolean("profile.sample")) {
                System.out.println("SAMPLES " + sampleTotal[0]);
                topHits.entrySet().stream().sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(16).forEach(e -> System.out.println("  TOP " + e.getValue()[0] + " " + e.getKey()));
                inclHits.entrySet().stream().filter(e -> e.getKey().contains("nishiyu")).sorted((a, b) -> b.getValue()[0] - a.getValue()[0]).limit(45).forEach(e -> System.out.println("  INC " + e.getValue()[0] + " " + e.getKey()));
            }
            PROFILER.enable(false);
            if (gpuBackend != null) {
                io.github.bulixengine.core.paint.port.GpuCoverage.enable(false);
                // GPU 被覆率 = 受理 ÷ 全図形。CPU 層へ落ちた図形は種別ヒストグラムで多い順に出す
                System.out.printf("GPUCOVERAGE %.4f accepted=%d declined=%d declinedByKind: %s%n",
                        io.github.bulixengine.core.paint.port.GpuCoverage.coverage(),
                        io.github.bulixengine.core.paint.port.GpuCoverage.totalAccepted(),
                        io.github.bulixengine.core.paint.port.GpuCoverage.totalDeclined(),
                        io.github.bulixengine.core.paint.port.GpuCoverage.declinedHistogram());
                System.out.printf("GPUFRAME backend=%s per-frame drawCalls=%.2f cpuOverlayFlushes=%.2f%n",
                        backendName, (gpuBackend.drawCallCount() - draws0) / (double) frames,
                        (gpuBackend.cpuOverlayFlushCount() - flushes0) / (double) frames);
            }

            double[] sorted = ms.clone();
            Arrays.sort(sorted);
            double sum = 0;
            for (double v : ms) sum += v;
            System.out.printf("RESULT scenario=%s doc=%s backend=%s frames=%d drawn=%d mean=%.4f p50=%.4f p95=%.4f p99=%.4f max=%.4f ms alloc=%.1f KB/frame%n",
                    scenario, doc, backendName, frames, rendered, sum / frames, sorted[frames / 2],
                    sorted[(int) (frames * 0.95)], sorted[(int) (frames * 0.99)], sorted[frames - 1], allocTotal / 1024.0 / frames);
            {
                // Chrome 側（bench.html の bench()）と同じ統計: 200 フレーム平均を 15 組取った中央値（GC・JIT の外れ値は組の平均に埋もれて除かれる）
                int n = 200, groups = Math.min(15, frames / n);
                if (groups >= 3) {
                    double[] g = new double[groups];
                    for (int k = 0; k < groups; k++) {
                        double s = 0;
                        for (int j = 0; j < n; j++) s += ms[k * n + j];
                        g[k] = s / n;
                    }
                    Arrays.sort(g);
                    System.out.printf("CHROMESTAT median-of-%d-batch-means(200)=%.4f min=%.4f max=%.4f ms%n", groups, g[groups / 2], g[0], g[groups - 1]);
                }
            }
            System.out.println("DOM elements=" + countElements(view[0].root()));
            // A1: 回帰ゲート（CostGateMain）が読む、時間に依らない量だけの行。確保量は main スレッドの 1 フレームあたり（バイト）、
            // ほかは経路の回数（ウォームアップ込みの累計。フレーム数が同じなら決定的）。項目を足すときは末尾へ（基準値ファイルは名前で引く）
            System.out.println("COST allocBytes=" + (allocTotal / frames)
                    + " drawn=" + rendered
                    + " elements=" + countElements(view[0].root())
                    + " items=" + TestItems.of(view[0].ui()).size());
            System.out.println("ITEMS " + TestItems.of(view[0].ui()).size());
            if (gpuBackend != null) System.out.println(backendName.toUpperCase() + " shapes=" + gpuBackend.rectTreeShapes() + " glyphs=" + gpuBackend.gpuGlyphCount() + " rejects(pose,grid,corner,capacity/opacity,clip)=" + java.util.Arrays.toString(gpuBackend.rectTreeRejects()) + " drawCalls=" + gpuBackend.rectTreeDrawCalls() + " changedWrites/frame=" + String.format("%.1f", gpuBackend.rectTreeChangedWrites() / (double) (frames + warmup)) + " per-frame frames=" + (frames + warmup));
            if (raw instanceof SoftwareRenderBackend sw) {
                try {
                    java.lang.reflect.Method f = SoftwareRenderBackend.class.getDeclaredMethod("fullFrames");
                    java.lang.reflect.Method u = SoftwareRenderBackend.class.getDeclaredMethod("untouchedPixels");
                    f.setAccessible(true); u.setAccessible(true);
                    System.out.println("DAMAGE partial=" + sw.partialFrames() + " full=" + f.invoke(sw) + " untouchedPixels=" + u.invoke(sw));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            System.out.print(PROFILER.report());
            double stageTotal = 0;
            for (StageProfiler.StageStats st : PROFILER.snapshot()) {
                // GPU 段は数フレーム遅れて届くタイマークエリで CPU フレーム時間と重複するため合算しない
                if (st.stage() != io.github.bulixengine.core.diag.PipelineStage.GPU) stageTotal += st.totalMs();
            }
            double meanMs = sum / frames;
            double accounted = stageTotal / frames;
            System.out.printf("ACCOUNTED stages=%.4f ms/frame frame=%.4f ms explained=%.1f%% unaccounted=%.4f ms%n",
                    accounted, meanMs, 100.0 * accounted / meanMs, meanMs - accounted);
            if (categories != null) System.out.print(categories.report(meanMs));
        }
    }

    /** この JVM で最初に文書を開いて 1 フレーム組むまでの、確保量と読み込んだクラスの数（{@link CostGateMain} の {@code cold} の行）。 */
    private static void cold(String html) {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        java.lang.management.ClassLoadingMXBean loading = java.lang.management.ManagementFactory.getClassLoadingMXBean();
        long tid = Thread.currentThread().getId();
        long classes = loading.getTotalLoadedClassCount(), bytes = mx.getThreadAllocatedBytes(tid);
        StandaloneHost view = newView(html);
        boolean drew = view.frame(1000, new NullBackend(), true);
        bytes = mx.getThreadAllocatedBytes(tid) - bytes;
        classes = loading.getTotalLoadedClassCount() - classes;
        System.out.println("COST allocBytes=" + bytes + " classes=" + classes + " drawn=" + (drew ? 1 : 0)
                + " elements=" + countElements(view.root()) + " items=" + TestItems.of(view.ui()).size());
    }

    private static int countElements(HtmlNode n) {
        int c = n instanceof HtmlElement ? 1 : 0;
        for (HtmlNode ch : n.children()) c += countElements(ch);
        return c;
    }

    private static StandaloneHost newView(String html) {
        StandaloneHost h = new StandaloneHost(html, VW, VH, FONTS);
        h.ui().useProfiler(PROFILER); // 計測器はビューごと（M6f-4C）。開き直すビューも同じ表へ
        return h;
    }

    /** 1 フレームぶんの変化を起こして、1 フレーム進める。描いたら true。 */
    private static boolean step(String scenario, StandaloneHost[] view, RenderBackend backend, Target t, long[] now, int i, int done,
                                String html) {
        StandaloneHost v = view[0];
        switch (scenario) {
            case "idle" -> { }
            case "hover" -> {
                v.ui().edits().hover(t.hoverNodes[i & 1]);
            }
            case "scrollhover" -> {
                // スクロールを 1 度起こして保持層を作らせたあと、画面外の項目の :hover を往復する（記録フレームの走査コスト）
                if (done == 0) v.mouseMove(t.scrollPoint[0], t.scrollPoint[1]);
                if (done == 1 || done == 2) v.scroll(0, -1); // 負が下方向（先頭では上へは動かない）
                if (done >= 3) v.ui().edits().hover(t.hoverNodes[i & 1]);
            }
            case "scroll" -> {
                if (done == 0) v.mouseMove(t.scrollPoint[0], t.scrollPoint[1]);
                v.scroll(0, (i & 1) == 0 ? 1 : -1);
            }
            case "textbtn" -> t.buttonText.setData((i & 1) == 0 ? "Buy now A" : "Buy now B");
            case "text" -> t.textTarget.setData((i & 1) == 0 ? "Row item A with text " + (i & 7) : "Row item B with text " + (i & 7));
            case "style" -> ((HtmlElement) t.styleTarget).setAttribute("style", (i & 1) == 0 ? "color:#112233" : "color:#223344");
            case "inherited" -> ((HtmlElement) t.bodyTarget).setAttribute("style", (i & 1) == 0 ? "color:#112233" : "color:#223344");
            // 継承する値が毎フレーム新しい値になる（color の遷移）。往復の inherited はスタイルの共有に当たるが、これは当たらない（K4d）
            case "inheriteduniq" -> ((HtmlElement) t.bodyTarget).setAttribute("style", String.format("color:#%06x", (i + 1000) * 7919 & 0xFFFFFF));
            case "fontsize" -> ((HtmlElement) t.bodyTarget).setAttribute("style", (i & 1) == 0 ? "font-size:16px" : "font-size:15px");
            case "child" -> {
                if ((i & 1) == 0) {
                    HtmlNode added = HtmlElement.create("li");
                    added.updateTextContent("inserted " + i);
                    t.parent.insertBefore(added, t.anchor);
                    t.added = added;
                } else if (t.added != null) {
                    t.parent.removeChild(t.added);
                    t.added = null;
                }
            }
            // 切り分け用: child と同じだが、挿入する行の高さを整数（20px + 下枠 1px）に固定する。後続の行の移動量が整数になり、
            // 平行移動の近道（整数の移動だけ許す）が効くかどうかで、child の place の原因が「小数の移動量」かを確かめる
            case "childfixed" -> {
                if ((i & 1) == 0) {
                    HtmlElement added = HtmlElement.create("li");
                    added.setAttribute("style", "height:20px;overflow:hidden");
                    added.updateTextContent("inserted " + i);
                    t.parent.insertBefore(added, t.anchor);
                    t.added = added;
                } else if (t.added != null) {
                    t.parent.removeChild(t.added);
                    t.added = null;
                }
            }
            case "relayout" -> v.ui().markInvalidation(InvalidationLevel.RELAYOUT);
            case "resize" -> v.ui().recomputeLayout(Workloads.VIEWPORT_W - (i & 1), Workloads.VIEWPORT_H);
            // 切り分け用: 幅を 2px ずつ変える。中央寄せの箱の移動量が 0.5px → 1px（整数）になり、表示項目の平行移動の再利用が効くかを確かめる
            case "resize2" -> v.ui().recomputeLayout(Workloads.VIEWPORT_W - 2 * (i & 1), Workloads.VIEWPORT_H);
            // ホストが実際に通る経路（StandaloneHost.resize → requestResize → flushInvalidation の resize 分岐）。
            // recomputeLayout の直呼びと違い、表示項目の厳密な平行移動（exactTranslation）が有効になる
            case "resizeframe" -> v.resize(Workloads.VIEWPORT_W - (i & 1), Workloads.VIEWPORT_H);
            // 旧: 厳密な平行移動つきの resize 分岐の再現。平行移動の再利用を削除した（C1m）ので recomputeLayout と同じ。costGate の行名のために残す
            case "resizeexact" -> v.ui().recomputeLayout(Workloads.VIEWPORT_W - (i & 1), Workloads.VIEWPORT_H);
            case "open" -> {
                view[0] = newView(html);
                return view[0].frame(now[0] += 16, backend, true);
            }
            default -> throw new IllegalArgumentException("未知のシナリオ: " + scenario);
        }
        return v.frame(now[0] += 16, backend, false);
    }

    /** シナリオが触る要素。 */
    private static final class Target {
        HtmlText textTarget, buttonText;
        HtmlNode styleTarget, bodyTarget, parent, anchor, added;
        double[][] hover = {{10, 10}, {20, 20}};
        double[] scrollPoint = {50, 50};
        io.github.bulixengine.core.dom.node.HtmlNode[] hoverNodes = {null, null};

        static Target find(StandaloneHost v, String doc) {
            Target t = new Target();
            boolean list = Workloads.isList(doc);
            HtmlNode row = list ? v.root().getNodeById("item-250") : null;
            if (list) {
                t.styleTarget = v.root().getNodeById("item-100");
                t.parent = row.parent();
                t.anchor = row;
                if (row.children().get(0) instanceof HtmlText tx) t.textTarget = tx;
            } else {
                HtmlNode button = firstOf(v.root(), "button");
                if (button == null) { // ボタンの無い文書（実文書の被覆率の測定用）: body の最初の子の要素で代える
                    HtmlNode bd = firstOf(v.root(), "body");
                    for (HtmlNode c : bd.children()) if (c.nodeType == io.github.bulixengine.core.dom.node.NodeType.ELEMENT) { button = c; break; }
                    if (button == null) button = bd;
                }
                t.styleTarget = button;
                t.parent = button.parent();
                t.anchor = button;
                HtmlNode body = firstOf(v.root(), "body");
                t.textTarget = firstTextUnder(body, false);
                t.buttonText = firstTextUnder(button, true);
            }
            t.bodyTarget = firstOf(v.root(), "body");
            if (list) {
                t.hoverNodes = new io.github.bulixengine.core.dom.node.HtmlNode[]{v.root().getNodeById("item-100"), v.root().getNodeById("item-101")};
            } else {
                HtmlNode b2 = secondOf(v.root(), "button");
                t.hoverNodes = new io.github.bulixengine.core.dom.node.HtmlNode[]{t.styleTarget, (b2 != null ? b2 : t.styleTarget)};
                if (b2 == null && doc.endsWith(".html")) {
                    // 実文書で button が 2 つ無いとき: class に btn を持つ要素を 2 つ使う（Chrome との比較は {@code BenchScenarios} の場面で行う）
                    java.util.List<HtmlNode> btns = new java.util.ArrayList<>();
                    collectBtnClass(v.root(), btns);
                    if (btns.size() >= 2) t.hoverNodes = new io.github.bulixengine.core.dom.node.HtmlNode[]{btns.get(0), btns.get(1)};
                }
            }
            // ホバーの往復: :hover の規則が掛かる（interactiveState の）要素を 2 つ探して、その中心を行き来する
            int found = 0;
            for (TestItem it : TestItems.of(v.ui())) {
                if (it.hasMeta() && it.interactiveState() && it.width() > 4 && it.height() > 4 && found < 2) {
                    t.hover[found++] = new double[]{it.x() + it.width() / 2.0, it.y() + it.height() / 2.0};
                }
            }
            if (found < 2) t.hover = new double[][]{{40, 40}, {300, 300}};
            return t;
        }

        private static void collectBtnClass(HtmlNode n, java.util.List<HtmlNode> out) {
            if (out.size() >= 2) return;
            if (n instanceof HtmlElement && n.hasClass("btn")) out.add(n);
            for (HtmlNode c : n.children()) collectBtnClass(c, out);
        }

        private static HtmlNode firstOf(HtmlNode n, String tag) {
            if (tag.equals(n.tag)) return n;
            for (HtmlNode c : n.children()) {
                HtmlNode r = firstOf(c, tag);
                if (r != null) return r;
            }
            return null;
        }

        private static HtmlNode secondOf(HtmlNode n, String tag) {
            HtmlNode first = firstOf(n, tag);
            return first == null ? null : after(n, tag, first, new boolean[]{false});
        }

        private static HtmlNode after(HtmlNode n, String tag, HtmlNode first, boolean[] seen) {
            if (n == first) seen[0] = true;
            else if (seen[0] && tag.equals(n.tag)) return n;
            for (HtmlNode c : n.children()) {
                HtmlNode r = after(c, tag, first, seen);
                if (r != null) return r;
            }
            return null;
        }

        /** body の下で最初の、空白だけでない文字。{@code insideButtonOnly} なら button の中の文字、でなければ button / label の外の文字。 */
        private static HtmlText firstTextUnder(HtmlNode n, boolean insideButtonOnly) {
            for (HtmlNode c : n.children()) {
                if (c instanceof HtmlText tx && !tx.getData().isBlank()) {
                    boolean btn = n.tag != null && (n.tag.equals("button") || n.tag.equals("label"));
                    if (insideButtonOnly == btn || (insideButtonOnly && n.tag != null && n.tag.equals("button"))) return tx;
                    continue;
                }
                HtmlText r = firstTextUnder(c, insideButtonOnly);
                if (r != null) return r;
            }
            return null;
        }

        private static HtmlText firstText(HtmlNode n) {
            for (HtmlNode c : n.children()) {
                if (c instanceof HtmlText tx && !tx.getData().isBlank()) return tx;
                HtmlText r = firstText(c);
                if (r != null) return r;
            }
            return null;
        }
    }
}
