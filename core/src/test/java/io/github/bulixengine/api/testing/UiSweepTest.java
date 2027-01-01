package io.github.bulixengine.api.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.benchmark.paper_experiments.PupilScenario;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 入力の時刻の掃引（{@link UiSweep}）: 入力が狭い窓に入ったときだけ現れる動きの違いを、窓ごと見つける。 */
class UiSweepTest {

    private static final Sampling SAMPLING = Sampling.every(50, 2500);

    /** 光を消しても待っている反射を取り消さない版は、点けてから 200 ms たつ前（反射のタイマーが鳴る前）に消したときだけ違う。止まった姿はどの時刻でも同じ。 */
    @Test
    void aForgottenTimerDiffersOnlyWhenTheLightGoesOffBeforeTheReflex() {
        UiSweep sweep = UiSweep.between(PupilScenario.uiCase("base"), PupilScenario.uiCase("race"), PupilScenario::toggleScript, 710, 1100, 10, SAMPLING);

        List<UiSweep.Range> ranges = sweep.ranges();
        assertEquals(1, ranges.size(), sweep.report());
        assertEquals(710, ranges.get(0).fromMs(), sweep.report());
        assertEquals(890, ranges.get(0).toMs(), sweep.report());
        for (UiSweep.Cell c : sweep.cells()) {
            if (c.diff().isEmpty()) continue;
            // 違うのは動いている間だけ: 反射が始まる 900 ms より後に始まり、最後の標本（止まった姿）は同じ
            List<Double> px = c.diff().differingAtMs(UiDiff.Layer.PIXELS);
            assertTrue(px.get(0) > 900 && px.get(px.size() - 1) < 2500, c.inputAtMs() + " ms: " + px);
            assertTrue(c.diff().finding(UiDiff.Layer.RULES).isEmpty() && c.diff().finding(UiDiff.Layer.DOM).isEmpty(), c.diff().report());
        }
        assertTrue(sweep.report().contains("違いが出る入力の時刻: 710〜890 ms（19 通り）"), sweep.report());
        assertThrows(AssertionError.class, sweep::assertNone);
    }

    /** 同じ版どうしの掃引は空（入力の時刻ごとの比較に揺れが混ざらない）。 */
    @Test
    void sweepingAVersionAgainstItselfIsEmpty() {
        UiSweep sweep = UiSweep.between(PupilScenario.uiCase("race"), PupilScenario.uiCase("race"), PupilScenario::toggleScript, 710, 1100, 30, SAMPLING);
        assertTrue(sweep.isEmpty(), sweep.report());
        sweep.assertNone();
        assertTrue(sweep.report().contains("どの入力の時刻でも違いなし"));
    }
}
