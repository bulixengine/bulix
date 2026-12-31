package io.github.bulixengine.demo.showcase;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Showcase の頁で測る計測のモード（窓は開かない。GL は見えない窓の LWJGL 版で、MOD と同じ GL を測る）。{@link ShowcaseApp#main} の
 * 先頭の引数で選ぶ:
 * <pre>
 * --bench              120 フレーム超を回し、1 フレームの所要時間（中央値・p90）を出す（-Dshowcase.frames=N、-Dshowcase.inject=CSS）
 * --hoverbench         :hover の切り替えフレームの CPU 時間と確保量（-Dhover.frames=N、-Dhover.nomove=true）
 * --scroll             ホイールを回し続けたときのフレームの CPU 時間（-Dscroll.frames=N）
 * --render             描画器だけを同じシーンで繰り返し計る（-Drender.frames=N、-Drender.sync、-Drender.trace）
 * --gpupng out.png     GPU の経路で 1 枚描いて PNG にする（-Dgpupng.now=ms）
 * --dump [文字]        CPU で 1 枚描き、文字を含む描画命令と要素の位置を出す（既定 "Interfaces"）
 * </pre>
 */
final class ShowcaseBench {
    private ShowcaseBench() {}

    /** 計測のモードなら走らせて true（窓は開かない）。 */
    static boolean run(String page, String[] args) throws Exception {
        if (args.length == 0) return false;
        Path html = Path.of(page);
        switch (args[0]) {
            case "--dump" -> dump(html, args.length > 1 ? args[1] : "Interfaces");
            case "--hoverbench" -> hoverBench(html);
            case "--bench" -> bench(html);
            case "--scroll" -> {
                scrollBench(html);
                System.exit(0);
            }
            case "--render" -> {
                renderBench(html);
                System.exit(0);
            }
            case "--gpupng" -> {
                if (args.length < 2) return false;
                gpuPng(html, Path.of(args[1]));
                System.exit(0);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static StandaloneHost wired(String src) {
        StandaloneHost view = new StandaloneHost(src, 1280, 800);
        ShowcaseApp.wire(view);
        return view;
    }

    /** 範囲の限定などの切り替えで、絵が変わらないことを見る。 */
    private static void gpuPng(Path html, Path out) throws Exception {
        StandaloneHost v = wired(Files.readString(html));
        try (var gl = GpuBackends.gl(1280, 800, 1f)) {
            v.frame(0, gl, true);
            v.frame(Long.getLong("gpupng.now", 2500L), gl, true);
            gl.writePng(out);
        }
    }

    /** シーンの層の描画命令から文字を探し、要素の位置はシーンから引く（表示項目の列は本体に無い）。 */
    private static void dump(Path html, String needle) throws Exception {
        StandaloneHost v = wired(Files.readString(html));
        try (var cpu = new SoftwareRenderBackend(1280, 800, 1f)) {
            v.frame(0, cpu, true);
        }
        var cursor = new DrawOps.Cursor();
        for (var layer : v.ui().scene().nodeLayers()) {
            if (layer.ops() == null) continue;
            cursor.reset(layer.ops());
            while (cursor.next()) {
                String t = cursor.text();
                if (t == null || !t.contains(needle)) continue;
                var loc = v.ui().locate(layer.node());
                System.out.println(layer.node().key() + " " + cursor.type() + " x=" + (loc != null ? loc.x() : Float.NaN)
                        + " y=" + (loc != null ? loc.y() : Float.NaN) + " w=" + cursor.w() + " '" + t + "'");
            }
        }
    }

    /** GL 経路で :hover の切替フレームの CPU 時間と確保量を測る（タイマーを止めて、:hover だけの費用を見る）。 */
    private static void hoverBench(Path html) throws Exception {
        String page = Files.readString(html);
        var tmx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        StandaloneHost view = new StandaloneHost(page, 1280, 800);
        try (var gl = GpuBackends.gl(1280, 800, 1f)) {
            for (int i = 0; i < 60; i++) view.frame(i * 16L, gl, false);
            int n = Integer.getInteger("hover.frames", 2000), warm = 400;
            double[][] pts = {{140, 520}, {700, 640}, {1100, 620}, {200, 120}};
            long cpu = 0, alloc = 0;
            int drawn = 0;
            long id = Thread.currentThread().threadId();
            for (int i = 0; i < n; i++) {
                if (i == warm) {
                    cpu = 0;
                    alloc = 0;
                    drawn = 0;
                }
                var p = pts[i % pts.length];
                if (!Boolean.getBoolean("hover.nomove")) view.mouseMove(p[0], p[1]);
                long c0 = tmx.getCurrentThreadCpuTime(), a0 = tmx.getThreadAllocatedBytes(id);
                boolean d = view.frame((60 + i) * 16L, gl, false);
                cpu += tmx.getCurrentThreadCpuTime() - c0;
                alloc += tmx.getThreadAllocatedBytes(id) - a0;
                if (d) drawn++;
            }
            int m = n - warm;
            System.out.printf("HOVERBENCH cpu %.4f ms/frame, alloc %.1f KB/frame, drawn %d/%d | %s%n", cpu / 1e6 / m, alloc / 1024.0 / m, drawn, m, view.lastTimings());
        }
    }

    /** 窓なし（見えない GL 窓）でフレームを回し、1 フレームの所要時間を出す。途中でポインタを置いてスクロールする。 */
    private static void bench(Path html) throws Exception {
        String src = Files.readString(html).replace("</style>", System.getProperty("showcase.inject", "") + "</style>");
        StandaloneHost view = wired(src);
        try (var gl = GpuBackends.gl(1280, 800, 1f)) {
            int n = Integer.getInteger("showcase.frames", 400), warm = n / 2;
            long[] ms = new long[n - warm];
            int drawn = 0, rebuilt = 0;
            float y0 = 0, y1 = 0;
            long start = System.currentTimeMillis();
            for (int i = 0; i < n; i++) {
                long t0 = System.nanoTime();
                var sceneBefore = view.ui().scene();
                if (view.frame(System.nanoTime() / 1e6, gl, false)) drawn++;
                if (view.ui().scene() != sceneBefore) rebuilt++;
                long took = (System.nanoTime() - t0) / 1_000_000;
                if (i >= warm) ms[i - warm] = took;
                if (took > 80 && Boolean.getBoolean("showcase.verbose")) System.out.println("slow frame " + i + ": " + took + "ms " + view.lastTimings());
                if (i == 20) {
                    y0 = featuresY(view);
                    view.mouseMove(600, 400);
                }
                if (i == 21) view.scroll(0, -5);
                if (i == 100) y1 = featuresY(view);
                if (i == warm) view.scroll(0, -12); // 定常状態でもう一度スクロール
                Thread.sleep(8);
            }
            long[] sorted = ms.clone();
            Arrays.sort(sorted);
            long sum = 0;
            for (long v : ms) sum += v;
            System.out.println("frame ms (after warm-up, " + ms.length + " frames): median=" + sorted[sorted.length / 2]
                    + " mean=" + sum / ms.length + " p90=" + sorted[sorted.length * 9 / 10] + " max=" + sorted[sorted.length - 1]
                    + " | scroll y " + y0 + " -> " + y1 + " drawn=" + drawn + " | " + view.lastTimings()
                    + " total=" + (System.currentTimeMillis() - start) + "ms rebuiltFrames=" + rebuilt + "/" + n);
        }
    }

    /** 窓と同じ GL 経路で、ホイールを回し続けながらフレームの CPU 時間を計る（スクロールの重さ）。 */
    private static void scrollBench(Path html) throws Exception {
        StandaloneHost view = wired(Files.readString(html));
        var mx = java.lang.management.ManagementFactory.getThreadMXBean();
        try (var gl = GpuBackends.gl(1280, 800, 1f)) {
            for (int i = 0; i < 60; i++) {
                view.frame(System.nanoTime() / 1e6, gl, false);
                Thread.sleep(8);
            }
            view.mouseMove(600, 400);
            int n = Integer.getInteger("scroll.frames", 300);
            double[] cpu = new double[n];
            double[] wall = new double[n];
            for (int i = 0; i < n; i++) {
                if (i % 6 == 0) view.scroll(0, (i / 120) % 2 == 0 ? -1 : 1); // ホイールを回し続ける（往復）
                long c0 = mx.getCurrentThreadCpuTime(), w0 = System.nanoTime();
                view.frame(System.nanoTime() / 1e6, gl, false);
                cpu[i] = (mx.getCurrentThreadCpuTime() - c0) / 1e6;
                wall[i] = (System.nanoTime() - w0) / 1e6;
                Thread.sleep(4);
            }
            // Windows の ThreadMXBean は 15.6ms 刻みなので、中央値ではなく合計から平均を出す
            System.out.println("scroll: translated=" + view.ui().scrollTranslatedFrames() + " fallback=" + view.ui().scrollFallbackFrames());
            double cpuMean = Arrays.stream(cpu).sum() / n, wallMean = Arrays.stream(wall).sum() / n;
            Arrays.sort(wall);
            System.out.printf("scroll frames: cpu mean=%.1f | wall mean=%.1f median=%.1f p90=%.1f p99=%.1f max=%.1f ms | %s%n",
                    cpuMean, wallMean, wall[n / 2], wall[n * 9 / 10], wall[n * 99 / 100], wall[n - 1], view.lastTimings());
        }
    }

    /**
     * 描画バックエンドだけを、同じ項目リストに対して時刻を進めながら繰り返し計る（CPU 時間。他のプロセスの負荷に左右されにくい）。
     * 再レイアウトを挟まない「アニメーションだけが動く」フレームの費用に当たる。
     */
    private static void renderBench(Path html) throws Exception {
        String page = Files.readString(html).replace("</style>", System.getProperty("showcase.inject", "") + "</style>");
        StandaloneHost view = wired(page);
        var mx = java.lang.management.ManagementFactory.getThreadMXBean();
        try (var gl = GpuBackends.gl(1280, 800, 1f)) {
            System.out.println("GL_RENDERER=" + org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER) + " / " + org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION));
            view.frame(0, gl, true);
            var frame0 = view.ui().renderFrame(null, null, 0L); // シーンのフレーム（列は描画器が準備で組む）
            long t = System.currentTimeMillis();
            for (int i = 0; i < 150; i++) gl.render(frame0.at(t + i * 16L));
            int n = Integer.getInteger("render.frames", 300);
            long c0 = mx.getCurrentThreadCpuTime(), w0 = System.nanoTime();
            long wallBlock = System.nanoTime();
            for (int i = 0; i < n; i++) {
                gl.render(frame0.at(t + 3000 + i * 16L));
                if (Boolean.getBoolean("render.sync")) gl.pixmap(); // GPU の完了まで待つ（読み戻し）: GPU の時間も含めて測る
                if (Boolean.getBoolean("render.trace") && i % 100 == 99) { // 蓄積して遅くなっていないかを見る
                    System.out.printf("  frames %d-%d: %.1f ms/frame wall, heap %d MB%n", i - 99, i, (System.nanoTime() - wallBlock) / 1e6 / 100,
                            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20);
                    wallBlock = System.nanoTime();
                }
            }
            System.out.printf("render-only: %.2f ms/frame cpu, %.1f ms/frame wall (%d layers)%n", (mx.getCurrentThreadCpuTime() - c0) / 1e6 / n, (System.nanoTime() - w0) / 1e6 / n, view.ui().scene().nodeLayers().size());
        }
    }

    private static float featuresY(StandaloneHost v) {
        var loc = v.ui().locate("features"); // 要素の位置はシーンから引く
        return loc != null ? loc.y() : Float.NaN;
    }
}
