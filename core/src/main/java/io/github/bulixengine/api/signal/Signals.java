package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 値と導出と効果（計画書 §2.5 の BX-364A）。{@code import static io.github.bulixengine.api.signal.Signals.*} で使う。
 *
 * <pre>{@code
 * var count = signal(0);
 * var doubled = computed(count, n -> n * 2);
 * try (var log = effect(doubled, v -> System.out.println(v))) { // すぐ 0 を出す
 *     count.update(n -> n + 1);                               // 2 を出す
 *     batch(b -> { b.set(count, 5); b.set(count, 6); });      // 12 を 1 回だけ出す
 * }
 * }</pre>
 *
 * <p>依存は引数で渡す（読んだ値を自動で辿らない）。どの関数もプロセスに 1 つの状態を使わず、DOM・ビューが無くても動く。値と依存の表は
 * 1 本のスレッド（ビューの論理の側）で使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class Signals {

    private Signals() {}

    /** 書ける値。 */
    public static <T> WritableSignal<T> signal(@Nullable T initial) {
        return new WritableSignal<>(initial);
    }

    /** 1 つの値から導いた値。 */
    public static <A, R> Signal<R> computed(Signal<A> source, Function<? super A, ? extends R> fn) {
        Objects.requireNonNull(fn, "fn");
        return new Computed<>(() -> fn.apply(source.get()), new SignalNode<?>[]{SignalNode.node(source)});
    }

    /** 2 つの値から導いた値。 */
    public static <A, B, R> Signal<R> computed(Signal<A> a, Signal<B> b, BiFunction<? super A, ? super B, ? extends R> fn) {
        Objects.requireNonNull(fn, "fn");
        return new Computed<>(() -> fn.apply(a.get(), b.get()), new SignalNode<?>[]{SignalNode.node(a), SignalNode.node(b)});
    }

    /** {@code deps} から導いた値（{@code fn} は {@code deps} だけを読む）。 */
    public static <R> Signal<R> computed(Supplier<? extends R> fn, Signal<?>... deps) {
        Objects.requireNonNull(fn, "fn");
        return new Computed<>(fn, SignalNode.nodes(deps));
    }

    /** {@code deps} のどれかが変わるたびに {@code body} を動かす（作るとすぐ 1 回）。 */
    public static Effect effect(Runnable body, Signal<?>... deps) {
        Objects.requireNonNull(body, "body");
        return new Effect(body, SignalNode.nodes(deps));
    }

    /** {@code source} の値を {@code body} へ渡す（作るとすぐ 1 回、値が変わるたびに 1 回）。 */
    public static <T> Effect effect(Signal<T> source, Consumer<? super T> body) {
        Objects.requireNonNull(body, "body");
        return new Effect(() -> body.accept(source.get()), new SignalNode<?>[]{SignalNode.node(source)});
    }

    /**
     * まとめて変える。{@code body} の中で {@link Batch} から書いた値はすぐ読めるが、効果は {@code body} が終わってから（投げても）1 回ずつ動く。
     * まとめるのは {@link Batch} を通した書き込みだけ: {@code body} の中でも {@code signal.set(…)} を直に呼ぶと、そのたびにすぐ効果が動く。
     */
    public static void batch(Consumer<Batch> body) {
        Objects.requireNonNull(body, "body");
        Batch b = new Batch();
        try {
            body.accept(b);
        } finally {
            b.commit();
        }
    }

    /** 購読者の数（試験が購読の積もりを数える。公開しない）。 */
    static int subscriberCount(Signal<?> s) {
        return SignalNode.node(s).subscriberCount();
    }
}
