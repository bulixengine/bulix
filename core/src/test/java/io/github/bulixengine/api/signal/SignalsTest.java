package io.github.bulixengine.api.signal;

import static io.github.bulixengine.api.signal.Signals.batch;
import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.effect;
import static io.github.bulixengine.api.signal.Signals.signal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 値・導出・効果・まとめた変更（計画書 §2.5 の BX-364A）。DOM もビューも使わず、モデルだけで評価する。
 * 導いた値は購読者がいる間だけ元を購読し（BX-337 の {@code StateDerivationTest} から移した性質）、効果は 1 つの変化・1 つの batch で 1 回だけ動く。
 */
class SignalsTest {

    @Test
    void writableSignalGetSetUpdateAndEqualValuesAreNotChanges() {
        WritableSignal<Integer> n = signal(1);
        List<Integer> seen = new ArrayList<>();
        try (Effect e = effect(n, seen::add)) {
            n.set(2);
            n.set(2);
            n.update(v -> v + 3);
            assertEquals(5, n.get());
            assertEquals(List.of(1, 2, 5), seen, "作ったときに 1 回、値が変わるたびに 1 回。同じ値では動かない");
        }
        n.set(9);
        assertEquals(List.of(1, 2, 5), seen, "閉じた効果は動かない");
        assertEquals(0, Signals.subscriberCount(n));
    }

    @Test
    void aComputedWithoutSubscribersHoldsNoSubscriptionButReadsFreshValues() {
        WritableSignal<Integer> source = signal(1);
        AtomicInteger runs = new AtomicInteger();
        Signal<Integer> doubled = computed(source, v -> {
            runs.incrementAndGet();
            return v * 2;
        });
        assertEquals(0, Signals.subscriberCount(source), "誰も購読しない導出は元を購読しない");
        assertEquals(0, runs.get(), "読むまで計算しない");
        source.set(5);
        source.set(6);
        assertEquals(12, doubled.get(), "読むときに元の今の値から計算する");
        assertEquals(12, doubled.get());
        assertEquals(1, runs.get(), "元が変わっていなければ計算し直さない");
    }

    @Test
    void aComputedFollowsItsSourcesWhileSubscribedAndLetsGoAfterTheLast() {
        WritableSignal<Integer> source = signal(1);
        Signal<Integer> doubled = computed(source, v -> v * 2);
        List<Integer> seen = new ArrayList<>();
        Effect a = effect(doubled, seen::add);
        Effect b = effect(doubled, v -> { });
        assertEquals(1, Signals.subscriberCount(source), "購読者が何人でも元への購読は 1 つ");
        source.set(2);
        source.set(2);
        source.set(3);
        assertEquals(List.of(2, 4, 6), seen);
        a.close();
        assertEquals(1, Signals.subscriberCount(source));
        b.close();
        assertEquals(0, Signals.subscriberCount(source), "最後の購読者が外れたら元の購読も外す");
        source.set(10);
        assertEquals(20, doubled.get());
    }

    @Test
    void aComputedThatDoesNotChangeDoesNotRunItsEffects() {
        WritableSignal<Integer> n = signal(1);
        Signal<Boolean> positive = computed(n, v -> v > 0);
        AtomicInteger runs = new AtomicInteger();
        try (Effect e = effect(positive, v -> runs.incrementAndGet())) {
            n.set(2);
            n.set(3);
            assertEquals(1, runs.get(), "導いた値が同じなら効果は動かない");
            n.set(-1);
            assertEquals(2, runs.get());
        }
    }

    @Test
    void aDiamondRunsTheEffectOnceWithConsistentValues() {
        WritableSignal<Integer> source = signal(1);
        Signal<Integer> plusOne = computed(source, v -> v + 1);
        Signal<Integer> timesTen = computed(source, v -> v * 10);
        Signal<Integer> sum = computed(plusOne, timesTen, Integer::sum);
        Signal<String> text = computed(() -> sum.get() + "/" + source.get(), sum, source);
        List<String> seen = new ArrayList<>();
        try (Effect e = effect(text, seen::add)) {
            source.set(2);
            source.set(3);
        }
        assertEquals(List.of("12/1", "23/2", "34/3"), seen, "ひし形でも 1 つの変化で 1 回、途中の値を見せない");
        assertEquals(0, Signals.subscriberCount(source) + Signals.subscriberCount(plusOne) + Signals.subscriberCount(sum));
    }

