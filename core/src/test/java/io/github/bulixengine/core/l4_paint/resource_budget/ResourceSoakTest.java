package io.github.bulixengine.core.l4_paint.resource_budget;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-313J の長時間試験（{@link ResourceSoak}）の短い版: 1 分を 6 区間 × 40 フレームに縮め、6 分ぶん回す（面の生成・破棄、大きさの変更、
 * 予算の縮小・復旧、低メモリの知らせを 6 回ずつ）。判定は 30 分の版（{@code ./gradlew :core:resourceSoak}）と同じ。
 */
class ResourceSoakTest {
    @Test
    void repeatedCyclesNeitherGrowNorLeak() {
        ResourceSoak.Report r = ResourceSoak.run(6, 40);
        List<String> bad = ResourceSoak.check(r);
        assertTrue(bad.isEmpty(), String.join("\n", bad) + "\n" + r.table());
        assertTrue(r.minutes().stream().allMatch(m -> m.reclaimed() > 0), "毎分、縮小と知らせで返している\n" + r.table());
        assertTrue(r.minutes().stream().allMatch(m -> m.cpuAfterTrim() < m.cpuPeak()), "知らせの後は最大より少ない\n" + r.table());
    }
}
