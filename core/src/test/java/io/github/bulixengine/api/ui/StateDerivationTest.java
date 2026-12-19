package io.github.bulixengine.api.ui;

import io.github.bulixengine.web.AbortController;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.web.AbortSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 導出した状態は自分を購読する者がいる間だけ元を購読する（M6a-0）。購読の有無で返す値は変わらない: 元が最後に変わったときの関数の値、
 * 元がその後変わっていなければ最後に {@code set} した値（以前の常に購読する形と同じ）。範囲（{@link AbortSignal}）に結んだ購読は中断で外れる。
 */
class StateDerivationTest {

    @Test
    void aDerivedStateWithoutListenersHoldsNoSubscriptionButReadsFreshValues() {
        State<Integer> source = State.of(1);
        AtomicInteger computed = new AtomicInteger();
        State<Integer> doubled = source.map(v -> {
            computed.incrementAndGet();
            return v * 2;
        });
        assertEquals(0, source.listenerCount(), "誰も読まない導出は元を購読しない");
        source.set(5);
        source.set(6);
        assertEquals(1, computed.get(), "購読していない間は元が変わっても計算しない");
        assertEquals(12, doubled.get(), "読むときに元の今の値から計算する");
        assertEquals(12, doubled.get());
        assertEquals(2, computed.get(), "元が変わっていなければ計算し直さない");
    }

    @Test
    void aDerivedStateFollowsItsSourceWhileItHasListenersAndLetsGoAfterTheLast() {
        State<Integer> source = State.of(1);
        State<Integer> doubled = source.map(v -> v * 2);
        List<Integer> seen = new ArrayList<>();
        Consumer<Integer> a = doubled.onChange(seen::add);
        Consumer<Integer> b = doubled.onChange(v -> { });
        assertEquals(1, source.listenerCount(), "購読者が何人でも元への購読は 1 つ");
        source.set(2);
        source.set(2);
        source.set(3);
        assertEquals(List.of(4, 6), seen, "元が変わるたびに 1 回、同じ値では知らせない");
        doubled.removeListener(a);
        assertEquals(1, source.listenerCount());
        doubled.removeListener(b);
        assertEquals(0, source.listenerCount(), "最後の購読者が外れたら元の購読も外す");
        source.set(10);
        assertEquals(20, doubled.get());
    }

    @Test
    void aValueSetOnADerivedStateLastsUntilASourceChanges() {
        for (boolean listening : new boolean[]{false, true}) {
            State<Integer> source = State.of(1);
            State<Integer> doubled = source.map(v -> v * 2);
            if (listening) doubled.onChange(v -> { });
            doubled.set(99);
            assertEquals(99, doubled.get(), "元が変わるまでは set した値（購読あり=" + listening + "）");
            source.set(4);
            assertEquals(8, doubled.get(), "元が変わったら関数の値（購読あり=" + listening + "）");
        }
    }

    @Test
    void chainsAndDiamondsReadConsistentValuesWithOrWithoutListeners() {
        for (boolean listening : new boolean[]{false, true}) {
            State<Integer> source = State.of(1);
            State<Integer> plusOne = source.map(v -> v + 1);
            State<Integer> timesTen = source.map(v -> v * 10);
            State<Integer> sum = State.combine(plusOne, timesTen, Integer::sum);
            State<String> text = sum.map(v -> "=" + v);
            State<String> derived = State.derive(() -> text.get() + "/" + source.get(), text, source);
            List<String> seen = new ArrayList<>();
            if (listening) derived.onChange(seen::add);
            source.set(2);
            assertEquals("=23/2", derived.get()); // (2 + 1) + 2 × 10
            source.set(3);
            assertEquals("=34/3", derived.get());
            if (listening) {
                assertEquals("=34/3", seen.get(seen.size() - 1), "最後の知らせは最後の値");
            } else {
                assertEquals(0, source.listenerCount() + plusOne.listenerCount() + sum.listenerCount() + text.listenerCount());
            }
        }
    }

    @Test
    void aLensWritesBackWithOrWithoutListeners() {
        record Point(int x, int y) {}
        for (boolean listening : new boolean[]{false, true}) {
            State<Point> point = State.of(new Point(1, 2));
            State<Integer> x = point.lens(Point::x, (p, v) -> new Point(v, p.y()));
            List<Integer> seen = new ArrayList<>();
            if (listening) x.onChange(seen::add);
            x.set(5);
            assertEquals(new Point(5, 2), point.get(), "lens に書くと元へ書き戻す");
            point.set(new Point(7, 3));
            assertEquals(7, x.get(), "元の変化は lens に届く");
            if (listening) assertEquals(List.of(5, 7), seen);
            else assertEquals(0, point.listenerCount());
        }
    }

    @Test
    void aListenerTiedToASignalGoesWhenTheSignalAborts() {
        State<Integer> source = State.of(0);
        State<Integer> doubled = source.map(v -> v * 2);
        try (var view = io.github.bulixengine.host.BulixEngine.empty().size(10, 10).build()) {
            AbortController scope = view.window().newAbortController();
            List<Integer> seen = new ArrayList<>();
            doubled.onChange(seen::add, scope.getSignal());
            source.onChange(v -> seen.add(-v), scope.getSignal());
            assertEquals(2, source.listenerCount(), "導出を通した 1 つと直の 1 つ");
            source.set(1);
            scope.abort();
            assertEquals(0, source.listenerCount(), "中断で両方とも外れ、導出も元から外れる");
            source.set(2);
            assertEquals(List.of(2, -1), seen);

            doubled.onChange(seen::add, scope.getSignal());
            assertEquals(0, doubled.listenerCount(), "中断済みの範囲には結ばない");
            assertTrue(scope.getSignal().isAborted());
        }
    }

}
