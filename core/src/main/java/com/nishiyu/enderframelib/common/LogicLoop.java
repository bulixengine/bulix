package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.EngineContext;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 1 つのビューの論理のスレッド（M3f-6。計画書 §3.5c ①②・§1.17 の後の決定 CE）: DOM と {@code signal} の変更・イベントのハンドラ・タイマー・
 * 入力の振り分け・再スタイルとレイアウトとシーンの組み立て・同期のレイアウトの問いは、全てここに入れた仕事として 1 つずつ順に動く
 * （Web のメインスレッドに当たる）。仕事を動かすのはホストが渡す実行器で、窓のホストはワーカーのスレッド（{@link #worker}）を、テストと
 * 埋め込みは呼び手のスレッドで回す実行器（{@link #CALLER}）を渡す。経路はどちらも同じで、違うのは仕事がどのスレッドで動くかだけ。
 *
 * <p>入れた仕事は入れた順に、前の仕事が終わってから動く（実行器がスレッドを並べても重ならない）。仕事の中から入れた仕事は、今の仕事が
 * 終わった後に動く（入れ子にしない）。呼び手のスレッドで回すときは、入れた呼び手がそのまま全部を片付けてから戻る。仕事はビューを作った
 * ときの文脈（{@link EngineContext#current()}）の中で動く。</p>
 *
 * <p>状態は持たない（ビューの状態はビューに閉じる。static の可変の欄を持たない）。</p>
 */
public final class LogicLoop {
    /** 呼び手のスレッドで仕事を動かす実行器（テスト・埋め込み。入れた呼び手が論理のスレッドになる）。 */
    public static final Executor CALLER = Runnable::run;

    private final Executor executor;
    private final EngineContext context;
    /** 自分で作ったワーカー（閉じるときに止める）。ホストが渡した実行器なら null。 */
    private final ExecutorService owned;
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    /** 片付ける仕事が実行器に入っているか（入っている間は新しく入れない。仕事は 1 つずつ順に動く）。 */
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /** 今仕事を動かしているスレッド（論理のスレッド。動いていなければ null）。 */
    private volatile Thread running;
    /** ワーカーで動いた仕事が投げた例外の受け手（スレッドの既定の受け手。呼び手のスレッドで動いた仕事の例外は、入れた呼び手へ投げ直す）。 */
    private final Consumer<Throwable> errors;
    /** ワーカーで仕事を片付け終えるたびに呼ぶ（ホストが「まだ仕事が要るか」を描画の側へ公開する。呼び手のスレッドで回すときは、問いに論理の側が直に答えるので呼ばない）。 */
    private volatile Runnable afterDrain = () -> { };

    public LogicLoop(Executor executor) {
        this(executor, null);
    }

    private LogicLoop(Executor executor, ExecutorService owned) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.owned = owned;
        this.context = EngineContext.current();
        this.errors = e -> {
            Thread.UncaughtExceptionHandler h = Thread.getDefaultUncaughtExceptionHandler();
            if (h != null) h.uncaughtException(Thread.currentThread(), e);
            else e.printStackTrace();
        };
    }

    /** 名前 {@code name} のデーモンのワーカーのスレッド 1 本で動く論理のスレッド（{@link #close} で止める）。 */
    public static LogicLoop worker(String name) {
        ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
        return new LogicLoop(ex, ex);
    }

    /** ワーカーで仕事を片付け終えるたびに（論理のスレッドで）呼ぶ口を替える。 */
    void afterDrain(Runnable hook) {
        afterDrain = Objects.requireNonNull(hook, "hook");
    }

    /** 今のスレッドが論理のスレッドとして仕事を動かしている最中か。 */
    public boolean onLogicThread() {
        return running == Thread.currentThread();
    }

    /** 片付けていない仕事があるか（動いている最中を含む）。 */
    public boolean busy() {
        return scheduled.get() || !queue.isEmpty();
    }

    /** 仕事を入れる（どのスレッドからでもよい。入れた順に動く）。 */
    public void post(Runnable task) {
        queue.add(Objects.requireNonNull(task, "task"));
        schedule();
    }

    /**
     * 論理のスレッドの答えを待たずに聞く（決定 CE の ②）: 仕事 {@code logic} を入れ、呼び手が戻るまでに済んだ（論理のスレッドの上から呼んだ・
     * 呼び手のスレッドで回す実行器）ならその答えを、済んでいなければ {@code fromFrame}（ホストが描いている確定したフレームから答える）を返す。
     * 描画のスレッドは論理の側を待たない。
     */
    public <T> T answer(Supplier<T> logic, Supplier<T> fromFrame) {
        if (onLogicThread()) return logic.get();
        if (executor == CALLER && queue.isEmpty() && scheduled.compareAndSet(false, true)) {
            // 呼び手のスレッドで回す論理のスレッドが空いている: 呼び手がそのまま論理のスレッドになって答える（包みを作らない。順は入れたのと同じ）
            running = Thread.currentThread();
            T out;
            try {
                out = EngineContext.current() == context ? logic.get() : inContext(logic);
            } finally {
                running = null;
                scheduled.set(false);
            }
            if (!queue.isEmpty()) schedule(); // 答えの中から入れた仕事
            return out;
        }
        CompletableFuture<T> f = new CompletableFuture<>();
        post(() -> {
            try {
                f.complete(logic.get());
            } catch (RuntimeException | Error e) {
                f.completeExceptionally(e);
                throw e;
            }
        });
        return f.isDone() ? f.join() : fromFrame.get();
    }

    private void schedule() {
        if (!scheduled.compareAndSet(false, true)) return;
        Thread caller = Thread.currentThread();
        try {
            if (executor == CALLER) drain(caller); // 呼び手のスレッドで回す: 包みを作らずに片付ける
            else executor.execute(() -> drain(caller));
        } catch (RuntimeException e) {
            scheduled.set(false);
            throw e;
        }
    }

    private void drain(Thread caller) {
        boolean inline = Thread.currentThread() == caller;
        running = Thread.currentThread();
        Throwable failed = null;
        try {
            Runnable t;
            while ((t = queue.poll()) != null) {
                try {
                    run(t);
                } catch (Throwable e) {
                    if (inline) { // 呼び手のスレッドで動いた: 入れた呼び手へ投げ直す（残りの仕事は次に入れたときに動く）
                        failed = e;
                        break;
                    }
                    errors.accept(e);
                }
            }
            if (failed == null && !inline) afterDrain.run();
        } finally {
            running = null;
            scheduled.set(false);
        }
        if (failed != null) {
            if (failed instanceof RuntimeException r) throw r;
            if (failed instanceof Error err) throw err;
            throw new IllegalStateException(failed);
        }
        if (!queue.isEmpty()) schedule(); // 片付け終えてから印を下ろすまでの間に入った仕事
    }

    private <T> T inContext(Supplier<T> logic) {
        Object[] out = new Object[1];
        EngineContext.runWith(context, () -> out[0] = logic.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private void run(Runnable t) {
        if (EngineContext.current() == context) t.run();
        else EngineContext.runWith(context, t);
    }

    /**
     * 自分で作ったワーカーなら、入っている仕事を片付けてから止める（最大 {@code waitMs} ミリ秒待つ）。ホストが渡した実行器は止めない。
     */
    public void close(long waitMs) {
        if (owned == null) return;
        owned.shutdown();
        try {
            if (!owned.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) owned.shutdownNow();
        } catch (InterruptedException e) {
            owned.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
