package io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device;

import io.github.bulixengine.platform.gpu.HostTurn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ホストの番（{@link HostTurn}）へ仕事を頼む 1 か所（BX-398）。頼み方は 2 つだけ: その場で終わらせる {@link #now}（作る・描く・読む）と、後で動いてよい
 * {@link #later}（閉じる・手放す）。どちらの仕事も多くて 1 度だけ動き、仕事の中の失敗はホストの口を通さずに頼んだ側へ返す。
 */
final class HostPlace {
    private static final Logger LOGGER = LoggerFactory.getLogger(HostPlace.class);

    private final HostTurn turn;
    /** 今、番の中の仕事を動かしているスレッド（無ければ null）。 */
    private volatile Thread inside;

    HostPlace(HostTurn turn) {
        this.turn = turn;
    }

    HostTurn turn() { return turn; }

    /**
     * {@code body} をホストの番の中で、このスレッドで動かし、終えてから戻る（番の中から呼べばそのまま動かす）。
     *
     * @throws java.lang.IllegalStateException ホストがその場で動かさなかった（ホストの描画スレッドでない所から呼んだ。仕事は取り消してあり、後で動くことはない）か、
     *                               番を断った（原因に添える）
     */
    void now(Runnable body) {
        if (inside == Thread.currentThread()) {
            body.run();
            return;
        }
        Work w = new Work(body, Thread.currentThread());
        Throwable refused = ask(w);
        if (!w.leave(true)) {
            if (refused instanceof Error e) throw e;
            throw new IllegalStateException(refused != null ? "ホストが GPU の番を断った"
                    : "ホストの番がその場で動かない: ビューを作る・描く・大きさを変えるのは、ホストの描画スレッドから呼ぶ", refused);
        }
        rethrow(w.failure != null ? w.failure : refused);
    }

    /**
     * {@code body} をホストの番の中で、いつか動かす（待たない）。その場で動いたなら失敗を投げ、後で動いたならログに残す。ホストが断ったら動かさない
     * （GPU の物はホストの文脈・装置と一緒に消える）。
     */
    void later(Runnable body) {
        if (inside == Thread.currentThread()) {
            body.run();
            return;
        }
        Work w = new Work(body, null);
        Throwable refused = ask(w);
        if (refused == null) {
            if (w.leave(false)) rethrow(w.failure);
        } else if (w.leave(true)) {
            rethrow(w.failure != null ? w.failure : refused);
        } else if (refused instanceof Error e) {
            throw e;
        } else {
            LOGGER.debug("ホストが GPU の後片付けの番を断った", refused);
        }
    }

    /** ホストへ頼む。ホストの口が投げたら、それを返す。 */
    @Nullable
    private Throwable ask(Work w) {
        try {
            turn.run(w);
            return null;
        } catch (RuntimeException | Error e) {
            return e;
        }
    }

    private static void rethrow(@Nullable Throwable t) {
        if (t instanceof Error e) throw e;
        if (t instanceof RuntimeException e) throw e;
    }

    /** 頼んだ仕事 1 つ。 */
    private final class Work implements Runnable {
        private final Runnable body;
        /** 動かしてよいスレッド（どこでもよければ null）。 */
        @Nullable private final Thread only;
        /** 始めた（か取り消した）・終えた・頼んだ側が戻った。 */
        private boolean taken, done, left;
        @Nullable private Throwable failure;

        Work(Runnable body, @Nullable Thread only) {
            this.body = body;
            this.only = only;
        }

        @Override
        public void run() {
            synchronized (this) {
                if (taken || only != null && only != Thread.currentThread()) return;
                taken = true;
            }
            Throwable failed = null;
            inside = Thread.currentThread();
            try {
                body.run();
            } catch (RuntimeException | Error e) {
                failed = e;
            } finally {
                inside = null;
            }
            synchronized (this) {
                done = true;
                failure = failed;
                if (failed == null || !left) return;
            }
            LOGGER.error("ホストの番で GPU の後片付けに失敗した", failed);
        }

        /** 頼んだ側が戻る。終わっていれば真（{@link #failure} を読んでよい）。{@code cancel} なら、まだ始めていない仕事を取り消す。 */
        synchronized boolean leave(boolean cancel) {
            if (cancel && !taken) taken = true;
            left = !done;
            return done;
        }
    }
}
