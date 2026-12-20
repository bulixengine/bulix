package io.github.bulixengine.ui;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 導いた値（{@link Signals#computed}）。依存は作るときに引数で受ける。誰かが購読している間だけ元を購読し、元の変化の知らせで「古い」の印を
 * 付けて先へ伝える（計算は読むときに 1 回）。購読の無い間は読むたびに元の版を見て、変わっていれば計算し直す。
 */
final class Computed<T> extends SignalNode<T> implements Signal<T>, SignalNode.Dependent {

    private final Supplier<? extends T> compute;
    private final SignalNode<?>[] sources;
    private final int[] seen;
    private boolean computed;
    /** 購読している間、元の知らせを受けてから読まれていない。 */
    private boolean stale = true;
    private boolean connected;
    private boolean computing;

    Computed(Supplier<? extends T> compute, SignalNode<?>[] sources) {
        this.compute = compute;
        this.sources = sources;
        this.seen = new int[sources.length];
    }

    @Override
    @Nullable
    public T get() {
        refresh();
        return value;
    }

    @Override
    void refresh() {
        if (computing) throw new IllegalStateException("導いた値が自分自身に依存している（循環）");
        if (connected && !stale && computed) return;
        stale = false;
        boolean changed = SignalNode.catchUp(sources, seen) || !computed;
        if (!changed) return;
        T next;
        computing = true;
        try {
            next = compute.get();
        } finally {
            computing = false;
        }
        boolean first = !computed;
        computed = true;
        if (first || !Objects.equals(value, next)) {
            value = next;
            version++;
        }
    }

    @Override
    public void mark(Propagation p) {
        if (!p.visit(this)) return;
        stale = true;
        markSubscribers(p);
    }

    @Override
    void firstSubscriber() {
        connected = true;
        stale = true;
        for (SignalNode<?> s : sources) s.subscribe(this);
    }

    @Override
    void lastSubscriberGone() {
        connected = false;
        for (SignalNode<?> s : sources) s.unsubscribe(this);
    }

    @Override
    public String toString() {
        return "computed(" + get() + ")";
    }
}
