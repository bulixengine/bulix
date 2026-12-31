package io.github.bulixengine.core.l5_host.live_view.loop_and_timers;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

/** 呼び手のスレッドで回す実行列で、ほかのスレッドが論理の側を動かしていても、待った仕事は戻る前に済んでいる。 */
class LogicLoopAwaitTest {
    /**
     * ほかのスレッドが片付け終えて印を下ろし、続きを取りに戻るまでの間に入れた仕事も待つ（BX-390。不具合 13 の残り）。以前の {@code busy()} は「片付けて
     * いる最中か」を先に、「列に残っているか」を後に読み、その間に取り出された仕事をどちらでも見落として、{@code stepLogic} がフレームの確定より先に戻った。
     * 列の {@code isEmpty()} を継ぎ目にして、その順を必ず起こす。
     */
    @Test
    void workTakenBetweenTheTwoReadsIsWaitedFor() throws Exception {
        LogicLoop loop = new LogicLoop(LogicLoop.CALLER);
        Thread waiter = Thread.currentThread();
        CountDownLatch drained = new CountDownLatch(1), posted = new CountDownLatch(1), lowered = new CountDownLatch(1);
        CountDownLatch asked = new CountDownLatch(1), started = new CountDownLatch(1);
        var field = LogicLoop.class.getDeclaredField("queue");
        field.setAccessible(true);
        field.set(loop, new ConcurrentLinkedQueue<Object>() {
            @Override public boolean isEmpty() {
                if (Thread.currentThread() == waiter) {
                    asked.countDown();
                    if (posted.getCount() == 0) pass(started); // 待つ側が列を読む直前に、ほかのスレッドが仕事を取り出して動かし始める
                } else if (posted.getCount() == 0 && lowered.getCount() > 0) {
                    lowered.countDown(); // 印を下ろした。続きを取りに行く前で止まる
                    pass(asked);
                }
                return super.isEmpty();
            }
        });
        loop.afterDrain(() -> {
            if (Thread.currentThread() == waiter || posted.getCount() == 0) return;
            drained.countDown();
            pass(posted);
        });
        Thread other = new Thread(() -> loop.post(() -> { }));
        other.start();
        pass(drained);
        boolean[] state = new boolean[2]; // 済んだか・待つ側が戻ったか
        loop.postFrame(() -> {
            started.countDown();
            while (waiter.getState() != Thread.State.WAITING) {
                synchronized (state) {
                    if (state[1]) return; // 待たずに戻ってしまった
                }
                Thread.onSpinWait();
            }
            synchronized (state) {
                state[0] = true;
            }
        });
        posted.countDown();
        pass(lowered);
        loop.awaitCaller();
        boolean ran;
        synchronized (state) {
            ran = state[0];
            state[1] = true;
        }
        other.join();
        assertTrue(ran, "仕事が済む前に戻った");
    }

    private static void pass(CountDownLatch at) {
        try {
            assertTrue(at.await(20, java.util.concurrent.TimeUnit.SECONDS), "順がそろわない");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
