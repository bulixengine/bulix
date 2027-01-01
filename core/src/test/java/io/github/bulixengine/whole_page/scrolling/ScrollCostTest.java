package io.github.bulixengine.whole_page.scrolling;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import java.lang.management.ManagementFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 実際のスクロール更新（{@code view.scroll} → {@code view.frame}）の 1 回あたりの CPU 時間とヒープ確保を測る。
 * スクロールが「位置に焼き込まない更新」で済んでいるか（{@code EngineView#scrollTranslatedFrames()}）の確認も兼ねる。
 */
class ScrollCostTest {
    private static final int W = 320, H = 240;

    private static String html() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 200; i++) rows.append("<div class=\"row\" id=\"r").append(i).append("\">row ").append(i).append(" some text</div>");
        return "<style>body{margin:0;font-size:13px}.row{height:26px;margin:2px;padding:2px 6px;background:#eef;border:1px solid #99a}"
                + "#outer{position:absolute;left:0;top:0;width:300px;height:230px;overflow-y:auto;border:2px solid #333;border-radius:8px}</style>"
                + "<div id=\"outer\">" + rows + "</div>";
    }

    @Test
    void measureScrollUpdate() {
        StandaloneHost view = new StandaloneHost(html(), W, H, FontResolver.FALLBACK);
        try (var backend = new MutationScenario.NoDraw()) {
            long now = 1000;
            view.frame(now, backend, true);
            view.mouseMove(100, 100);
            int warm = 400, n = 2000;
            var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long tid = Thread.currentThread().getId();
            long translatedBefore = 0;
            for (int i = 0; i < warm + n; i++) {
                if (i == warm) translatedBefore = view.ui().scrollTranslatedFrames();
                if (i == warm) { System.gc(); }
                long t0 = i == warm ? System.nanoTime() : 0;
                if (i == warm) { cpuStart = mx.getThreadCpuTime(tid); allocStart = mx.getThreadAllocatedBytes(tid); wall = t0; }
                view.scroll(0, (i & 1) == 0 ? -1 : 1);
                now += 16;
                view.frame(now, backend, true);
            }
            double cpuMs = (mx.getThreadCpuTime(tid) - cpuStart) / 1e6 / n;
            double kb = (mx.getThreadAllocatedBytes(tid) - allocStart) / 1024.0 / n;
            long translated = view.ui().scrollTranslatedFrames() - translatedBefore;
            assertEquals(n, translated, "スクロールが節の移動で済んでいない（作り直しに落ちている）");
            assertTrue(kb < 400, "スクロール 1 回のヒープ確保が大きい: " + kb + " KB（表示リストの複製・索引の作り直しの再発）");
            System.out.println("SCROLL-COST per scroll: cpu " + String.format("%.3f", cpuMs) + " ms, alloc " + String.format("%.1f", kb)
                    + " KB, translated " + translated + "/" + n + ", fallback " + view.ui().scrollFallbackFrames());
        } finally {
            view.close();
        }
    }

    /** 診断: 本物の GL バックエンド（新経路 / 従来経路）でのスクロール 1 回の CPU 時間（フレームの描画まで含む）。 */
    @Test
    @Tag("timing") // 実時間で合否を決める（共有ランナーの CI では外す）
    void measureScrollWithTheGlBackend() {
        try (var probe = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(8, 8)) {
            // GL を使える環境だけ
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
        }
        StringBuilder out = new StringBuilder("SCROLL-GL");
        double[] cpuMs = new double[2];
        for (boolean trees : new boolean[]{false, true}) {
            StandaloneHost view = new StandaloneHost(html(), W, H, FontResolver.FALLBACK);
            try (var backend = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(W, H).rectTrees(trees)) {
                long now = 1000;
                view.frame(now, backend, true);
                view.mouseMove(100, 100);
                var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                long tid = Thread.currentThread().getId();
                int warm = 300, n = 600;
                long cpu0 = 0, alloc0 = 0;
                for (int i = 0; i < warm + n; i++) {
                    if (i == warm) { cpu0 = mx.getThreadCpuTime(tid); alloc0 = mx.getThreadAllocatedBytes(tid); }
                    view.scroll(0, (i & 1) == 0 ? -1 : 1);
                    now += 16;
                    view.frame(now, backend, true);
                }
                cpuMs[trees ? 1 : 0] = (mx.getThreadCpuTime(tid) - cpu0) / 1e6 / n;
                out.append(String.format(" | trees=%b: cpu %.3f ms, alloc %.1f KB per scroll+frame", trees,
                        cpuMs[trees ? 1 : 0], (mx.getThreadAllocatedBytes(tid) - alloc0) / 1024.0 / n));
            } finally {
                view.close();
            }
        }
        System.out.println(out);
        // 永続マップの GPU メモリ（ライトコンバイン）を読むと、フレームあたり数 ms 悪化する（変更検出は CPU 側の影で行う）。再発の検出
        assertTrue(cpuMs[1] < cpuMs[0] * 3 + 2.0, "新経路の CPU が従来経路に比べて大きく悪化している: 従来 " + cpuMs[0] + " ms / 新 " + cpuMs[1] + " ms");
    }

    /** 画面の中に収まるスクロールコンテナで、中身の層（BX-313F）を保つと、GPU へ出す量が減り、時間が大きく悪くならない（フレームの描画まで）。 */
    @Test
    @Tag("timing")
    void measureScrollWithRetainedLayers() {
        try (var probe = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(8, 8)) {
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
        }
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 200; i++) rows.append("<div class=\"row\" id=\"r").append(i).append("\">row ").append(i).append(" some text</div>");
        String html = "<style>body{margin:0;font-size:13px;background:#123}.row{height:26px;margin:2px;padding:2px 6px;background:#eef;border:1px solid #99a}"
                + "#outer{position:absolute;left:100px;top:150px;width:300px;height:230px;overflow-y:auto;border:2px solid #333;border-radius:8px}</style>"
                + "<div id=\"outer\">" + rows + "</div>";
        try (RetainSide off = new RetainSide(html, false); RetainSide on = new RetainSide(html, true)) {
            for (int i = 0; i < 300; i++) { off.step(); on.step(); }
            off.reset();
            on.reset();
            // 時間は 2 つの面を同時に開いて短い塊を交互に測り、塊ごとの 1 フレームの時間の中央値で比べる。以前は片方を測り終えてからもう片方を測り、
            // スレッドの CPU 時間（Windows では 15.6 ms 刻み）の合計を大小だけで比べていた。先に測る側だけが温まる前の分を負い、差が
            // 1 刻みより小さいと同じ値に並んで落ちた（3,000 フレームに延ばしても残った）
            int pairs = 100, block = 25;
            double[] offBlocks = new double[pairs], onBlocks = new double[pairs];
            for (int p = 0; p < pairs; p++) {
                if ((p & 1) == 0) {
                    offBlocks[p] = off.block(block);
                    onBlocks[p] = on.block(block);
                } else {
                    onBlocks[p] = on.block(block);
                    offBlocks[p] = off.block(block);
                }
            }
            java.util.Arrays.sort(offBlocks);
            java.util.Arrays.sort(onBlocks);
            double offMs = offBlocks[pairs / 2], onMs = onBlocks[pairs / 2];
            System.out.println(String.format("SCROLL-RETAIN | retain=false: %.3f ms, %s | retain=true: %.3f ms, %s | median on/off %.3f",
                    offMs, off, onMs, on, onMs / offMs));
            assertTrue(on.gpu.retainedComposites() > 0 && on.gpu.retainedLayerRedraws() * 10 < on.frames,
                    "中身の層が使われていない（毎フレーム描き直している）: redraws " + on.gpu.retainedLayerRedraws());
            // 層を保つ意味は、動いていない中身を GPU へ出し直さないこと。数なので機械の混み具合に依らない
            assertTrue(on.submitted() * 10 < off.submitted(), "保持した層でも中身を出し直している: 1 フレームの図形と字 " + on + " / 保持なし " + off);
            assertTrue(onMs < offMs * 1.5, "保持した層のほうが大きく遅い: " + onMs + " ms / 保持なし " + offMs + " ms");
        }
    }

    /** 保持の有無だけが違う 1 つの面。同じ途中の位置から 4 px ずつ往復する（目標は 20 px ずつ。フレームごとに向きを変えるので、減速の曲線はその 2 割で折り返す）。 */
    private static final class RetainSide implements AutoCloseable {
        final StandaloneHost view;
        final io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend gpu;
        long now = 1000, frames, shapes0, measured;

        RetainSide(String html, boolean retain) {
            view = new StandaloneHost(html, 520, 520, FontResolver.FALLBACK);
            gpu = GpuBackends.gl(520, 520).retainLayers(retain);
            view.frame(now, gpu, true);
            view.mouseMove(200, 250);
            view.scroll(0, -3); // 中身の層は量が 0 でないコンテナだけ（0 との往復は毎回層を組み直す）。途中の位置から往復する
            view.frame(now += 16, gpu, true);
        }

        void step() {
            view.scroll(0, (frames++ & 1) == 0 ? -0.5 : 0.5);
            view.frame(now += 16, gpu, true);
        }

        void reset() {
            shapes0 = gpu.rectTreeShapes();
            measured = frames;
        }

        /** {@code n} フレームの 1 フレームあたりの壁時計の時間（ms）。 */
        double block(int n) {
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) step();
            return (System.nanoTime() - t0) / 1e6 / n;
        }

        /** {@link #reset} の後の 1 フレームあたりに GPU へ出した図形と字。 */
        double submitted() {
            return (double) (gpu.rectTreeShapes() - shapes0) / (frames - measured);
        }

        @Override
        public String toString() {
            return String.format("%.1f/frame (redraws %d, shifts %d)", submitted(), gpu.retainedLayerRedraws(), gpu.retainedLayerShifts());
        }

        @Override
        public void close() {
            gpu.close();
            view.close();
        }
    }

    /**
     * フレームの間に休みを入れて GPU が追いついた状態で測る（休み無しの連続実行は GPU 律速になり、フェンス待ちのドライバのスピンが
     * CPU 時間に混ざる）。実ゲームの 1 フレームの CPU 負荷に近い。
     */
    @Test
    @Tag("timing")
    void measureScrollWithRetainedLayersWhenTheGpuKeepsUp() throws Exception {
        try (var probe = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(8, 8)) {
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
        }
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 200; i++) rows.append("<div class=\"row\" id=\"r").append(i).append("\">row ").append(i).append(" some text</div>");
        String html = "<style>body{margin:0;font-size:13px;background:#123}.row{height:26px;margin:2px;padding:2px 6px;background:#eef;border:1px solid #99a}"
                + "#outer{position:absolute;left:100px;top:150px;width:300px;height:230px;overflow-y:auto;border:2px solid #333;border-radius:8px}</style>"
                + "<div id=\"outer\">" + rows + "</div>";
        StandaloneHost view = new StandaloneHost(html, 520, 520, FontResolver.FALLBACK);
        try (var backend = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(520, 520)) {
            long now = 1000;
            view.frame(now, backend, true);
            view.mouseMove(200, 250);
            view.scroll(0, -3); // 途中の位置から往復する（量が 0 との往復は毎回層を組み直す）
            view.frame(now += 16, backend, true);
            var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
            long tid = Thread.currentThread().getId();
            int warm = 200, n = 600;
            long[] frameNs = new long[n], scrollNs = new long[n];
            long alloc0 = 0;
            for (int i = 0; i < warm + n; i++) {
                if (i == warm) alloc0 = mx.getThreadAllocatedBytes(tid);
                long t0 = System.nanoTime();
                view.scroll(0, (i & 1) == 0 ? -0.5 : 0.5);
                long t1 = System.nanoTime();
                now += 16;
                view.frame(now, backend, true);
                long dt = System.nanoTime() - t0;
                if (i >= warm) { frameNs[i - warm] = dt; scrollNs[i - warm] = t1 - t0; }
                Thread.sleep(4);
            }
            // 固定費の切り分け: スクロールせずにフレームだけを回した中央値（保持した層を貼り直すだけの静止フレームか、何も変わらないフレーム）
            long[] idleNs = new long[200];
            for (int i = 0; i < 100 + idleNs.length; i++) {
                long t0 = System.nanoTime();
                now += 16;
                view.frame(now, backend, true);
                long dt = System.nanoTime() - t0;
                if (i >= 100) idleNs[i - 100] = dt;
                Thread.sleep(4);
            }
            java.util.Arrays.sort(idleNs);
            double idleMs = idleNs[idleNs.length / 2] / 1e6;
            // 平均は省電力状態・キャッシュの冷え方の外れ値に支配されるので、フレームごとの壁時計時間（休みを除く）の中央値と p90 を見る
            java.util.Arrays.sort(frameNs);
            java.util.Arrays.sort(scrollNs);
            double scrollMedianMs = scrollNs[n / 2] / 1e6;
            double medianMs = frameNs[n / 2] / 1e6, p90Ms = frameNs[n * 9 / 10] / 1e6;
            double kb = (mx.getThreadAllocatedBytes(tid) - alloc0) / 1024.0 / n;
            assertTrue(backend.retainedLayerRedraws() * 10 < warm + n, "中身の層が使われていない");
            System.out.println(String.format("SCROLL-PACED idle-frame median %.3f ms; (scroll %.3f ms + frame) median %.3f ms, p90 %.3f ms, alloc %.1f KB per scroll+frame (GPU が追いついた状態・壁時計)", idleMs, scrollMedianMs, medianMs, p90Ms, kb));
            assertTrue(medianMs < 3.0, "休みを入れたスクロール 1 回の中央値が大きすぎる: " + medianMs);
        } finally {
            view.close();
        }
    }

    private static long cpuStart, allocStart, wall;
}
