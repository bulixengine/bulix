package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * まとめて変える口（{@link Signals#batch} の中だけで使う）。ここで書いた値はすぐ読めるが、効果は {@code batch} の最後に 1 回ずつ動く。
 * 入れ子にしたいときは同じ {@code Batch} を渡す（最も外の {@code batch} の終わりでまとめて動く）。{@code batch} の外で書くと
 * {@link IllegalStateException}。
 */
@ApiStatus.AvailableSince("2.0")
public final class Batch {

    private final Propagation propagation = new Propagation();
    private boolean done;

    Batch() {}

    public <T> void set(WritableSignal<T> signal, @Nullable T value) {
        Objects.requireNonNull(signal, "signal");
        if (done) throw new IllegalStateException("batch は終わった（Batch は batch の中でだけ使う）");
        if (!signal.node.assign(value)) return;
        propagation.nextWave();
        signal.node.markSubscribers(propagation);
    }

    public <T> void update(WritableSignal<T> signal, UnaryOperator<T> updater) {
        Objects.requireNonNull(updater, "updater");
        set(signal, updater.apply(signal.get()));
    }

    void commit() {
        done = true;
        propagation.flush();
    }
}
