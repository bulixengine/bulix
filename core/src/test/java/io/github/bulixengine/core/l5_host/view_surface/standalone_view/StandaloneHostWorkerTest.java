package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-273: 論理の側をワーカーで動かす窓のホスト（計画書 §3.5c ①③⑤・決定 CE）。描画のスレッドは論理の側を待たずに最後に確定したフレームを
 * 描き、論理の側（{@code requestAnimationFrame}・タイマー・DOM の変更・レイアウト）はワーカーで動く。新しいフレームが確定するまでは前の
 * フレームを描き続け（初めは地の色だけ）、ワーカーが落ち着いた後の絵は呼び手のスレッドで回したときと画素まで同じ。時刻は {@link Clock.Manual}
 * で、待つのはワーカーの仕事の終わりの知らせだけ。
 */
class StandaloneHostWorkerTest {
    private static final int W = 120, H = 100;
    private static final String HTML = "<style>body{margin:0}#box{width:50px;height:50px;background:#f00}"
            + "#b{position:absolute;left:0;top:60px;width:40px;height:20px}</style><div id='box'></div><button id='b'>x</button>";

    /** ワーカーが今入っている仕事を全て片付けるまで待つ（仕事の終わりの知らせを待つだけ。実時間を眠らない）。 */
    private static void settle(StandaloneHost v) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        v.post(() -> done.complete(null));
        done.get(20, TimeUnit.SECONDS);
    }

    private static void recolor(StandaloneHost v, String color) {
        v.post(() -> {
            v.root().getNodeById("box").setAttribute("style", "background:" + color);
            v.ui().requestRender();
        });
    }

    @Test
    void drawThreadNeverWaitsAndDrawsThePreviousFrameUntilTheWorkerCommitsTheNext() throws Exception {
        StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK, LogicLoop.worker("worker-test"));
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.clock(new Clock.Manual());
            AtomicReference<Thread> raf = new AtomicReference<>();
            v.post(() -> v.timers().requestAnimationFrame(t -> raf.set(Thread.currentThread())));
            settle(v);
            assertNull(v.committedFrame(), "まだフレームを頼んでいない");
            assertTrue(v.draw(b, 1000, false), "確定したフレームが無ければ地の色だけを描く");
            assertFalse(v.draw(b, 1000, false), "同じ地の色を 2 度描かない");

            v.requestFrame(1000, true);
            settle(v);
            RenderFrame first = v.committedFrame();
            assertNotNull(first);
            assertNotNull(raf.get(), "requestAnimationFrame はフレームの中で動いた");
            assertNotSame(Thread.currentThread(), raf.get(), "論理の側（rAF）はワーカーで動き、描画のスレッドでは動かない");
            assertTrue(v.draw(b, 1000, false));
            assertEquals(0xFFFF0000, b.pixmap().getStraight(10, 10), "赤い箱");

            // ワーカーを塞いでいる間も描画のスレッドは待たず、前のフレームを描き、答えは確定したフレームから返す
            CountDownLatch gate = new CountDownLatch(1);
            v.post(() -> {
                try {
                    assertTrue(gate.await(20, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            recolor(v, "#00f");
            assertFalse(v.frame(1016, b, false), "新しいフレームはまだ確定していない（前のフレームのまま）");
            assertSame(first, v.committedFrame());
            assertEquals(0xFFFF0000, b.pixmap().getStraight(10, 10), "前のフレームを描き続ける");
            try (StandaloneHost twin = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
                 SoftwareRenderBackend tb = new SoftwareRenderBackend(W, H, 1f)) {
                twin.clock(new Clock.Manual());
                twin.frame(1000, tb, true);
                for (double[] p : new double[][]{{10, 70}, {10, 10}, {100, 30}, {119, 99}}) {
                    assertEquals(twin.isPointerOverUi(p[0], p[1]), v.isPointerOverUi(p[0], p[1]),
                            "確定したフレームから答えた当たりが、同じフレームの論理の側の答えと同じ: " + p[0] + "," + p[1]);
                }
            }
            assertTrue(v.needsFrame(), "ワーカーに仕事が待っている");

            gate.countDown();
            settle(v);
            assertNotSame(first, v.committedFrame(), "ワーカーが次のフレームを確定した");
            assertTrue(v.draw(b, 1000, false));
            assertEquals(0xFF0000FF, b.pixmap().getStraight(10, 10), "確定した新しいフレームを描く");
            assertFalse(v.draw(b, 1000, false), "確定したフレームが同じなら描かない");
        } finally {
            v.close();
        }
    }

    /** 補間の見本: 箱の {@code transform} の遷移（property tree の曲線）と、帯の {@code opacity} の {@code @keyframes}（シーンの補間）。 */
    private static final String MOTION_HTML = "<style>body{margin:0}"
            + "#box{width:30px;height:30px;background:#f00;transition:transform 1000ms linear}#box.go{transform:translateX(80px)}"
            + "#band{position:absolute;left:0;top:60px;width:120px;height:20px;background:#00f;animation:fade 1000ms linear 1 both}"
            + "@keyframes fade{from{opacity:1}to{opacity:0}}</style><div id='box'></div><div id='band'></div>";

    private static void go(StandaloneHost v) {
        v.post(() -> {
            v.root().getNodeById("box").setAttribute("class", "go");
            v.ui().requestRender();
        });
    }

    /**
     * BX-287: 論理のワーカーが重い仕事で塞がっていて次のフレームを確定しない間も、描画のスレッドは確定したフレームの補間（遷移の曲線・
     * {@code @keyframes}）を自分の時刻で引いて描き進め、その絵は同じ時刻を呼び手のスレッドで組み直したホストと画素まで同じ。補間が終われば
     * 同じフレームを描き直さず、ワーカーが落ち着いた後も呼び手のホストと同じ。
     */
    @Test
    void drawThreadKeepsInterpolatingWhileTheWorkerIsBlockedAndMatchesTheCallerHost() throws Exception {
        StandaloneHost caller = new StandaloneHost(MOTION_HTML, W, H, FontResolver.FALLBACK);
        StandaloneHost worker = new StandaloneHost(MOTION_HTML, W, H, FontResolver.FALLBACK, LogicLoop.worker("worker-test-3"));
        try (SoftwareRenderBackend a = new SoftwareRenderBackend(W, H, 1f); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            for (StandaloneHost v : new StandaloneHost[]{caller, worker}) v.clock(new Clock.Manual());
            caller.frame(1000, a, true);
            worker.frame(1000, b, true);
            settle(worker);
            go(caller);
            go(worker);
            caller.frame(1016, a, true);
            worker.requestFrame(1016, true);
            settle(worker);
            assertTrue(worker.draw(b, 1016, false));
            assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), "遷移の始まり");
            RenderFrame committed = worker.committedFrame();

            CountDownLatch gate = new CountDownLatch(1);
            worker.post(() -> {
                try {
                    assertTrue(gate.await(20, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            int[] before = b.pixmap().pixels().clone();
            for (long t = 1216; t <= 2216; t += 200) {
                caller.frame(t, a, true);
                assertTrue(worker.frame(t, b, false), "確定したフレームは同じでも、補間が動いている間は描く: " + t);
                assertSame(committed, worker.committedFrame(), "ワーカーは塞がれていて次のフレームを確定していない");
                assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), "描画のスレッドの補間が呼び手のホストと同じ: " + t);
            }
            assertFalse(java.util.Arrays.equals(before, b.pixmap().pixels()), "補間が進んだ");
            assertFalse(worker.draw(b, 2416, false), "補間が終わった後は同じフレームを描き直さない");

            gate.countDown();
            settle(worker);
            caller.frame(2432, a, true);
            worker.frame(2432, b, false);
            settle(worker);
            worker.draw(b, 2432, true);
            assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), "ワーカーが落ち着いた後も同じ");
        } finally {
            caller.close();
            worker.close();
        }
    }

    @Test
    void settledWorkerFramesMatchTheCallerThreadHostPixelForPixel() throws Exception {
        Consumer<StandaloneHost> script = v -> {
            v.mouseMove(10, 70); // ボタンの上（:hover）
            recolor(v, "#0a0");
        };
        StandaloneHost caller = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
        StandaloneHost worker = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK, LogicLoop.worker("worker-test-2"));
        try (SoftwareRenderBackend a = new SoftwareRenderBackend(W, H, 1f); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            for (StandaloneHost v : new StandaloneHost[]{caller, worker}) v.clock(new Clock.Manual());
            long t = 1000;
            for (int step = 0; step < 4; step++, t += 16) {
                if (step == 1) {
                    script.accept(caller);
                    script.accept(worker);
                }
                caller.frame(t, a, true);
                worker.requestFrame(t, true);
                settle(worker);
                worker.draw(b, t, true);
                assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), "ワーカーが落ち着いた後の絵は呼び手のスレッドと同じ: step " + step);
            }
            assertEquals(caller.focusedId(), worker.focusedId());
        } finally {
            caller.close();
            worker.close();
        }
    }
}
