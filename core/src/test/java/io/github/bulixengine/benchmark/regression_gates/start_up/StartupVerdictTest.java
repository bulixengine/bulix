package io.github.bulixengine.benchmark.regression_gates.start_up;

import io.github.bulixengine.benchmark.regression_gates.start_up.StartupVerdict.State;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@code :core:startupGate} の合否（{@link StartupVerdict}）: 揺れでは落とさず、遅くなったと言い切れるときだけ落とす。 */
class StartupVerdictTest {
    /** {@code from} から {@code to} まで等間隔の {@code n} 個。 */
    private static List<Double> spread(int n, double from, double to) {
        return IntStream.range(0, n).mapToObj(i -> from + (to - from) * i / (n - 1)).toList();
    }

    @Test
    void passesAtTheFirstLookWhenTheMedianIsWithinTheLimit() {
        assertEquals(State.MORE, StartupVerdict.judge(spread(7, 0.9, 1.1), 1.05));
        assertEquals(State.PASS, StartupVerdict.judge(spread(8, 0.8, 1.2), 1.05));
    }

    @Test
    void aSlowMedianNeedsEveryRoundBeforeItFails() {
        assertEquals(State.MORE, StartupVerdict.judge(spread(8, 1.0, 1.2), 1.05));
        assertEquals(State.MORE, StartupVerdict.judge(spread(16, 1.0, 1.2), 1.05));
        assertEquals(State.FAIL, StartupVerdict.judge(spread(24, 1.0, 1.2), 1.05));
    }

    @Test
    void aNoisyMedianOverTheLimitIsNotAFailure() {
        assertEquals(State.UNSURE, StartupVerdict.judge(spread(24, 0.7, 1.5), 1.05));
    }

    @Test
    void theLowerBoundIsAnOrderStatisticAndIgnoresTheOrderOfRounds() {
        assertEquals(0.0, StartupVerdict.lowerBound(spread(7, 1, 7)), "7 組では 99.5% と言えない");
        assertEquals(1.0, StartupVerdict.lowerBound(spread(8, 1, 8)), 1e-9);
        List<Double> shuffled = new ArrayList<>(spread(24, 1, 24));
        Collections.reverse(shuffled);
        assertEquals(6.0, StartupVerdict.lowerBound(shuffled), 1e-9); // 24 回で 5 回以下になる確率は 0.33%、6 回以下は 1.1%
    }
}
