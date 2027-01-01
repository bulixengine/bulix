package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.engine_comparison.AuditLoads.Observation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 監査の負荷（計画書 §4.2・§4.5。BX-331）が小さな大きさで全部走り、観測の欄を出すこと。期待値のある負荷の欠陥の有無は直す段
 * （BX-333・BX-313H・BX-313I・BX-338）の試験が見るので、ここでは判定の表の形だけを確かめ、欠陥の一覧を印字する。
 */
class AuditLoadsTest {
    @Test
    void everyLoadRunsAndReportsItsValues() {
        List<Observation> obs = AuditLoads.runAll(AuditLoads.Scale.SMOKE);
        Map<String, Integer> perLoad = new TreeMap<>();
        for (Observation o : obs) {
            perLoad.merge(o.load(), 1, Integer::sum);
            assertTrue(!o.values().isEmpty(), o.load());
            for (Map.Entry<String, Double> e : o.values().entrySet()) assertTrue(Double.isFinite(e.getValue()), o.load() + " " + e);
            for (String k : o.expected().keySet()) assertTrue(o.values().containsKey(k), o.load() + " に期待の欄 " + k + " の観測が無い");
            if (!o.expected().isEmpty()) assertTrue(!o.defect().isEmpty() || o.asExpected(), o.load() + " は期待と違うのに直す段が無い");
        }
        assertEquals(Map.of("cpu-damage", 3, "gpu-work-layers", 2, "grid-autofit-empty", 1, "grid-flow", 2, "idle-needs-frame", 2,
                "oof-siblings", 2, "sibling-has", 3), perLoad);
        String md = AuditLoads.markdown(obs, "smoke");
        assertTrue(md.contains("| grid-flow | n=60 row dense |"), md);
        System.out.println(md);
    }

    @Test
    void theLoadsWithoutABackdropOrWorkerBehaveAsExpected() {
        // 期待どおりであるべき対照（欠陥の負荷が全部同じ理由で落ちていないこと）
        assertTrue(AuditLoads.cpuDamage("none", 6).asExpected(), "効果の無い差分描画が全面になった");
        assertTrue(AuditLoads.idleNeedsFrame(false, 100).asExpected(), "呼び出し手のスレッドで静止した画面が起きた");
        assertTrue(AuditLoads.idleNeedsFrame(true, 100).asExpected(), "ワーカーで静止した画面が起きた（照会が仕事を作り、その仕事で真になった。BX-338）");
        assertTrue(AuditLoads.gpuWorkLayers(false).asExpected(), "will-change の無い作業用の層が増え続けた");
        assertTrue(AuditLoads.gpuWorkLayers(true).asExpected(), "will-change の作業用の層が幅ごとに増えたか、止まっても返さなかった（BX-313H）");
        assertTrue(AuditLoads.gridAutoFitEmptyTrack().asExpected(), "全て空の auto-fit の列が潰れず、絶対配置の子が 0px でない（BX-333）");
    }
}