    @Test
    void aBatchRunsEachEffectOnceAfterTheOutermostBodyAndReadsSeeNewValues() {
        WritableSignal<Integer> a = signal(1);
        WritableSignal<Integer> b = signal(10);
        Signal<Integer> sum = computed(a, b, Integer::sum);
        List<Integer> seen = new ArrayList<>();
        try (Effect e = effect(() -> seen.add(sum.get()), a, sum)) {
            batch(tx -> {
                tx.set(a, 2);
                assertEquals(12, sum.get(), "batch の中でも書いた値はすぐ読める");
                tx.update(b, v -> v + 5);
                assertEquals(17, sum.get(), "読んだ後にもう一度書いても導出は追いつく");
                nested(tx, a);
                assertEquals(List.of(11), seen, "効果は batch が終わるまで動かない");
            });
            assertEquals(List.of(11, 17), seen, "最も外の batch の終わりに 1 回だけ");
            Batch[] escaped = new Batch[1];
            batch(tx -> escaped[0] = tx);
            assertThrows(IllegalStateException.class, () -> escaped[0].set(a, 5), "終わった batch では書けない");
            assertThrows(RuntimeException.class, () -> batch(tx -> {
                tx.set(a, 100);
                throw new IllegalArgumentException("途中で失敗");
            }));
            assertEquals(115, seen.get(seen.size() - 1), "投げても書いた分の効果は動く");
        }
    }

    /** 入れ子は同じ Batch を渡す（最も外の batch の終わりでまとめて動く）。 */
    private static void nested(Batch tx, WritableSignal<Integer> a) {
        tx.update(a, v -> v - 1);
        tx.update(a, v -> v + 1);
    }

    @Test
    void anEffectThatWritesItsOwnDependencyRunsAgainUntilItSettles() {
        WritableSignal<Integer> n = signal(0);
        List<Integer> seen = new ArrayList<>();
        try (Effect e = effect(n, v -> {
            seen.add(v);
            if (v < 3) n.set(v + 1);
        })) {
            assertEquals(List.of(0, 1, 2, 3), seen, "自分で書いた依存の変化は今の 1 回の後に動き直す（入れ子にしない）");
        }
        WritableSignal<Integer> loop = signal(0);
        assertThrows(IllegalStateException.class, () -> effect(loop, v -> loop.set(v + 1)), "書き続ける効果は止める");
        assertEquals(0, Signals.subscriberCount(loop), "最初の 1 回が投げた効果は購読を残さない");
    }

    @Test
    void oneFailingEffectDoesNotStopTheOthers() {
        WritableSignal<Integer> n = signal(0);
        List<String> seen = new ArrayList<>();
        Effect bad = effect(n, v -> {
            if (v > 0) throw new IllegalStateException("bad " + v);
        });
        Effect good = effect(n, v -> seen.add("good " + v));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> n.set(1));
        assertEquals("bad 1", e.getMessage());
        assertEquals(List.of("good 0", "good 1"), seen, "投げた効果の後の効果も動く");
        bad.close();
        good.close();
    }

    @Test
    void aComputedThatReadsItselfIsACycle() {
        WritableSignal<Integer> n = signal(0);
        Signal<?>[] self = new Signal<?>[1];
        self[0] = computed(() -> self[0].get(), n);
        assertThrows(IllegalStateException.class, self[0]::get);
    }

    @Test
    void signalsAreSealedToTheTwoKinds() {
        assertTrue(Signal.class.isSealed());
        assertSame(WritableSignal.class, signal(1).getClass());
    }
}
