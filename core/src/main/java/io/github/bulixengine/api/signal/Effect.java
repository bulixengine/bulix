package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.ApiStatus;

/**
 * 値を読んで外へ写す仕事（{@link Signals#effect}）。作るとすぐ 1 回動き、依存のどれかの値が変わるたびに動く（1 つの変化・1 つの
 * {@link Batch} で 1 回）。{@link #close} で依存の購読を外す。UI の中で作った効果は {@link io.github.bulixengine.api.ui.Mount Mount} が持ち、描き直し・部分木の削除・文書の終わり・
 * {@link io.github.bulixengine.api.ui.Mount#close Mount#close} で閉じる。
 */
@ApiStatus.AvailableSince("2.0")
public final class Effect implements AutoCloseable {

    /** 自分を動かし直す連鎖の上限（効果が自分の依存を書き続ける誤りを止める）。 */
    private static final int MAX_RERUNS = 100;

    private final Runnable body;
    private final SignalNode<?>[] sources;
    private final int[] seen;
    private final SignalNode.Dependent listener = this::schedule;
    private boolean closed;
    private boolean running;
    private boolean again;

    Effect(Runnable body, SignalNode<?>[] sources) {
        this.body = body;
        this.sources = sources;
        this.seen = new int[sources.length];
        for (SignalNode<?> s : sources) s.subscribe(listener);
        try {
            SignalNode.catchUp(sources, seen);
            run();
        } catch (RuntimeException | Error e) {
            close(); // 最初の 1 回が投げたら購読を残さない（呼び手は効果を受け取れない）
            throw e;
        }
    }

    private void schedule(Propagation p) {
        if (!closed) p.schedule(this);
    }

    /** 依存の版が見たときから変わっていれば動く。 */
    void runIfChanged() {
        if (closed) return;
        if (running) { // 自分の中で書いた依存の変化: 今の 1 回が終わってから動き直す
            again = true;
            return;
        }
        if (SignalNode.catchUp(sources, seen)) run();
    }

    private void run() {
        int reruns = 0;
        do {
            again = false;
            running = true;
            try {
                body.run();
            } finally {
                running = false;
            }
            if (again && !closed && !SignalNode.catchUp(sources, seen)) again = false;
            if (++reruns > MAX_RERUNS) throw new IllegalStateException("効果が自分の依存を書き続けている（" + MAX_RERUNS + " 回）");
        } while (again && !closed);
    }

    /** 依存の購読を外す。何度呼んでもよい。 */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (SignalNode<?> s : sources) s.unsubscribe(listener);
    }

    public boolean isClosed() {
        return closed;
    }
}
