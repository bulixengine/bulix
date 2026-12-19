package io.github.bulixengine.core.layout;

import java.util.concurrent.ForkJoinPool;

/**
 * エンジンが持つ作業スレッドの池（計画書 PUBLIC_API_DESIGN の M6f-2。{@code BulixEngine.builder().workerThreads(n)}）。ビューの文脈
 * （{@code HostServices#workers}）が差し込み、{@link LayoutTaskPool} の並列の区間は呼んだスレッドの文脈の池で動く。エンジンを閉じるときに
 * {@link #close} で止める。並列の区間の結果はスレッドの数に依らない。
 */
public final class LayoutWorkers implements AutoCloseable {
    private final ForkJoinPool pool;

    public LayoutWorkers(int threads) {
        this.pool = LayoutTaskPool.createPool(threads);
    }

    ForkJoinPool pool() {
        return pool;
    }

    /** 並列の数（1 なら直列）。 */
    public int count() {
        return Math.max(1, pool.getParallelism());
    }

    /** 止める（実行中の区間は終わるまで動く）。2 度目からは何もしない。 */
    @Override
    public void close() {
        pool.shutdown();
    }
}
