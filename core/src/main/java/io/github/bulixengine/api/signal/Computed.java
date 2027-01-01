package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 導いた値（{@link Signals#computed}）。依存は作るときに引数で受ける。誰かが購読している間だけ元を購読し、元の変化の知らせで「古い」の印を
 * 付けて先へ伝える（計算は読むときに 1 回）。購読の無い間は読むたびに元の版を見て、変わっていれば計算し直す。計算（か元の値の計算）が投げたら、
 * その失敗を今の状態として覚え、元が変わるまで読むたびに同じ例外を投げる（前の値を今の値のように返さない。BX-374）。
 */
final class Computed<T> extends SignalNode<T> implements Signal<T>, SignalNode.Dependent {

    private final Supplier<? extends T> compute;
    private final SignalNode<?>[] sources;
    private final int[] seen;
    /** 1 度は計算した（失敗を含む）。 */
    private boolean computed;
    /** 今の状態が失敗ならその例外（無ければ null）。 */
    @Nullable
    private RuntimeException failure;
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
        if (!connected || stale || !computed) settle();
        if (failure != null) throw failure;
    }

    /** 元に追いつき、値か失敗を今の状態にする。失敗とそこからの回復は、値が同じでも版を進める（読む側が追いつき損ねない）。 */
    private void settle() {
        T next;
        computing = true;
        try {
            if (!SignalNode.catchUp(sources, seen) && computed) {
                stale = false;
                return;
            }
            next = compute.get();
        } catch (RuntimeException e) {
            stale = false;
            computed = true;
            if (failure != e) version++;
            failure = e;
            return;
        } finally {
            computing = false;
        }
        stale = false;
        if (!computed || failure != null || !Objects.equals(value, next)) {
            value = next;
            version++;
        }
        computed = true;
        failure = null;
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
