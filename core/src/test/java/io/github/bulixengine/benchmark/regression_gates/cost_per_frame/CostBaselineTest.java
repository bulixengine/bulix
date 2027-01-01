package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code :core:costGate} の合否（{@link CostBaseline}）: 増えたら不合格、減ったら合格で基準値も下げ、経路の回数は完全一致。 */
class CostBaselineTest {
    private static final String TEXT = "# 注釈 a b | allocBytes=1\r\na b | allocBytes=10000 drawn=120 items=5\r\na b cpu | allocBytes=100 drawn=120 items=5\r\n";

    private static CostBaseline.Verdict judge(boolean complete, String... keyAndFields) {
        Map<String, Map<String, Long>> measured = new LinkedHashMap<>();
        for (int i = 0; i < keyAndFields.length; i += 2) measured.put(keyAndFields[i], CostBaseline.fields(keyAndFields[i + 1]));
        return CostBaseline.parse(TEXT).judge(measured, 0.01, complete);
    }

    @Test
    void anIncreaseOverTheToleranceFails() {
        assertEquals(List.of(), judge(false, "a b", "allocBytes=10100 drawn=120 items=5").failures());
        assertEquals(1, judge(false, "a b", "allocBytes=10101 drawn=120 items=5").failures().size());
        assertEquals(List.of(), judge(false, "a b cpu", "allocBytes=164 drawn=120 items=5").failures(), "小さい行は 64 B まで");
        assertEquals(1, judge(false, "a b cpu", "allocBytes=165 drawn=120 items=5").failures().size());
    }

    @Test
    void aDecreasePassesAndLowersOnlyThatRow() {
        CostBaseline.Verdict v = judge(false, "a b", "allocBytes=8000 drawn=120 items=5", "a b cpu", "allocBytes=90 drawn=120 items=5");
        assertEquals(List.of(), v.failures());
        assertEquals(Map.of("a b", Map.of("allocBytes", 8000L)), v.lowered(), "許容の内側の差は写さない");
        assertEquals(TEXT.replace("=10000 ", "=8000 "), CostBaseline.lower(TEXT, v.lowered()));
        assertThrows(IllegalArgumentException.class, () -> CostBaseline.lower(TEXT, Map.of("b", Map.of("allocBytes", 1L))));
    }

    @Test
    void differentCountsFailAndDoNotLower() {
        CostBaseline.Verdict v = judge(false, "a b", "allocBytes=10 drawn=120 items=0");
        assertEquals(List.of("a b: items 5 → 0"), v.failures());
        assertTrue(v.lowered().isEmpty(), "何も描かなくなった行の確保量を、改善として固定しない");
    }

    @Test
    void loadedClassesAreJudgedLikeAllocation() {
        String text = "doc cold | allocBytes=5000 classes=1600 drawn=1\n";
        CostBaseline base = CostBaseline.parse(text);
        assertEquals(List.of(), base.judge(Map.of("doc cold", CostBaseline.fields("allocBytes=5000 classes=1616 drawn=1")), 0.01, true).failures());
        assertEquals(1, base.judge(Map.of("doc cold", CostBaseline.fields("allocBytes=5000 classes=1617 drawn=1")), 0.01, true).failures().size());
        CostBaseline.Verdict less = base.judge(Map.of("doc cold", CostBaseline.fields("allocBytes=4000 classes=1500 drawn=1")), 0.01, true);
        assertEquals("doc cold | allocBytes=4000 classes=1500 drawn=1\n", CostBaseline.lower(text, less.lowered()));
    }

    @Test
    void retakingTheBaselineKeepsRowsWithinTheTolerance() {
        CostBaseline base = CostBaseline.parse("a | allocBytes=10000 drawn=1\n");
        assertEquals(CostBaseline.fields("allocBytes=10000 drawn=1"), base.updated("a", CostBaseline.fields("allocBytes=10090 drawn=1"), 0.01));
        assertEquals(CostBaseline.fields("allocBytes=10200 drawn=1"), base.updated("a", CostBaseline.fields("allocBytes=10200 drawn=1"), 0.01));
        assertEquals(CostBaseline.fields("allocBytes=10000 drawn=2"), base.updated("a", CostBaseline.fields("allocBytes=10000 drawn=2"), 0.01));
        assertEquals(CostBaseline.fields("allocBytes=5"), base.updated("new", CostBaseline.fields("allocBytes=5"), 0.01));
    }

    @Test
    void missingRowsAndItemsFail() {
        assertEquals(1, judge(false, "new row", "allocBytes=1 drawn=1 items=1").failures().size());
        assertEquals(1, judge(false, "a b", "allocBytes=10000 drawn=120 items=5 extra=1").failures().size());
        assertEquals(List.of(), judge(false, "a b", "allocBytes=10000 drawn=120 items=5").failures());
        assertEquals(List.of("a b cpu: 基準値にあるが測っていない"), judge(true, "a b", "allocBytes=10000 drawn=120 items=5").failures());
    }
}
