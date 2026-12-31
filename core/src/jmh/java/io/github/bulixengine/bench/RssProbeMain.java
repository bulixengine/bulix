package io.github.bulixengine.bench;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * プロセスのメモリ（RSS）を外から測るために、文書を開いて描いた状態で止まる（計画書 §1.12 決定 BG の ④。{@code rss.js} が起動する）。
 *
 * <p>文書を開いて {@value #FRAMES} フレーム描き（時刻は 16 ms ずつ進める。補間の続く文書もその途中の状態）、GC を 2 回回してから
 * {@code RSS-READY pid=…} を出し、標準入力に 1 行来るまで待つ。測る側（{@code rss.js}）は Chrome と同じ道具（OS のプロセスの数え方）で
 * このプロセスを読むので、ここでは自分の RSS を数えない（JVM の中からはヒープの値だけ出す）。</p>
 *
 * <pre>
 *   java [-Dprofile.font=Arial] -cp &lt;profile-classpath&gt; io.github.bulixengine.bench.RssProbeMain &lt;文書&gt; [gl|cpu|null]
 * </pre>
 */
public final class RssProbeMain {
    private RssProbeMain() { }

    private static final int FRAMES = 120;

    private static final class NullBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    public static void main(String[] args) throws Exception {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（無ければ既定のワーカー数）
        String doc = args.length > 0 ? args[0] : Workloads.SHOWCASE;
        String backendName = args.length > 1 ? args[1] : "gl";
        String font = System.getProperty("profile.font");
        FontResolver fonts = font == null ? FontResolver.FALLBACK : io.github.bulixengine.core.l1_base.text.font.SystemFonts.system();
        String html = Workloads.html(doc);
        if (font != null) html = Workloads.withFont(html, font);
        try (RenderBackend backend = switch (backendName) {
            case "gl" -> { var b = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(Workloads.VIEWPORT_W, Workloads.VIEWPORT_H); yield font == null ? b : b.fonts(fonts); }
            case "cpu" -> { var b = new io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend(Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, 1f); yield font == null ? b : b.fonts(fonts); }
            default -> new NullBackend();
        }; StandaloneHost view = new StandaloneHost(html, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, fonts)) {
            long now = 1000;
            for (int i = 0; i < FRAMES; i++) view.frame(now += 16, backend, true);
            for (int i = 0; i < 2; i++) {
                System.gc();
                Thread.sleep(200);
            }
            Runtime r = Runtime.getRuntime();
            System.out.printf("RSS-READY pid=%d doc=%s backend=%s font=%s heapUsedMB=%.1f heapCommittedMB=%.1f java=%s%n",
                    ProcessHandle.current().pid(), doc, backendName, font == null ? "fallback" : font,
                    (r.totalMemory() - r.freeMemory()) / 1048576.0, r.totalMemory() / 1048576.0, System.getProperty("java.version"));
            System.out.flush();
            new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        }
    }
}
