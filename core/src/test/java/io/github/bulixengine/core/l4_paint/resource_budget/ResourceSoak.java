package io.github.bulixengine.core.l4_paint.resource_budget;

import io.github.bulixengine.test_support.Inputs;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.api.View;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * BX-313J の長時間試験（計画書 §3.5 BX-313J の完了条件）: CPU の面 2 つと GPU の描画器 1 つ（RHI の記録のデバイス。閉じた層を使えば投げる）が
 * 1 つの予算を分け、注入した時計で 60 Hz のフレームを回しながら、面の生成・破棄、繰り返しの大きさの変更、予算の縮小・復旧、低メモリの知らせを
 * 1 分ごとに繰り返す。1 分ごとに、合計の最大・回収した後の残り（低メモリの知らせの後に全ての面が返し終えた量）・新しく確保した回数・フレームの
 * 実時間の p99 を記録する。
 *
 * <p>判定（{@link #check}）: 縮めた上限を返し終えた後に超えない／回収した後の残りと 1 分の終わりの量が分を重ねても増えない（後半の最大が
 * 前半の最大を超えない）／閉じた後に会計・テクスチャが残らない。実時間の p99 は記録だけ（セッションで揺れる。§5）。</p>
 *
 * <pre>
 *   ./gradlew :core:resourceSoak                    30 分（108,000 フレーム × 3 面）
 *   ./gradlew :core:resourceSoak -Psoak.minutes=5   短く
 * </pre>
 * 短い版は {@code ResourceSoakTest} が常に回す。
 */
public final class ResourceSoak {
    /** 1 分を 6 つの区間に分け、区間ごとに 1 つの出来事を起こす（60 Hz で 600 フレームずつ）。 */
    static final int EVENTS = 6;

    /** 1 分の記録。 */
    record Minute(int index, long cpuPeak, long gpuPeak, long cpuAfterTrim, long gpuAfterTrim, long cpuEnd, long gpuEnd, long allocations,
                  long reclaimed, double p99Ms, boolean shrinkHeld) {
        @Override
        public String toString() {
            return String.format("%3d | %7.2f | %7.2f | %7.2f | %7.2f | %7.2f | %7.2f | %6d | %8.2f | %6.2f | %s", index, mb(cpuPeak), mb(gpuPeak),
                    mb(cpuAfterTrim), mb(gpuAfterTrim), mb(cpuEnd), mb(gpuEnd), allocations, mb(reclaimed), p99Ms, shrinkHeld ? "守った" : "超えた");
        }
    }

    /** 試験の結果（分ごとの記録と、閉じた後の会計）。 */
    record Report(List<Minute> minutes, ResourceUsage closed, int liveTextures, long frames) {
        String table() {
            StringBuilder sb = new StringBuilder("分 | CPU 最大 MB | GPU 最大 MB | 回収後 CPU | 回収後 GPU | 終わり CPU | 終わり GPU | 確保 | 返した MB | p99 ms | 縮めた上限\n");
            for (Minute m : minutes) sb.append(m).append('\n');
            sb.append(String.format("フレーム %d・閉じた後 CPU %d B・GPU %d B・面 %d・テクスチャ %d%n", frames, closed.cpuBytes(), closed.gpuBytes(),
                    closed.views(), liveTextures));
            return sb.toString();
        }
    }

    private static double mb(long b) { return b / 1048576.0; }

    /** 動く層（補間の変形）・保つ層（フィルター）・スクロールの箱を持つ頁。 */
    static String page() {
        StringBuilder sb = new StringBuilder("<html><head><style>@keyframes m{from{transform:translateX(0)}to{transform:translateX(160px)}}"
                + ".a{animation:m 2s linear infinite alternate;will-change:transform}"
                + ".b{position:absolute;width:180px;height:120px;filter:blur(2px);will-change:transform}"
                + "#s{position:absolute;left:20px;top:250px;width:300px;height:120px;overflow:auto;background:#eee}</style></head>"
                + "<body style='margin:0;background:#fff'>");
        for (int i = 0; i < 3; i++) {
            sb.append("<div class=b style='left:").append(30 + i * 150).append("px;top:").append(20 + i * 40).append("px;background:#3")
                    .append(i).append("9'>layer ").append(i).append("</div>");
        }
        sb.append("<div class=a style='position:absolute;left:300px;top:200px;width:120px;height:60px;background:#c63'>moving</div>");
        sb.append("<div id=s>");
        for (int i = 0; i < 40; i++) sb.append("<p style='margin:4px'>row ").append(i).append("</p>");
        return sb.append("</div></body></html>").toString();
    }

    /** 面を作るエンジン（予算はエンジンが持つ。BX-360）。 */
    private final BulixEngine engine = BulixEngine.builder().build();
    private final ResourceBudget budget = engine.budget();
    private final RecordingGpuDevice rec = new RecordingGpuDevice();
    private final List<View> cpu = new ArrayList<>();
    private GpuRenderBackend gpu;
    private StandaloneHost gpuHost;
    private long now, frames;
    private int created;
    private final long[] frameNanos;
    private int frameCount;

    private ResourceSoak(int framesPerEvent) {
        this.frameNanos = new long[framesPerEvent * EVENTS * 3 + 64];
    }

    /** 新しい面（毎分同じ大きさ。大きさの変化は区間 1 の変更が受け持つ）。 */
    private View newSurface() {
        created++;
        return engine.createView().html(page()).size(600, 400).systemFonts(false).manualTime().build();
    }

    /**
     * 全ての面を 1 フレーム進める（17・17・16 ms の繰り返しで 3 フレーム 50 ms。600 フレームの区間は 10 秒、1 分は 60,000 ms ちょうどで、
     * 4 秒周期の補間の位相が毎分そろう。{@code scroll} ならスクロールの箱をホイールで 1 段動かす）。
     */
    private void tick(boolean scroll) {
        now += frames % 3 == 2 ? 16 : 17;
        for (View s : cpu) {
            if (scroll) {
                Inputs.move(s, 100, 300);
                Inputs.wheel(s, 0, (frames / 60) % 2 == 0 ? -1 : 1);
            }
            long t0 = System.nanoTime();
            s.frame(now, false);
            record(System.nanoTime() - t0);
        }
        if (scroll) {
            gpuHost.mouseMove(100, 300);
            gpuHost.scroll(0, (frames / 60) % 2 == 0 ? -1 : 1);
        }
        long t0 = System.nanoTime();
        gpu.reclaim(true); // 描くフレームの外の回収（ホストの {@code frame} と同じ）
        gpuHost.frame(now, gpu, false);
        record(System.nanoTime() - t0);
        frames++;
    }

    private void record(long nanos) {
        if (frameCount < frameNanos.length) frameNanos[frameCount++] = nanos;
    }

    /**
     * 描かずに予算の求めを返させる（描かない面のホストと同じ。{@code EngineSurface#frame} の初めの回収だけ）。フレームを進めないので、
     * 分ごとの状態はそろったまま。返した後に求めが残れば（起こし続ける）偽。
     */
    private boolean settle() {
        for (View s : cpu) ((EngineSurface) s).backend().reclaim(true);
        gpu.reclaim(true);
        boolean any = gpu.account().pending();
        for (View s : cpu) any |= ((EngineSurface) s).backend().account().pending();
        return !any;
    }

    private double p99() {
        if (frameCount == 0) return 0;
        long[] a = Arrays.copyOf(frameNanos, frameCount);
        Arrays.sort(a);
        return a[Math.min(a.length - 1, (int) Math.ceil(a.length * 0.99) - 1)] / 1e6;
    }

    /** {@code minutes} 分（1 分は {@code framesPerEvent} × {@link #EVENTS} フレーム）回して記録する。 */
    static Report run(int minutes, int framesPerEvent) {
        ResourceSoak s = new ResourceSoak(framesPerEvent);
        return s.go(minutes, framesPerEvent);
    }

    private Report go(int minutes, int framesPerEvent) {
        List<Minute> out = new ArrayList<>();
        ResourcePool pool = ((io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineBudget) budget).pool();
        try {
            cpu.add(newSurface());
            cpu.add(newSurface());
            gpu = new GpuRenderBackend(() -> rec, 600, 400, 1f);
            gpu.account(pool.open("gpu"));
            gpuHost = new StandaloneHost(page(), 600, 400, FontResolver.FALLBACK);
            for (int m = 0; m < minutes; m++) {
                pool.resetPeaks();
                frameCount = 0;
                long alloc0 = budget.usage().allocations(), rec0 = budget.usage().reclaimedBytes();
                long cpuTrim = 0, gpuTrim = 0;
                boolean held = true;
                for (int e = 0; e < EVENTS; e++) {
                    switch (e) {
                        case 0 -> { // 面の破棄と生成
                            cpu.remove(0).close();
                            cpu.add(newSurface());
                        }
                        case 2 -> budget.limits(fixedCpu() + (1L << 20), fixedGpu() + (2L << 20)); // 予算の縮小（固定の分 + 少し）
                        case 3 -> { // 予算の復旧と低メモリの知らせ
                            budget.limits(ResourceBudget.UNLIMITED, ResourceBudget.UNLIMITED);
                            budget.trim();
                            held &= settle();
                            cpuTrim = budget.usage().cpuBytes();
                            gpuTrim = budget.usage().gpuBytes();
                        }
                        default -> { }
                    }
                    for (int f = 0; f < framesPerEvent; f++) {
                        if (e == 1 && f % 4 == 0 && f < framesPerEvent / 2) { // 繰り返しの大きさの変更（CPU の面と GPU の描画器）
                            int w = 520 + (f % 3) * 40, h = 360 + (f % 2) * 40;
                            cpu.get(1).resize(w, h);
                            gpu.resize(w, h, 1f);
                            gpuHost.resize(w, h);
                        }
                        if (e == 1 && f == framesPerEvent / 2) {
                            cpu.get(1).resize(600, 400);
                            gpu.resize(600, 400, 1f);
                            gpuHost.resize(600, 400);
                        }
                        tick(f % 30 == 0);
                    }
                    if (e == 2) {
                        held &= settle() && budget.usage().cpuBytes() <= budget.cpuLimit() && budget.usage().gpuBytes() <= budget.gpuLimit();
                    }
                }
                ResourceUsage u = budget.usage();
                if (Boolean.getBoolean("soak.verbose")) System.out.println("SOAK " + m + " " + u.categories() + " gpu=" + gpu.account().usage().categories() + " atlas=" + gpu.atlasSize());
                out.add(new Minute(m, u.cpuPeak(), u.gpuPeak(), cpuTrim, gpuTrim, u.cpuBytes(), u.gpuBytes(), u.allocations() - alloc0,
                        u.reclaimedBytes() - rec0, p99(), held));
            }
        } finally {
            for (View s : cpu) s.close();
            if (gpu != null) gpu.close();
            if (gpuHost != null) gpuHost.close();
        }
        return new Report(out, budget.usage(), rec.liveTextures(), frames);
    }

    /** 描くのに要る（返せない）CPU と GPU の分の今の合計。 */
    private long fixedCpu() { return fixed(budget.usage(), "cpu.screen"); }

    private long fixedGpu() {
        ResourceUsage u = budget.usage();
        return fixed(u, "gpu.target") + fixed(u, "gpu.atlas") + fixed(u, "gpu.images") + fixed(u, "gpu.overlay");
    }

    private static long fixed(ResourceUsage u, String cat) { return u.categories().getOrDefault(cat, 0L); }

    /** 判定。破れた条件の説明の列（空なら合格）。 */
    static List<String> check(Report r) {
        List<String> bad = new ArrayList<>();
        for (Minute m : r.minutes()) if (!m.shrinkHeld()) bad.add(m.index() + " 分目: 縮めた上限を返し終えた後に超えた");
        int n = r.minutes().size(), half = Math.max(1, n / 2);
        if (n >= 2) {
            long[] firstMax = new long[4], secondMax = new long[4];
            for (int i = 0; i < n; i++) {
                Minute m = r.minutes().get(i);
                long[] dst = i < half ? firstMax : secondMax;
                long[] v = {m.cpuAfterTrim(), m.gpuAfterTrim(), m.cpuEnd(), m.gpuEnd()};
                for (int k = 0; k < 4; k++) dst[k] = Math.max(dst[k], v[k]);
            }
            String[] names = {"回収後の CPU", "回収後の GPU", "終わりの CPU", "終わりの GPU"};
            for (int k = 0; k < 4; k++) if (secondMax[k] > firstMax[k]) bad.add(names[k] + " が増え続ける: 前半 " + firstMax[k] + " → 後半 " + secondMax[k]);
        }
        if (r.closed().cpuBytes() != 0 || r.closed().gpuBytes() != 0 || r.closed().views() != 0) bad.add("閉じた後に会計が残る: " + r.closed());
        if (r.liveTextures() != 0) bad.add("閉じた後にテクスチャが残る: " + r.liveTextures());
        return bad;
    }

    public static void main(String[] args) throws IOException {
        int minutes = Integer.getInteger("soak.minutes", 30);
        long t0 = System.nanoTime();
        Report r = run(minutes, 600);
        String text = "[BX-313J 長時間試験] " + minutes + " 分（注入した時計・60 Hz）・実時間 " + String.format("%.1f", (System.nanoTime() - t0) / 1e9) + " s\n"
                + r.table();
        List<String> bad = check(r);
        text += bad.isEmpty() ? "判定: 合格\n" : "判定: 不合格\n  " + String.join("\n  ", bad) + "\n";
        System.out.print(text);
        Path out = Path.of("core/build/reports/resource-soak.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, text, StandardCharsets.UTF_8);
        if (!bad.isEmpty()) System.exit(1);
    }
}
