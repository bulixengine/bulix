package io.github.bulixengine.core.l5_host.native_window;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Predicate;

/**
 * 窓のスレッドの外で物を 1 つ用意し、窓のスレッドへ渡す（BX-407B のエンジンとビュー・BX-407C の GPU の描画器）。用意したスレッドは、受け取られるか
 * 要らないと言われるまで待ち、要らなければ自分で片付ける: 途中でやめても、作りかけの物が残らない。{@link #close} は用意が終わるのを待つ。
 *
 * @param <T> 用意する物
 */
final class Preparation<T> implements AutoCloseable {
    /** 用意の仕事: 作った物を {@code handOver} に渡す。偽が返れば受け取られなかったので、仕事が自分で閉じる。 */
    @FunctionalInterface
    interface Work<T> {
        void run(Predicate<? super T> handOver) throws Exception;
    }

    private final CompletableFuture<T> made = new CompletableFuture<>();
    /** 受け取ったか（真）・要らないと言ったか（偽）。 */
    private final CompletableFuture<Boolean> wanted = new CompletableFuture<>();
    private final Thread thread;
    /** 渡した後（片付けるときを含む）の失敗。用意のスレッドが終わってから読む。 */
    private Throwable late;

    private Preparation(String name, Work<T> work, Runnable whenDone) {
        thread = new Thread(() -> {
            try {
                work.run(thing -> {
                    made.complete(thing);
                    whenDone.run();
                    return wanted.join();
                });
                if (made.completeExceptionally(new IllegalStateException("用意の仕事が何も渡さなかった"))) whenDone.run(); // 渡していれば何もしない
            } catch (Throwable t) {
                if (made.completeExceptionally(t)) whenDone.run();
                else late = t;
            }
        }, name);
        thread.setDaemon(true); // 呼んだスレッドのクラスローダーは引き継ぐ（資源を同じ場所から引く）
    }

    /** {@code work} を別のスレッド {@code name} で始める。用意できたか失敗したら、そのスレッドで {@code whenDone} を呼ぶ（眠っている窓の系を起こす）。 */
    static <T> Preparation<T> start(String name, Work<T> work, Runnable whenDone) {
        Preparation<T> p = new Preparation<>(name, work, whenDone);
        p.thread.start();
        return p;
    }

    /** {@link #start} の、作って渡すだけの形（受け取られなければ閉じる）。 */
    static <T extends AutoCloseable> Preparation<T> making(String name, Callable<T> make, Runnable whenDone) {
        return start(name, handOver -> {
            T thing = make.call();
            if (!handOver.test(thing)) thing.close();
        }, whenDone);
    }

    /** 用意できたか、失敗したか。 */
    boolean isDone() {
        return made.isDone();
    }

    /** 用意できて、受け取れるか（失敗したら偽のまま）。 */
    boolean isMade() {
        return made.isDone() && !made.isCompletedExceptionally();
    }

    /** 用意した物（まだなら待つ。持ち主は用意のスレッドのまま）。用意が失敗していれば、その例外をそのまま投げる。 */
    T value() {
        try {
            return made.join();
        } catch (CompletionException e) {
            throw rethrow(e.getCause());
        }
    }

    /** 用意した物の持ち主になる（{@link #value()} と同じく待ち・投げる）。 */
    T take() {
        T thing = value();
        wanted.complete(true);
        return thing;
    }

    /** 要らないと言う（用意のスレッドが片付ける。待たない）。受け取った後は何もしない。 */
    void refuse() {
        wanted.complete(false);
    }

    /** 用意が終わるのを待ち、失敗していればその例外（成功したなら null）。 */
    Throwable failureAtEnd() {
        try {
            made.join();
            return null;
        } catch (CompletionException e) {
            return e.getCause();
        }
    }

    /** 受け取っていなければ要らないと言い、用意のスレッドが（片付けて）終わるのを待つ。片付けの失敗は投げる。2 度目からは何もしない。 */
    @Override
    public void close() {
        refuse();
        boolean interrupted = false;
        while (true) {
            try {
                thread.join();
                break;
            } catch (InterruptedException e) {
                interrupted = true; // 作りかけの物を残して戻らない
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        Throwable t = late;
        late = null;
        if (t != null) throw rethrow(t);
    }

    /** 検査例外も包まずに {@code t} を投げる（用意の失敗は、同じスレッドで作ったときと同じ形で呼び手へ届く）。戻らない。 */
    static RuntimeException rethrow(Throwable t) {
        throw Preparation.<RuntimeException>asIs(t);
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> X asIs(Throwable t) throws X {
        throw (X) t;
    }
}
