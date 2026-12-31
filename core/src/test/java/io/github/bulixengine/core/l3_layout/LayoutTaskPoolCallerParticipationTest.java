package io.github.bulixengine.core.l3_layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * BX-099: 並列区間を始めた呼び出し側のスレッドも仕事を取る（以前は {@code ForkJoinPool.invoke} で待つだけだった）。
 * どの番号も 1 回だけ実行されること・呼び出し側が実際に加わること・入れ子で再び配らないこと・例外が呼び出し側へ伝わることを、
 * 本番の入口 {@link LayoutTaskPool#forEachIndex}（ソフトウェア描画のタイル）で確かめる。
 */
class LayoutTaskPoolCallerParticipationTest {

    @BeforeEach
    void fourWorkers() {
        LayoutTaskPool.setWorkerThreads(4);
    }

    @AfterEach
    void restore() {
        LayoutTaskPool.setWorkerThreads(LayoutTaskPool.defaultThreads());
    }

    /** 少し時間の掛かる仕事（ワーカーが起きる前に呼び出し側が番号を取れる程度）。 */
    private static long spin(int i) {
        long x = i;
        for (int k = 0; k < 20_000; k++) x = x * 6364136223846793005L + 1442695040888963407L;
        return x;
    }

    @Test
    void everyIndexRunsOnceAndTheCallerTakesAShare() {
        int n = 2_000;
        AtomicIntegerArray runs = new AtomicIntegerArray(n);
        Thread caller = Thread.currentThread();
        AtomicInteger onCaller = new AtomicInteger();
        Set<Thread> threads = ConcurrentHashMap.newKeySet();
        long[] sink = new long[1];
        // 2 コアの CI では、ワーカーが起きる前に呼び出し側が全部を終えることも、逆にワーカーが全部を取って呼び出し側が
        // 1 件も取れないこともあった。どちらも 1 件取ったら、相手が 1 件取るまで（最長 5 秒）待つ。片方が加わらなければ
        // 待ち切って下の検査で赤になる（時間ではなく、加わったかどうかで判定する）。
        CountDownLatch callerJoined = new CountDownLatch(1), workerJoined = new CountDownLatch(1);
        LayoutTaskPool.forEachIndex(n, i -> {
            runs.incrementAndGet(i);
            threads.add(Thread.currentThread());
            boolean onCallerThread = Thread.currentThread() == caller;
            if (onCallerThread) onCaller.incrementAndGet();
            (onCallerThread ? callerJoined : workerJoined).countDown();
            try {
                (onCallerThread ? workerJoined : callerJoined).await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            sink[0] ^= spin(i);
        });
        for (int i = 0; i < n; i++) assertEquals(1, runs.get(i), "index " + i);
        assertTrue(onCaller.get() > 0, "呼び出し側のスレッドも仕事を取る");
        assertTrue(threads.size() >= 2, "ワーカーも加わる: " + threads.size());
        assertFalse(LayoutTaskPool.inWorker(), "区間を抜けたら呼び出し側は仕事中ではない");
    }

    @Test
    void callerCountsAsInsideATaskSoNestedCallsRunInline() {
        Thread caller = Thread.currentThread();
        AtomicInteger nestedOnCaller = new AtomicInteger();
        AtomicInteger callerSawInWorker = new AtomicInteger();
        LayoutTaskPool.resetParallelDispatchCount();
        LayoutTaskPool.forEachIndex(256, i -> {
            Thread self = Thread.currentThread();
            assertTrue(LayoutTaskPool.inWorker(), "区間の中は（呼び出し側でも）仕事中");
            if (self == caller) callerSawInWorker.incrementAndGet();
            // 入れ子の区間は配らずに、その場で実行される
            LayoutTaskPool.forEachIndex(64, j -> {
                if (Thread.currentThread() != self) throw new AssertionError("入れ子の区間が別のスレッドへ配られた");
                if (self == caller) nestedOnCaller.incrementAndGet();
            });
            spin(i);
        });
        assertEquals(1, LayoutTaskPool.parallelDispatchCount(), "外側の 1 回だけ配る");
        assertTrue(callerSawInWorker.get() > 0);
        assertEquals(callerSawInWorker.get() * 64, nestedOnCaller.get());
    }

    @Test
    void failureReachesTheCallerAndThePoolStaysUsable() {
        IllegalStateException boom = new IllegalStateException("boom");
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> LayoutTaskPool.forEachIndex(1_000, i -> {
                    spin(i);
                    if (i == 777) throw boom;
                }));
        assertSame(boom, thrown);
        assertFalse(LayoutTaskPool.inWorker(), "失敗しても呼び出し側の印は外れる");
        AtomicInteger sum = new AtomicInteger();
        LayoutTaskPool.forEachIndex(1_000, i -> sum.addAndGet(i));
        assertEquals(999 * 1_000 / 2, sum.get());
    }
}
