package io.github.bulixengine.core.l5_host.live_view.loop_and_timers;

import io.github.bulixengine.test_support.ThreadWaits;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-273: 論理のスレッド {@link LogicLoop}（計画書 §3.5c ①②・決定 CE）。入れた仕事は入れた順に 1 つずつ動き、仕事の中から入れた仕事は
 * 今の仕事の後に動く。呼び手のスレッドで回す実行器では入れた呼び手が片付けてから戻り、答えも論理の側のもの。ワーカーでは呼び手は待たず、
 * 答えは確定したフレームの側から返る。待つのは仕事の終わりの知らせだけで、実時間を眠って待たない。
 */
class LogicLoopTest {

    @Test
    void callerThreadLoopRunsTasksInlineInOrderAndDefersNestedPosts() {
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER);
        List<String> seen = new ArrayList<>();
        loop.post(() -> {
            seen.add("a");
            assertTrue(loop.onLogicThread(), "仕事の中は論理のスレッド");
            loop.post(() -> seen.add("nested"));
            seen.add("a-end");
        });
        loop.post(() -> seen.add("b"));
        assertEquals(List.of("a", "a-end", "nested", "b"), seen, "入れ子にせず、入れた順に動く");
        assertFalse(loop.onLogicThread(), "片付けた後は論理のスレッドではない");
        assertFalse(loop.busy());
        assertEquals(42, loop.answer(() -> 42, () -> -1), "呼び手のスレッドで回すと論理の側が答える");
    }

    @Test
    void callerThreadFailureIsRethrownAndTheLoopKeepsWorking() {
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER);
        assertThrows(IllegalStateException.class, () -> loop.post(() -> { throw new IllegalStateException("boom"); }));
        List<String> seen = new ArrayList<>();
        loop.post(() -> seen.add("after"));
        assertEquals(List.of("after"), seen, "投げた後も次の仕事は動く");
    }

    @Test
    void workerRunsTasksOffTheCallerThreadInOrderAndAnswersFromTheFrameWhileBusy() throws Exception {
        LogicLoop loop = LogicLoop.worker("logic-loop-test");
        try {
            CountDownLatch gate = new CountDownLatch(1);
            AtomicReference<Thread> worker = new AtomicReference<>();
            List<Integer> order = java.util.Collections.synchronizedList(new ArrayList<>());
            loop.post(() -> {
                worker.set(Thread.currentThread());
                try {
                    assertTrue(gate.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                order.add(0);
            });
            for (int i = 1; i <= 50; i++) {
                int n = i;
                loop.post(() -> order.add(n));
            }
            assertTrue(loop.busy(), "仕事が待っている");
            assertEquals("frame", loop.answer(() -> "logic", () -> "frame"), "ワーカーが塞がっている間は待たずに確定したフレームから答える");
            gate.countDown();
            CompletableFuture<Thread> done = new CompletableFuture<>();
            loop.post(() -> done.complete(Thread.currentThread()));
            Thread ran = done.get(10, TimeUnit.SECONDS);
            assertSame(worker.get(), ran, "仕事は全てワーカーの 1 本で動く");
            assertNotSame(Thread.currentThread(), ran);
            List<Integer> expected = new ArrayList<>();
            for (int i = 0; i <= 50; i++) expected.add(i);
            assertEquals(expected, order, "入れた順に動く");
        } finally {
            loop.close(1000);
        }
    }
    /** 答えを読んでいるスレッドは、その間に入った仕事を引き受けない: 入れたスレッドが、読み終わるのを待って、自分で動かしてから戻る（不具合 73）。 */
    @Test
    void workPostedWhileAnotherThreadReadsAnAnswerRunsOnThePostingThread() throws Exception {
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER);
        CountDownLatch reading = new CountDownLatch(1), go = new CountDownLatch(1);
        CompletableFuture<String> answer = CompletableFuture.supplyAsync(() -> loop.read(() -> {
            reading.countDown();
            ThreadWaits.awaitUninterruptibly(go);
            return "logic";
        }, () -> "published"));
        assertTrue(reading.await(10, TimeUnit.SECONDS));
        AtomicReference<Thread> ran = new AtomicReference<>();
        CompletableFuture<Boolean> interruptKept = new CompletableFuture<>();
        Thread poster = new Thread(() -> {
            loop.post(() -> ran.set(Thread.currentThread()));
            interruptKept.complete(Thread.currentThread().isInterrupted() && ran.get() == Thread.currentThread());
        });
        poster.start();
        ThreadWaits.waitUntilParked(poster);
        poster.interrupt(); // 割り込まれても、仕事を残して戻らない
        ThreadWaits.waitUntilParked(poster);
        assertEquals("published", loop.read(() -> "logic", () -> "published"), "仕事が待つ間は、次の問いが割り込まない");
        assertEquals(null, ran.get());
        go.countDown();
        assertEquals("logic", answer.get(10, TimeUnit.SECONDS));
        assertTrue(interruptKept.get(10, TimeUnit.SECONDS), "入れたスレッドで動き、割り込みの印は残る");
        assertFalse(loop.busy());
    }

    /** 答えを読む途中で自分が入れた仕事は、読み終えた後に、そのスレッドが動かす（自分を待って止まらない）。 */
    @Test
    void workPostedFromInsideAnAnswerRunsAfterIt() {
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER);
        List<String> seen = new ArrayList<>();
        assertEquals(7, loop.read(() -> {
            loop.post(() -> seen.add("posted"));
            seen.add("read");
            return 7;
        }, () -> -1));
        assertEquals(List.of("read", "posted"), seen);
        assertFalse(loop.busy());
    }

    /** 置いた知らせは論理の側を動かさず、次の仕事の前に、置いた順に 1 度だけ読まれる。同じ種類は最後のものだけが効く。 */
    @Test
    void noticesWaitForTheNextWorkAndOnlyTheLastOfAKindCounts() {
        List<Throwable> reported = new ArrayList<>();
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER, UserErrors.to(r -> reported.add(r.error())));
        List<String> seen = new ArrayList<>();
        IllegalStateException boom = new IllegalStateException("boom");
        assertTrue(loop.leave("size", () -> seen.add("size 1")));
        assertTrue(loop.leave("redraw", () -> { throw boom; }));
        assertTrue(loop.leave("size", () -> seen.add("size 2")));
        assertTrue(loop.noticed());
        assertEquals(1, loop.read(() -> 1, () -> 0), "読むだけの問いは、知らせを読まない");
        assertEquals(List.of(), seen);
        assertEquals(0, loop.pendingWork(), "仕事には数えない");
        loop.post(() -> {
            seen.add("work");
            assertFalse(loop.leave("late", () -> seen.add("late")), "論理の側の仕事の中からは、今の仕事の後に動く");
            loop.post(() -> seen.add("next"));
        });
        assertEquals(List.of("size 2", "work", "late", "next"), seen);
        assertEquals(List.of(boom), reported, "知らせの失敗は、関わらない仕事を止めない");
        assertFalse(loop.noticed());
        loop.leave("size", () -> seen.add("size 3"));
        assertEquals(3, loop.answer(() -> seen.size() - 2, () -> -1), "答えを返す入力も、先に知らせを読む");
    }

    /** ワーカーでは、知らせも入れた順に動く（手動の時計のビューの答えが、スレッドの速さに依らない）。 */
    @Test
    void onAWorkerNoticesKeepTheirPlaceInTheQueue() throws Exception {
        LogicLoop loop = LogicLoop.worker("logic-loop-test");
        try {
            CountDownLatch gate = new CountDownLatch(1);
            List<String> seen = java.util.Collections.synchronizedList(new ArrayList<>());
            loop.post(() -> ThreadWaits.awaitUninterruptibly(gate));
            loop.post(() -> seen.add("before"));
            assertFalse(loop.leave("size", () -> seen.add("size 1")));
            loop.post(() -> seen.add("between"));
            assertFalse(loop.leave("size", () -> seen.add("size 2")));
            CompletableFuture<Void> done = new CompletableFuture<>();
            loop.post(() -> done.complete(null));
            gate.countDown();
            done.get(10, TimeUnit.SECONDS);
            assertEquals(List.of("before", "size 1", "between", "size 2"), seen);
        } finally {
            loop.close(1000);
        }
    }

    /** 片付け終えてから印を下ろすまでの間に入った仕事は、ワーカーが自分で続きを片付ける。その失敗も報告する（前はワーカーのスレッドへ投げ、誰にも届かなかった）。 */
    @Test
    void aFailureInWorkThatArrivesAtTheEndOfADrainIsReported() throws Exception {
        CompletableFuture<Throwable> reported = new CompletableFuture<>();
        LogicLoop loop = LogicLoop.worker("logic-loop-test", UserErrors.to(r -> reported.complete(r.error())));
        try {
            IllegalStateException boom = new IllegalStateException("boom");
            boolean[] once = {false};
            loop.afterDrain(() -> {
                if (once[0]) return;
                once[0] = true;
                loop.post(() -> { throw boom; });
            });
            loop.post(() -> { });
            assertSame(boom, reported.get(10, TimeUnit.SECONDS));
        } finally {
            loop.close(1000);
        }
    }
}
