package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.UserErrors;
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
 * M3f-6: 論理のスレッド {@link LogicLoop}（計画書 §3.5c ①②・決定 CE）。入れた仕事は入れた順に 1 つずつ動き、仕事の中から入れた仕事は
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
