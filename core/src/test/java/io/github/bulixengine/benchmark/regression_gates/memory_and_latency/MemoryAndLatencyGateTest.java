package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.benchmark.Median;
import io.github.bulixengine.test_support.NoPaintRenderer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@code MemoryAndLatencyGate} の単体検証・保持ヒープ検査・交互 A/B レイテンシ検査（計画書 §3.1 段 BX-165）。
 */
class MemoryAndLatencyGateTest {

    @Test
    void baselineCoversAllScenarios() throws IOException {
        GateBaseline baseline = GateBaseline.read();
        for (List<GateRun> runs : List.of(GateRun.ALL_HEAP, GateRun.INCREMENTAL_VS_FULL, GateRun.LATENCY)) {
            assertFalse(runs.isEmpty());
            for (GateRun r : runs) {
                assertTrue(baseline.row(r.key()) != null, "基準値が不足: " + r.key());
                assertTrue(baseline.row(r.key()).maxAllowed() > 0.0, "上限が正でない: " + r.key());
            }
        }
    }

    @Test
    void gateDetectsHeapAndLatencyRegressions() throws IOException {
        GateBaseline baseline = GateBaseline.read();
        GateRun list = run(GateRun.ALL_HEAP, "heap:varied-list-2000:open");
        double limit = baseline.row(list.key()).maxAllowed();
        assertEquals(List.of(), GateVerdict.failures(heap(list, limit), baseline), "上限ちょうどは通る");
        assertEquals(1, GateVerdict.failures(heap(list, limit + 0.1), baseline).size());

        assertEquals(2.0, Median.of(3.0, 1.0, 2.0), 1e-6);
        assertEquals(2.5, Median.of(1.0, 4.0, 2.0, 3.0), 1e-6);

        assertNull(GateVerdict.slower("ok", new Alternating(new double[]{10, 11, 10}, new double[]{10.5, 10.2, 10.1}), 1.10));
        assertNotNull(GateVerdict.slower("slow", new Alternating(new double[]{10, 10, 10}, new double[]{13, 12.5, 14}), 1.10));
    }

    private static GateRun run(List<GateRun> runs, String key) { return runs.stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow(); }

    private static GateResults heap(GateRun run, double mb) { return new GateResults(Map.of(run, mb), Map.of(), Map.of()); }

    private static List<String> latencyFailures(GateRun run, double ms, double refMs, GateBaseline baseline) {
        return GateVerdict.failures(new GateResults(Map.of(), Map.of(), Map.of(run, new GateResults.Latency(ms, refMs, ms / refMs))), baseline);
    }

    /** 決定 T（BX-173A）: latency は基準の仕事との比で判定する。機械が一様に遅くなっただけなら通り、場面だけが遅くなれば落ちる。 */
    @Test
    void latencyIsJudgedByRatioToReferenceWork() throws IOException {
        GateBaseline baseline = GateBaseline.read();
        GateRun child = run(GateRun.LATENCY, "latency:large-list-8000:child");
        double ms = baseline.row(child.key()).measured() * 4.0;
        assertEquals(List.of(), latencyFailures(child, ms, 4.0, baseline), "速い機械");
        assertEquals(List.of(), latencyFailures(child, ms * 3, 12.0, baseline), "機械が一様に 3 倍遅い（場面も基準も 3 倍）なら通る");
        assertEquals(1, latencyFailures(child, ms * 3, 4.0, baseline).size(), "場面だけが 3 倍遅いなら落ちる");
        // 基準の行が無い・基準の仕事を測れなかった（NaN）なら落ちる（黙って通さない）
        assertEquals(1, latencyFailures(new GateRun(GateRun.Kind.LATENCY, "no-such-document", "child", 1, 1, 0), 1.0, 4.0, baseline).size());
        assertEquals(1, latencyFailures(child, 1.0, Double.NaN, baseline).size());
    }

    /** 基準の表に書く上限の比は、測った時の基準の仕事で以前の絶対値の上限（実測の 2 倍＋3 ms）と同じ幅になる。 */
    @Test
    void latencyCeilingKeepsTheAbsoluteWidthAtMeasurementTime() {
        GateResults.Latency r = new GateResults.Latency(6.0, 4.0, 1.5);
        assertEquals(6.0 * 2.0 + 3.0, GateBaseline.latencyCeiling(r) * r.refMs(), 1e-9);
    }

    @Test
    void latencyLineCarriesReferenceTimeAndOldChildrenParseAsNaN() {
        LatencySample s = LatencySample.parse("scenario=a:b mode=inc meanMs=2.5000 p50Ms=2.4 p99Ms=3.1 refMs=4.2500", List.of());
        assertEquals(2.5, s.meanMs(), 1e-9);
        assertEquals(4.25, s.refMs(), 1e-9);
        LatencySample old = LatencySample.parse("scenario=a:b mode=inc meanMs=2.5000 p50Ms=2.4 p99Ms=3.1", List.of());
        assertTrue(Double.isNaN(old.refMs()), "-Pgate.base の旧版の子 JVM は基準の仕事を出さない");
    }

