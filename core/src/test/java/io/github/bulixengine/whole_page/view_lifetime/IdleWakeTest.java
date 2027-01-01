package io.github.bulixengine.whole_page.view_lifetime;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-338（計画書 §3.6・決定 DK）: フレームの要否の照会は論理のスレッドに仕事を作らない。静止後の照会は 100 回とも偽で、照会による仕事の
 * 追加と起こす知らせは 0。タイマーは期限の前に起こさず、期限に起こして 1 回だけ動く。入力を入れた直後は、論理のスレッドが動く前から真。
 * ほかのスレッドが入れた仕事は、片付けたときに眠っている側を起こす。呼び手のスレッドで回す論理とワーカーで、答えの並びは同じ。
 * 時刻は {@link Clock.Manual}。ワーカーの完了は知らせで待ち、実時間を眠らない。
 */
class IdleWakeTest {
    private static final String IDLE = "<html><body style='margin:0'><p id='p'>idle</p>"
            + "<div id='b' style='width:40px;height:40px;background:#f00'></div></body></html>";

    /** 論理のスレッドの仕事が全て片付くまで待つ（ワーカーなら最後に入れた仕事の終わりの知らせで待つ）。 */
    private static void settle(Host x) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        x.h().post(() -> done.complete(null));
        done.orTimeout(10, TimeUnit.SECONDS).join();
        LogicLoop.Stats s;
        long spins = 0;
        while ((s = x.loop().stats()).queued() > 0 || x.loop().busy()) { // 知らせの後に印を下ろすまで
            if (++spins > 2_000_000_000L) throw new IllegalStateException("片付かない: " + s);
            Thread.onSpinWait();
        }
    }

    /** 試験のビューとその論理のスレッド（測りを読む）。 */
    private record Host(StandaloneHost h, LogicLoop loop) {}

    private static Host host(boolean worker, String html) {
        LogicLoop loop = worker ? LogicLoop.worker("idle-wake-test") : new LogicLoop(LogicLoop.CALLER);
        return new Host(new StandaloneHost(html, 120, 80, FontResolver.FALLBACK, loop), loop);
    }

    /** フレームを進めて落ち着かせる（要らなくなるまで。最大 20 回）。 */
    private static long calm(Host x, SoftwareRenderBackend be, long t) {
        x.h().frame(t += 16, be, true);
        settle(x);
        for (int i = 0; i < 20; i++) {
            x.h().frame(t += 16, be, false);
            settle(x);
            if (!x.h().needsFrame()) return t;
        }
        fail("落ち着かない");
        return t;
    }

    @Test
    void aHundredIdleQueriesAreFalseAddNoWorkAndWakeNobodyOnTheCallerThread() {
        aHundredIdleQueriesAreFalseAddNoWorkAndWakeNobody(false);
    }

    @Test
    void aHundredIdleQueriesAreFalseAddNoWorkAndWakeNobodyOnAWorker() {
        aHundredIdleQueriesAreFalseAddNoWorkAndWakeNobody(true);
    }

    private static void aHundredIdleQueriesAreFalseAddNoWorkAndWakeNobody(boolean worker) {
        Host x = host(worker, IDLE);
        StandaloneHost h = x.h();
        AtomicInteger wakes = new AtomicInteger();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            calm(x, be, 1000);
            h.onWake(wakes::incrementAndGet);
            LogicLoop.Stats before = x.loop().stats();
            int trues = 0;
            for (int i = 0; i < 100; i++) {
                if (h.needsFrame()) trues++;
                assertEquals(Double.POSITIVE_INFINITY, h.untilWakeMs(), "何も待っていなければ知らせが来るまで眠ってよい");
                h.imeCursorRect(); // 窓が毎回聞く答えも仕事を入れない
                h.focusedId();
                h.isPointerOverUi(10, 10);
            }
            LogicLoop.Stats after = x.loop().stats();
            assertEquals(0, trues, "静止後の照会は全て偽");
            assertEquals(before.processed(), after.processed(), "照会で論理のスレッドに仕事を入れない");
            assertEquals(0, after.queued());
            assertEquals(0, after.pendingWork());
            assertEquals(0, wakes.get(), "静止した画面は誰も起こさない");
        } finally {
            h.close();
        }
    }

    @Test
    void aTimerWakesAtItsDeadlineNotBeforeAndRunsOnceOnTheCallerThread() {
        aTimerWakesAtItsDeadlineNotBeforeAndRunsOnce(false);
    }

    @Test
    void aTimerWakesAtItsDeadlineNotBeforeAndRunsOnceOnAWorker() {
        aTimerWakesAtItsDeadlineNotBeforeAndRunsOnce(true);
    }

    /** 単体の窓（StandaloneViewer・デモ）でも、文書の公開の Window のタイマーがビューの時計で動く（ブロックの見本で見つけた）。 */
    @Test
    void theDocumentWindowTimersWorkWithoutAnEngineSurface() {
        Host x = host(false, IDLE);
        StandaloneHost h = x.h();
        Clock.Manual clock = new Clock.Manual();
        AtomicInteger fired = new AtomicInteger();
        List<Throwable> errors = new ArrayList<>();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            h.clock(clock);
            long t = calm(x, be, 1000);
            h.post(() -> {
                try {
                    int id = h.document().getDefaultView().setInterval(fired::incrementAndGet, 100);
                    h.document().getDefaultView().setTimeout(() -> h.document().getDefaultView().clearInterval(id), 250);
                } catch (RuntimeException e) {
                    errors.add(e);
                }
            });
            settle(x);
            assertEquals(List.of(), errors);
            for (int i = 0; i < 5; i++) {
                clock.advanceMillis(100);
                h.frame(t += 16, be, false);
                settle(x);
            }
            assertEquals(2, fired.get(), "100 ms ごとに 2 回動き、250 ms で止まる");
        } finally {
            h.close();
        }
    }

    private static void aTimerWakesAtItsDeadlineNotBeforeAndRunsOnce(boolean worker) {
        Host x = host(worker, IDLE);
        StandaloneHost h = x.h();
        Clock.Manual clock = new Clock.Manual();
        AtomicInteger fired = new AtomicInteger();
        List<Long> firedAt = new ArrayList<>();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            h.clock(clock);
            long t = calm(x, be, 1000);
            h.post(() -> h.timers().setTimeout(() -> {
                fired.incrementAndGet();
                firedAt.add(clock.millis());
            }, 500));
            settle(x);
            long start = clock.millis();
            long processed = x.loop().stats().processed();
            assertFalse(h.needsFrame(), "期限の前は起こさない");
            assertEquals(500, h.untilWakeMs(), "期限まで眠ってよい");
            clock.advanceMillis(499);
            assertFalse(h.needsFrame(), "1 ms 前でも起こさない（早発しない）");
            assertEquals(1, h.untilWakeMs());
            assertEquals(processed, x.loop().stats().processed(), "期限を待つ間の照会は仕事を入れない");
            h.frame(t += 16, be, false); // 期限の前のフレームでも動かない
            settle(x);
            assertEquals(0, fired.get(), "期限の前に動かない");
            clock.advanceMillis(1);
            assertTrue(h.needsFrame(), "期限に起こす（未発火にしない）");
            assertEquals(0, h.untilWakeMs());
            h.frame(t += 16, be, false);
            settle(x);
            assertEquals(1, fired.get(), "期限のフレームで 1 回だけ動く");
            assertEquals(List.of(start + 500), firedAt);
            h.frame(t += 16, be, false);
            settle(x);
            assertFalse(h.needsFrame(), "動いた後は静止に戻る");
            assertEquals(Double.POSITIVE_INFINITY, h.untilWakeMs());
            assertEquals(1, fired.get());
        } finally {
            h.close();
        }
    }

    @Test
    void inputIsSeenAtOnceEvenBeforeTheWorkerRunsIt() throws Exception {
        Host x = host(true, IDLE);
        StandaloneHost h = x.h();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            calm(x, be, 1000);
            CountDownLatch gate = new CountDownLatch(1), entered = new CountDownLatch(1);
            h.post(() -> {
                entered.countDown();
                try {
                    assertTrue(gate.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            assertTrue(entered.await(10, TimeUnit.SECONDS));
            assertTrue(h.needsFrame(), "片付けていない仕事があれば真");
            h.mouseMove(10, 10);
            assertTrue(h.needsFrame(), "入れた入力は論理のスレッドが動く前から見える（取りこぼさない）");
            gate.countDown();
            settle(x);
        } finally {
            h.close();
        }
    }

    @Test
    void workFromAnotherThreadWakesTheSleeperAndIsSeenAfterwards() throws Exception {
        Host x = host(true, IDLE);
        StandaloneHost h = x.h();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            long t = calm(x, be, 1000);
            CountDownLatch woke = new CountDownLatch(1);
            h.onWake(woke::countDown);
            assertFalse(h.needsFrame());
            Thread other = new Thread(() -> h.post(() -> h.root().getNodeById("b").setAttribute("style", "width:60px;height:40px")));
            other.start();
            other.join();
            assertTrue(woke.await(10, TimeUnit.SECONDS), "片付けたら眠っている側を起こす（知らせを失わない）");
            assertTrue(h.needsFrame(), "起きた側には変更が見える");
            h.frame(t += 16, be, false);
            settle(x);
            h.frame(t += 16, be, false);
            assertFalse(h.needsFrame());
        } finally {
            h.close();
        }
    }

    @Test
    void callerAndWorkerGiveTheSameAnswersForTheSameSteps() {
        assertEquals(answers(false), answers(true));
    }

    private static List<String> answers(boolean worker) {
        Host x = host(worker, IDLE);
        StandaloneHost h = x.h();
        Clock.Manual clock = new Clock.Manual();
        List<String> out = new ArrayList<>();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            h.clock(clock);
            long t = calm(x, be, 1000);
            out.add("idle " + h.needsFrame() + " " + h.untilWakeMs());
            h.post(() -> h.timers().setTimeout(() -> { }, 300));
            settle(x);
            out.add("timer " + h.needsFrame() + " " + h.untilWakeMs());
            clock.advanceMillis(300);
            out.add("due " + h.needsFrame() + " " + h.untilWakeMs());
            h.frame(t += 16, be, false);
            settle(x);
            h.frame(t += 16, be, false);
            settle(x);
            out.add("ran " + h.needsFrame() + " " + h.untilWakeMs());
            h.post(() -> h.timers().requestAnimationFrame(ts -> { }));
            settle(x);
            out.add("raf " + h.needsFrame());
            h.frame(t += 16, be, false);
            settle(x);
            h.frame(t += 16, be, false);
            settle(x);
            out.add("after " + h.needsFrame());
        } finally {
            h.close();
        }
        return out;
    }

    @Test
    void closingLeavesNoWorkNoTimersAndNoWakesOnTheCallerThread() {
        closingLeavesNoWorkNoTimersAndNoWakes(false);
    }

    @Test
    void closingLeavesNoWorkNoTimersAndNoWakesOnAWorker() {
        closingLeavesNoWorkNoTimersAndNoWakes(true);
    }

    private static void closingLeavesNoWorkNoTimersAndNoWakes(boolean worker) {
        Host x = host(worker, IDLE);
        StandaloneHost h = x.h();
        AtomicInteger wakes = new AtomicInteger();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(120, 80)) {
            calm(x, be, 1000);
            h.post(() -> h.timers().setTimeout(() -> { }, 60_000));
            settle(x);
            h.onWake(wakes::incrementAndGet);
        }
        h.close();
        LogicLoop.Stats s = x.loop().stats();
        assertEquals(0, s.pendingWork(), "閉じた後に仕事が残らない");
        assertEquals(0, s.queued());
        assertEquals(0, wakes.get(), "閉じるときに眠っている側を起こさない（口は先に外す）");
        assertTrue(h.timers().isEmpty(), "待っていたタイマーも捨てる");
    }
}
