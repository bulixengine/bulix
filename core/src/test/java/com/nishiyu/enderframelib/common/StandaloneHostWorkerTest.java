package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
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
 * M3f-6: 論理の側をワーカーで動かす窓のホスト（計画書 §3.5c ①③⑤・決定 CE）。描画のスレッドは論理の側を待たずに最後に確定したフレームを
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
            assertTrue(v.draw(b, false), "確定したフレームが無ければ地の色だけを描く");
            assertFalse(v.draw(b, false), "同じ地の色を 2 度描かない");

            v.requestFrame(1000, true);
            settle(v);
            RenderFrame first = v.committedFrame();
            assertNotNull(first);
            assertNotNull(raf.get(), "requestAnimationFrame はフレームの中で動いた");
            assertNotSame(Thread.currentThread(), raf.get(), "論理の側（rAF）はワーカーで動き、描画のスレッドでは動かない");
            assertTrue(v.draw(b, false));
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
            assertTrue(v.draw(b, false));
            assertEquals(0xFF0000FF, b.pixmap().getStraight(10, 10), "確定した新しいフレームを描く");
            assertFalse(v.draw(b, false), "確定したフレームが同じなら描かない");
        } finally {
            v.close();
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
                worker.draw(b, true);
                assertArrayEquals(a.pixmap().pixels(), b.pixmap().pixels(), "ワーカーが落ち着いた後の絵は呼び手のスレッドと同じ: step " + step);
            }
            assertEquals(caller.focusedId(), worker.focusedId());
        } finally {
            caller.close();
            worker.close();
        }
    }
}