    /** 基準の表の latency の行は比で、記録の欄の ms ÷ 基準の仕事の ms と合い、上限の比は実測の比より大きい。 */
    @Test
    void baselineLatencyRowsAreRatiosWithRecordedMilliseconds() throws IOException {
        GateBaseline baseline = GateBaseline.read();
        java.util.Map<String, String> records = new java.util.HashMap<>();
        for (String line : Files.readAllLines(GateBaseline.PATH)) {
            String[] p = line.split("\\|");
            if (p.length >= 4 && p[0].trim().startsWith("latency:")) records.put(p[0].trim(), p[3].trim());
        }
        for (GateRun r : GateRun.LATENCY) {
            String key = r.key();
            String rec = records.get(key);
            assertTrue(rec != null && rec.startsWith("ms=") && rec.contains(" ref="), "記録の欄（ms= ref=）が無い: " + key);
            double ms = Double.parseDouble(rec.substring(3, rec.indexOf(' ')));
            double ref = Double.parseDouble(rec.substring(rec.indexOf("ref=") + 4));
            GateBaseline.Row b = baseline.row(key);
            assertEquals(ms / ref, b.measured(), Math.max(0.15 * b.measured(), 0.01),
                    "比の欄は記録の ms ÷ 基準の仕事の ms（ラウンドごとの比の中央値なので少しずれてよい）: " + key);
            assertTrue(b.maxAllowed() > b.measured(), "上限の比が実測の比以下: " + key);
        }
    }

    /**
     * 手で置いた上限が基準の表に残っている: BX-164 の完了ゲート（BX-164B。計画書 §3.7）のヒープ 13.5 / 4.1 MB（BX-173B の 28.0 / 9.0 MB〔決定 J〕から
     * BX-221 ②③ を見送った後の実測の 1.1 倍へ締めた）・{@code child} の比 0.58
     * （BX-173A の実測の比の 1.5 倍）・showcase の hover / 文字の交互 A/B 0.70 / 0.30 と、BX-164 で締めた {@code fontsize} の比 9.9・
     * {@code inherited} の比 4.3（BX-240B・BX-243・BX-221 ④ の後の実測の比の 1.5 倍。2026-12-02）と、BX-221 のゲートの DOM・ビュー・箱の木・
     * 断片木の段の合計 10.7 / 4.1 MB（②③ を見送った後の実測の 1.1 倍。2026-12-03）。{@code -Pgate.update} は上限を
     * 実測から置き直すので、緩めた表をそのまま入れるとここで落ちる（緩めるなら計画書の目標を先に改める）。
     */
    @Test
    void retentionAndLatencyCeilingsStayInTheBaseline() throws IOException {
        GateBaseline baseline = GateBaseline.read();
        Map<String, Double> ceilings = new java.util.HashMap<>(Map.of(
                "heap:varied-list-2000:open", 13.5, "heap:varied-list-2000:hover", 13.5,
                "heap:large-list-2000:open", 4.1, "heap:large-list-2000:child", 4.1,
                "latency:varied-list-2000:fontsize", 9.9, "latency:varied-list-2000:inherited", 4.3,
                "latency:large-list-8000:child", 0.58,
                "ab-inc-vs-full:showcase:hover", 0.70, "ab-inc-vs-full:showcase:text", 0.30));
        ceilings.putAll(Map.of("heap-stages:varied-list-2000:open", 10.7, "heap-stages:large-list-2000:open", 4.1));
        for (Map.Entry<String, Double> c : ceilings.entrySet()) {
            GateBaseline.Row b = baseline.row(c.getKey());
            assertTrue(b != null, "基準の表に行が無い: " + c.getKey());
            assertTrue(b.maxAllowed() <= c.getValue() + 1e-9, "上限が BX-173 の完了ゲートより緩い: " + c.getKey() + " " + b.maxAllowed() + " > " + c.getValue());
        }
    }

    /** 基準の仕事は決まった計算で（検査和が毎回同じ）、エンジンの型を使わない（エンジンを変えても基準は動かない）。 */
    @Test
    void referenceWorkIsDeterministicAndIndependentOfTheEngine() throws IOException {
        assertEquals(ReferenceWork.CHECKSUM, ReferenceWork.once());
        assertEquals(ReferenceWork.CHECKSUM, ReferenceWork.once());
        String src = Files.readString(Path.of("core/src/benchmark/java/io/github/bulixengine/benchmark/regression_gates/memory_and_latency/ReferenceWork.java"));
        for (String line : src.split("\\R")) {
            if (line.startsWith("import ")) {
                assertTrue(line.startsWith("import java."), "基準の仕事が JDK の外を使う: " + line);
                assertFalse(line.contains("java.util.Map") || line.contains("java.util.List") || line.contains("java.util.HashMap")
                        || line.contains("java.util.Comparator"), "JDK の共有の呼び出し口を使う（場面の JIT の型の記録を汚す）: " + line);
            }
        }
        assertFalse(src.contains("bulixengine.core."),
                "基準の仕事がエンジンの型を名指しする");
    }

    @Test
    void retainedHeapInFreshChildJvmStaysWithinBaseline() throws Exception {
        GateBaseline baseline = GateBaseline.read();
        for (String key : List.of("heap:showcase:open", "heap:large-list-2000:open")) {
            double mb = MeasuredBuild.current().heapMb(run(GateRun.ALL_HEAP, key));
            assertTrue(mb > 0, "測れていない: " + key);
            assertTrue(mb <= baseline.row(key).maxAllowed(), key + " 保持ヒープ超過: " + mb + " > " + baseline.row(key).maxAllowed());
        }
    }

    @Test
    @Tag("timing")
    void alternatingAbIncrementalBeatsFullRebuild() throws Exception {
        GateScenario running = new GateScenario("large-list-500", "text", new NoPaintRenderer());
        for (int i = 0; i < 60; i++) running.step(i, (i & 1) == 0);
        Alternating ab = Alternating.measure(() -> meanMs(running, true), () -> meanMs(running, false));
        running.close();
        assertTrue(ab.current() < ab.base(), "交互 A/B で増分が全再計算より遅い: inc=" + ab.current() + " ms, full=" + ab.base() + " ms");
    }

    private static double meanMs(GateScenario running, boolean full) {
        int frames = 60;
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) running.step(i, full);
        return (System.nanoTime() - start) / 1e6 / frames;
    }
}
