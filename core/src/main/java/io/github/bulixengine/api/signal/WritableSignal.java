package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 書ける値（{@link Signals#signal}）。{@link #set} で値が変わると、この値を（導いた値を通して）読む効果をその場で 1 回ずつ動かしてから戻る。
 * 複数の値をまとめて変えるときは {@link Signals#batch}。
 *
 * @param <T> 値の型
 */
@ApiStatus.AvailableSince("2.0")
public final class WritableSignal<T> implements Signal<T> {

    final ValueNode<T> node;

    WritableSignal(@Nullable T initial) {
        this.node = new ValueNode<>(initial);
    }

    @Override
    @Nullable
    public T get() {
        return node.value;
    }

    /** 値を替える。前の値と等しければ何もしない。替えたら、読む効果を動かしてから戻る。 */
    public void set(@Nullable T next) {
        if (!node.assign(next)) return;
        Propagation p = new Propagation();
        node.markSubscribers(p);
        p.flush();
    }

    /** {@code set(updater.apply(get()))}。 */
    public void update(UnaryOperator<T> updater) {
        Objects.requireNonNull(updater, "updater");
        set(updater.apply(node.value));
    }

    @Override
    public String toString() {
        return "signal(" + node.value + ")";
    }
}
