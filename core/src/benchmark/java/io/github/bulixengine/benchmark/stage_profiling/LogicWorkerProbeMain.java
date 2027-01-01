package io.github.bulixengine.benchmark.stage_profiling;

import io.github.bulixengine.benchmark.workloads.Workloads;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;

/**
 * BX-272 のスパイク（計画書 §3.5c）: 論理の側をワーカーで動かしたときの受け渡しの費用と、描画のスレッドの 1 フレームの時間を、呼び手のスレッドで
 * 回したときと並べて測る。
 *
 * <ul>
 *   <li>{@code wake}: 寝ているワーカーへ空の仕事を入れて動き出すまで（ワーカーを起こす費用。仕事の合間に 2 ms 寝かせる）。</li>
 *   <li>場面ごとに 16.7 ms の間隔で 240 フレーム（最初の 60 は暖機）: 毎フレーム DOM を変え、描画のスレッドで {@code frame} を呼ぶ。
 *       {@code draw} は描画のスレッドが 1 フレームに使った時間（呼び手のスレッドでは論理も含む）、{@code commit} は変更を入れてから
 *       描画のスレッドが新しい確定したフレームを見るまで（ワーカーだけ）。</li>
 * </ul>
 * 時間は記録で、判定には使わない（決定 R の値を置く根拠）。GC の停止は {@code -Pprofile.jfr=…} で取った JFR から読む。
 * 実行: {@code gradlew :core:profile -Pprofile.main=io.github.bulixengine.benchmark.stage_profiling.LogicWorkerProbeMain}
 */
public final class LogicWorkerProbeMain {
    private static final int FRAMES = 240, WARM = 60;
    private static final long PERIOD_NS = 16_666_667L;

    public static void main(String[] args) throws Exception {
        wake();
        scene("small: showcase 1 要素の色", Workloads.html(Workloads.SHOWCASE), (v, i) -> {
            HtmlNode target = first(v.root(), "p");
            if (target == null) target = first(v.root(), "div");
            ((HtmlElement) target).setAttribute("style", (i & 1) == 0 ? "color:#112233" : "color:#223344");
        });
        scene("heavy: varied-list-2000 全面の font-size", Workloads.html("varied-list-2000"),
                (v, i) -> ((HtmlElement) first(v.root(), "body")).setAttribute("style", (i & 1) == 0 ? "font-size:16px" : "font-size:15px"));
        scene("anim: voidwave.html を開いたまま", Workloads.html("voidwave.html"), (v, i) -> { });
    }

    interface Action {
        void apply(StandaloneHost v, int i);
    }

    private static void wake() {
        LogicLoop loop = LogicLoop.worker("probe-wake");
        long[] took = new long[2000];
        for (int i = 0; i < took.length; i++) {
            LockSupport.parkNanos(2_000_000L);
            long[] done = {0};
            long t0 = System.nanoTime();
            loop.post(() -> done[0] = System.nanoTime());
            while (read(done) == 0) Thread.onSpinWait();
            took[i] = done[0] - t0;
        }
        loop.close(1000);
        System.out.println("wake: " + stats(Arrays.copyOfRange(took, 200, took.length)));
    }

    private static void scene(String name, String html, Action action) throws Exception {
        for (boolean worker : new boolean[]{false, true}) {
            StandaloneHost v = worker
                    ? new StandaloneHost(html, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, FontResolver.FALLBACK, LogicLoop.worker("probe-logic"))
                    : new StandaloneHost(html, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, FontResolver.FALLBACK);
            try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, 1f)) {
                long[] draw = new long[FRAMES - WARM];
                long[] commit = new long[FRAMES - WARM];
                int commits = 0;
                long start = System.nanoTime();
                long pendingSince = 0;
                RenderFrame seen = null;
                for (int i = 0; i < FRAMES; i++) {
                    long due = start + i * PERIOD_NS;
                    while (System.nanoTime() < due) LockSupport.parkNanos(Math.max(1, (due - System.nanoTime()) / 2));
                    int n = i;
                    long posted = System.nanoTime();
                    v.post(() -> action.apply(v, n));
                    if (pendingSince == 0) pendingSince = posted;
                    long t0 = System.nanoTime();
                    v.frame((due - start) / 1_000_000L + 1000L, cpu, false);
                    long t1 = System.nanoTime();
                    RenderFrame now = v.committedFrame();
                    if (i >= WARM) draw[i - WARM] = t1 - t0;
                    if (now != seen) {
                        if (i >= WARM && worker) commit[commits++] = t1 - pendingSince;
                        pendingSince = 0;
                        seen = now;
                    }
                }
                System.out.printf("%-40s %-6s draw %s%s%n", name, worker ? "worker" : "caller", stats(draw),
                        worker ? " | commit " + stats(Arrays.copyOf(commit, commits)) + " n=" + commits : "");
            } finally {
                v.close();
            }
        }
    }

    private static HtmlNode first(HtmlNode n, String tag) {
        if (n == null) return null;
        if (tag.equals(n.tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode hit = first(c, tag);
            if (hit != null) return hit;
        }
        return null;
    }

    /** ワーカーが書いた値を読む（読み込みを毎回起こすため volatile の読みで挟む）。 */
    private static long read(long[] cell) {
        java.lang.invoke.VarHandle.acquireFence();
        return cell[0];
    }

    private static String stats(long[] ns) {
        if (ns.length == 0) return "-";
        long[] s = ns.clone();
        Arrays.sort(s);
        return String.format("p50 %.3f p99 %.3f max %.3f ms", s[s.length / 2] / 1e6, s[Math.min(s.length - 1, (int) (s.length * 0.99))] / 1e6,
                s[s.length - 1] / 1e6);
    }
}
