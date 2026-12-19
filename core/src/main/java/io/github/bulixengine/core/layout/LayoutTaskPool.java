package io.github.bulixengine.core.layout;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 独立した兄弟部分木（再スタイル・測定・配置・変更マーク・後片付け）を並列実行するための共通プール。
 *
 * <p>池は呼んだスレッドの文脈（ビュー）のエンジンが持つ {@link LayoutWorkers}（計画書 PUBLIC_API_DESIGN の M6f-2。{@code BulixEngine.builder()
 * .workerThreads(n)}）。エンジンの外（global の文脈。MOD と単体の試験）はプロセスの既定の池で、ワーカー数はホストが {@link #setWorkerThreads}
 * で決める（1 なら直列。結果はワーカー数に依らない）。エンジンの本体はシステムプロパティを読まない: {@code -Dbulix.threads=N} を読むのは
 * ホスト（MOD）と計測の入口だけ（M3b-4.31）。ソフトウェア描画のタイル実行（{@link #forEachIndex}）も同じ池を使う。</p>
 */
public final class LayoutTaskPool {

    /** プールのワーカー。入れ子の再フォークを防ぐ判定（{@link #inWorker}）は、プールを作り直しても効くようこの型で見る。 */
    private static final class Worker extends ForkJoinWorkerThread {
        Worker(ForkJoinPool pool) {
            super(pool);
            setName("bulix-worker-" + getPoolIndex());
            setDaemon(true);
        }
    }

    /** 最初に使うときに作る（ホストが先に {@link #setWorkerThreads} を呼べばその数で作り、既定の池を作ってから作り直さない）。 */
    private static volatile ForkJoinPool pool;
    private static final AtomicLong PARALLEL_DISPATCHES = new AtomicLong();

    private LayoutTaskPool() {}

    /**
     * 既定のワーカー数（論理コア数 − 1）。ゲームなど他の処理とコアを分け合うホストは {@link #setWorkerThreads} で変える。
     */
    public static int defaultThreads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    }

    private static ForkJoinPool pool() {
        LayoutWorkers scoped = scope.workers();
        if (scoped != null) return scoped.pool();
        ForkJoinPool p = pool;
        if (p != null) return p;
        synchronized (LayoutTaskPool.class) {
            if (pool == null) pool = createPool(defaultThreads());
            return pool;
        }
    }

    static ForkJoinPool createPool(int threads) {
        return new ForkJoinPool(Math.max(1, threads), Worker::new, null, false);
    }

    /**
     * ワーカー数を実行時に変える（レイアウトの並列実行とソフトウェア描画のタイル実行の両方に効く）。1 以下なら直列。
     * 結果（箱の木・表示リスト・画素）はワーカー数に依らない。進行中のフレームが無いときに呼ぶこと。
     */
    public static synchronized void setWorkerThreads(int threads) {
        int n = Math.max(1, threads);
        ForkJoinPool old = pool;
        if (old != null && old.getParallelism() == n) return;
        pool = createPool(n);
        if (old != null) old.shutdown();
    }

    /** 推奨されるワーカー並列数（呼んだスレッドの文脈のエンジンの池。エンジンの外はプロセスの既定の池）。 */
    public static int workerCount() {
        return Math.max(1, pool().getParallelism());
    }

    /** 並列プールへディスパッチした累計回数（テスト・計測用）。 */
    public static long parallelDispatchCount() {
        return PARALLEL_DISPATCHES.get();
    }

    public static void resetParallelDispatchCount() {
        PARALLEL_DISPATCHES.set(0);
    }

    /** 呼び出し側のスレッドが、並列区間の仕事を自分でも取って実行している最中か（{@link #runShared}）。 */
    private static final ThreadLocal<boolean[]> CALLER_IN_TASK = ThreadLocal.withInitial(() -> new boolean[1]);

    /**
     * 現在のスレッドが並列区間の仕事を実行中か（ネストした再フォークを防ぐ）。プールのワーカーに加えて、
     * 並列区間を始めて自分も仕事を取っている呼び出し側のスレッドも真。
     */
    public static boolean inWorker() {
        Thread t = Thread.currentThread();
        return t instanceof Worker || CALLER_IN_TASK.get()[0];
    }

    /**
     * {@code [0, count)} の各番号を、互いに独立な仕事として並列（ワーカーが 2 本以上で、呼び出し元がワーカーでないとき）または
     * 直列に実行する。件数のしきい値は設けない（呼び出し側が「並列にする価値がある」と判断済みの仕事用。ソフトウェア描画のタイル）。
     */
    public static void forEachIndex(int count, IntConsumer task) {
        forEachIndex(count, Integer.MAX_VALUE, task);
    }

    /**
     * {@link #forEachIndex(int, IntConsumer)} と同じだが、呼び出し側のスレッドを含めて {@code maxThreads} 本までで分け合う（起こすワーカーを
     * {@code maxThreads − 1} 本に絞る。帯域で頭打ちになる画素の塗りが、使わないワーカーを起こして待ちを空回りさせない。M3g-4 ④）。
     */
    public static void forEachIndex(int count, int maxThreads, IntConsumer task) {
        if (count <= 0) return;
        ForkJoinPool p = pool();
        if (count == 1 || p.getParallelism() <= 1 || maxThreads <= 1 || inWorker()) {
            for (int i = 0; i < count; i++) task.accept(i);
            return;
        }
        runShared(p, count, Math.min(p.getParallelism(), maxThreads - 1), task);
    }

    /** 呼び出したスレッドの文脈（ビュー）の口。 */
    public interface Scope {
        /** 文脈を捕まえて、ワーカーでその文脈の中で仕事を実行する包みを返す。global なら null（包まない）。 */
        Consumer<Runnable> capture();

        /** 文脈のエンジンの作業スレッドの池。エンジンの外（global）なら null（プロセスの既定の池）。 */
        LayoutWorkers workers();
    }

    private static final Scope NO_SCOPE = new Scope() {
        @Override public Consumer<Runnable> capture() { return null; }
        @Override public LayoutWorkers workers() { return null; }
    };

    private static volatile Scope scope = NO_SCOPE;

    /** 文脈の口を結ぶ（{@code EngineContext} が 1 回だけ呼ぶ）。 */
    public static void bindScope(Scope s) {
        scope = s == null ? NO_SCOPE : s;
    }

    /** 並列区間 1 回分の共有状態。仕事の番号を先着で配り、加わったヘルパーが全員抜けるのを呼び出し側が待つ。 */
    private static final class SharedRun implements Runnable {
        private final int chunks;
        private final Consumer<Runnable> scopeRunner;
        private final IntConsumer chunkBody;
        private final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        /** 仕事を取りに入って、まだ抜けていないヘルパーの数。 */
        private final java.util.concurrent.atomic.AtomicInteger active = new java.util.concurrent.atomic.AtomicInteger();
        private final Thread caller;
        private volatile Throwable failure;

        SharedRun(int chunks, Consumer<Runnable> scopeRunner, IntConsumer chunkBody, Thread caller) {
            this.chunks = chunks;
            this.scopeRunner = scopeRunner;
            this.chunkBody = chunkBody;
            this.caller = caller;
        }

        /** ヘルパー（プールのワーカー）側。仕事を取る前に必ず {@link #active} を増やす（呼び出し側の待ちの条件）。 */
        @Override
        public void run() {
            active.incrementAndGet();
            try {
                work();
            } finally {
                if (active.decrementAndGet() == 0) java.util.concurrent.locks.LockSupport.unpark(caller);
            }
        }

        void work() {
            int c;
            while (failure == null && (c = next.getAndIncrement()) < chunks) {
                final int chunk = c;
                try {
                    if (scopeRunner != null) scopeRunner.accept(() -> chunkBody.accept(chunk));
                    else chunkBody.accept(chunk);
                } catch (Throwable t) {
                    if (failure == null) failure = t;
                }
            }
        }

        /**
         * 呼び出し側が自分の取り分を終えた後に、仕事を持っているヘルパーが抜けるまで待つ。ここに来た時点で番号は配り終えている
         * （{@link #next} が {@link #chunks} 以上）。番号を取ったヘルパーは取る前に {@link #active} を増やしているので、
         * 0 を見たら残りの仕事は無い。まだ始まっていないヘルパーは、後で始まっても番号を取れずに抜ける。
         */
        void awaitHelpers() {
            int spins = 0;
            while (active.get() != 0) {
                if (++spins < 2_000) Thread.onSpinWait();
                else java.util.concurrent.locks.LockSupport.parkNanos(this, 50_000L);
            }
        }
    }

    /**
     * {@code chunks} 個の仕事を、プールのワーカーと呼び出し側のスレッドで先着順に分け合う。以前は {@code ForkJoinPool.invoke}
     * で、呼び出し側（ホストの描画スレッド）は区間の間ずっと待つだけだった（B11: ワーカー 4 本の varied-2000 `fontsize` で
     * main の標本の 7 割が待ち）。結果は誰がどの番号を実行しても同じ（番号ごとに独立な仕事だけを渡すこと）。
     */
    private static void runShared(ForkJoinPool p, int chunks, int maxHelpers, IntConsumer chunkBody) {
        PARALLEL_DISPATCHES.incrementAndGet();
        // 呼び出したスレッドの面の文脈をここで捕まえてワーカーへ引き継ぐ（A13。ワーカーが global を見て面の置換要素・書体・解析の上限を
        // 取り違えない）
        SharedRun run = new SharedRun(chunks, scope.capture(), chunkBody, Thread.currentThread());
        int helpers = Math.min(maxHelpers, chunks - 1);
        for (int i = 0; i < helpers; i++) p.execute(run);
        boolean[] flag = CALLER_IN_TASK.get();
        flag[0] = true;
        try {
            run.work();
        } finally {
            flag[0] = false;
        }
        run.awaitHelpers();
        Throwable t = run.failure;
        if (t instanceof RuntimeException re) throw re;
        if (t instanceof Error e) throw e;
        if (t != null) throw new java.util.concurrent.CompletionException(t);
    }
}
