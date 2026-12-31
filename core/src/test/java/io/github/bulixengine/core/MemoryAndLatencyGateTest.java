package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view.InvalidationLevel;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.host.surface.StandaloneHost;
import io.github.bulixengine.core.l5_host.view.EngineView;
import io.github.bulixengine.core.MemoryAndLatencyGate.BaselineEntry;
import io.github.bulixengine.core.MemoryAndLatencyGate.ScenarioTarget;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l5_host.view.TestItem;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.model.FontResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * {@link MemoryAndLatencyGate} の単体検証・保持ヒープ検査・交互 A/B レイテンシ検査（計画書 §3.1 段 BX-165）。
 */
class MemoryAndLatencyGateTest {

    private static final class NoOpBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.walk.PreparedFrame frame) { }
        @Override public Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    @Test
    void baselineFileExistsAndCoversAllScenarios() throws IOException {
        Path baselinePath = MemoryAndLatencyGate.BASELINE;
        assertTrue(Files.isRegularFile(baselinePath), "基準値ファイルが無い: " + baselinePath);
        Map<String, BaselineEntry> entries = MemoryAndLatencyGate.readBaseline(baselinePath);
        for (String[] r : MemoryAndLatencyGate.HEAP_RUNS) {
            String key = "heap:" + r[0] + ":" + r[1];
            assertTrue(entries.containsKey(key), "ヒープ基準値が不足: " + key);
            assertTrue(entries.get(key).maxAllowed() > 0.0, "上限が正でない: " + key);
        }
        for (String[] r : MemoryAndLatencyGate.HEAP_PIXEL_RUNS) {
            String key = "heap-pixels:" + r[0] + ":" + r[1];
            assertTrue(entries.containsKey(key), "保つ層の画素のヒープ基準値が不足: " + key);
        }
        for (String[] r : MemoryAndLatencyGate.HEAP_STAGE_RUNS) {
            String key = "heap-stages:" + r[0] + ":" + r[1];
            assertTrue(entries.containsKey(key), "段の合計のヒープ基準値が不足: " + key);
        }
        for (String[] r : MemoryAndLatencyGate.AB_INC_VS_FULL_RUNS) {
            String key = "ab-inc-vs-full:" + r[0] + ":" + r[1];
            assertTrue(entries.containsKey(key), "交互 A/B 基準値が不足: " + key);
        }
        for (String[] r : MemoryAndLatencyGate.LATENCY_RUNS) {
            String key = "latency:" + r[0] + ":" + r[1];
            assertTrue(entries.containsKey(key), "レイテンシ基準値が不足: " + key);
        }
    }

    @Test
    void gateDetectsHeapAndLatencyRegressions() {
        Map<String, BaselineEntry> base = Map.of(
                "heap:showcase:open", new BaselineEntry(3.5, 6.0),
                "heap:varied-list-2000:open", new BaselineEntry(38.0, 50.0));
        assertTrue(MemoryAndLatencyGate.checkHeap(Map.of("heap:showcase:open", 4.0), base).isEmpty());
        List<String> heapFail = MemoryAndLatencyGate.checkHeap(Map.of("heap:varied-list-2000:open", 55.0), base);
        assertEquals(1, heapFail.size(), heapFail.toString());

        assertEquals(2.0, MemoryAndLatencyGate.median(new double[]{3.0, 1.0, 2.0}), 1e-6);
        assertEquals(2.5, MemoryAndLatencyGate.median(new double[]{1.0, 4.0, 2.0, 3.0}), 1e-6);

        assertTrue(MemoryAndLatencyGate.checkAbComparison("ok", new double[]{10, 11, 10}, new double[]{10.5, 10.2, 10.1}, 1.10).isEmpty());
        List<String> abFail = MemoryAndLatencyGate.checkAbComparison("slow", new double[]{10, 10, 10}, new double[]{13, 12.5, 14}, 1.10);
        assertEquals(1, abFail.size(), abFail.toString());
    }

    /** 決定 T（BX-173A）: latency は基準の仕事との比で判定する。機械が一様に遅くなっただけなら通り、場面だけが遅くなれば落ちる。 */
    @Test
    void latencyIsJudgedByRatioToReferenceWork() {
        Map<String, BaselineEntry> base = Map.of("latency:x:child", new BaselineEntry(0.5, 1.0));
        // 速い機械: 2 ms ÷ 4 ms = 0.5
        assertTrue(MemoryAndLatencyGate.checkLatencyRatios(
                Map.of("latency:x:child", new MemoryAndLatencyGate.LatencyResult(2.0, 4.0, 0.5)), base).isEmpty());
        // 機械が一様に 3 倍遅い（場面も基準も 3 倍）: 絶対値は 6 ms でも比は 0.5 のまま通る
        assertTrue(MemoryAndLatencyGate.checkLatencyRatios(
                Map.of("latency:x:child", new MemoryAndLatencyGate.LatencyResult(6.0, 12.0, 0.5)), base).isEmpty());
        // 場面だけが 3 倍遅い: 比 1.5 > 上限 1.0 で落ちる
        List<String> slow = MemoryAndLatencyGate.checkLatencyRatios(
                Map.of("latency:x:child", new MemoryAndLatencyGate.LatencyResult(6.0, 4.0, 1.5)), base);
        assertEquals(1, slow.size(), slow.toString());
        // 基準の行が無い・基準の仕事を測れなかった（NaN）なら落ちる（黙って通さない）
        assertEquals(1, MemoryAndLatencyGate.checkLatencyRatios(
                Map.of("latency:y:child", new MemoryAndLatencyGate.LatencyResult(1.0, 4.0, 0.25)), base).size());
        assertEquals(1, MemoryAndLatencyGate.checkLatencyRatios(
                Map.of("latency:x:child", new MemoryAndLatencyGate.LatencyResult(1.0, Double.NaN, Double.NaN)), base).size());
    }

    /** 基準の表に書く上限の比は、測った時の基準の仕事で以前の絶対値の上限（実測の 2 倍＋3 ms）と同じ幅になる。 */
    @Test
    void latencyCeilingRatioKeepsTheAbsoluteWidthAtMeasurementTime() {
        MemoryAndLatencyGate.LatencyResult r = new MemoryAndLatencyGate.LatencyResult(6.0, 4.0, 1.5);
        assertEquals(6.0 * 2.0 + 3.0, MemoryAndLatencyGate.latencyCeilingRatio(r) * r.refMs(), 1e-9);
    }

    @Test
    void latencyLineCarriesReferenceTimeAndOldChildrenParseAsNaN() {
        MemoryAndLatencyGate.LatencySample s = MemoryAndLatencyGate.parseLatency(
                "LATENCY scenario=a:b mode=inc meanMs=2.5000 p50Ms=2.4 p99Ms=3.1 refMs=4.2500");
        assertEquals(2.5, s.meanMs(), 1e-9);
        assertEquals(4.25, s.refMs(), 1e-9);
        MemoryAndLatencyGate.LatencySample old = MemoryAndLatencyGate.parseLatency(
                "LATENCY scenario=a:b mode=inc meanMs=2.5000 p50Ms=2.4 p99Ms=3.1");
        assertTrue(Double.isNaN(old.refMs()), "-Pgate.base の旧版の子 JVM は基準の仕事を出さない");
    }

    /** 基準の表の latency の行は比で、記録の欄の ms ÷ 基準の仕事の ms と合い、上限の比は実測の比より大きい。 */
    @Test
    void baselineLatencyRowsAreRatiosWithRecordedMilliseconds() throws IOException {
        Map<String, BaselineEntry> entries = MemoryAndLatencyGate.readBaseline(MemoryAndLatencyGate.BASELINE);
        java.util.Map<String, String> records = new java.util.HashMap<>();
        for (String line : Files.readAllLines(MemoryAndLatencyGate.BASELINE)) {
            String[] p = line.split("\\|");
            if (p.length >= 4 && p[0].trim().startsWith("latency:")) records.put(p[0].trim(), p[3].trim());
        }
        for (String[] r : MemoryAndLatencyGate.LATENCY_RUNS) {
            String key = "latency:" + r[0] + ":" + r[1];
            String rec = records.get(key);
            assertTrue(rec != null && rec.startsWith("ms=") && rec.contains(" ref="), "記録の欄（ms= ref=）が無い: " + key);
            double ms = Double.parseDouble(rec.substring(3, rec.indexOf(' ')));
            double ref = Double.parseDouble(rec.substring(rec.indexOf("ref=") + 4));
            BaselineEntry b = entries.get(key);
            assertEquals(ms / ref, b.valueMbOrMs(), Math.max(0.15 * b.valueMbOrMs(), 0.01),
                    "比の欄は記録の ms ÷ 基準の仕事の ms（ラウンドごとの比の中央値なので少しずれてよい）: " + key);
            assertTrue(b.maxAllowed() > b.valueMbOrMs(), "上限の比が実測の比以下: " + key);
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
        Map<String, BaselineEntry> e = MemoryAndLatencyGate.readBaseline(MemoryAndLatencyGate.BASELINE);
        Map<String, Double> ceilings = new java.util.HashMap<>(Map.of(
                "heap:varied-list-2000:open", 13.5, "heap:varied-list-2000:hover", 13.5,
                "heap:large-list-2000:open", 4.1, "heap:large-list-2000:child", 4.1,
                "latency:varied-list-2000:fontsize", 9.9, "latency:varied-list-2000:inherited", 4.3,
                "latency:large-list-8000:child", 0.58,
                "ab-inc-vs-full:showcase:hover", 0.70, "ab-inc-vs-full:showcase:text", 0.30));
        ceilings.putAll(Map.of("heap-stages:varied-list-2000:open", 10.7, "heap-stages:large-list-2000:open", 4.1));
        for (Map.Entry<String, Double> c : ceilings.entrySet()) {
            BaselineEntry b = e.get(c.getKey());
            assertTrue(b != null, "基準の表に行が無い: " + c.getKey());
            assertTrue(b.maxAllowed() <= c.getValue() + 1e-9, "上限が BX-173 の完了ゲートより緩い: " + c.getKey() + " " + b.maxAllowed() + " > " + c.getValue());
        }
    }

    /** 基準の仕事は決まった計算で（検査和が毎回同じ）、エンジンの型を使わない（エンジンを変えても基準は動かない）。 */
    @Test
    void referenceWorkIsDeterministicAndIndependentOfTheEngine() throws IOException {
        assertEquals(ReferenceWork.CHECKSUM, ReferenceWork.once());
        assertEquals(ReferenceWork.CHECKSUM, ReferenceWork.once());
        String src = Files.readString(Path.of("core/src/test/java/io/github/bulixengine/core/ReferenceWork.java"));
        for (String line : src.split("\\R")) {
            if (line.startsWith("import ")) {
                assertTrue(line.startsWith("import java."), "基準の仕事が JDK の外を使う: " + line);
                assertFalse(line.contains("java.util.Map") || line.contains("java.util.List") || line.contains("java.util.HashMap")
                        || line.contains("java.util.Comparator"), "JDK の共有の呼び出し口を使う（場面の JIT の型の記録を汚す）: " + line);
            }
        }
        assertFalse(src.contains("bulixengine.core.") || src.contains("bulixengine.common."),
                "基準の仕事がエンジンの型を名指しする");
    }

    @Test
    void retainedHeapInFreshChildJvmStaysWithinBaseline() throws Exception {
        String cp = System.getProperty("java.class.path");
        Map<String, BaselineEntry> baseline = MemoryAndLatencyGate.readBaseline(MemoryAndLatencyGate.BASELINE);
        for (String[] pair : new String[][]{{"showcase", "open"}, {"large-list-2000", "open"}}) {
            String key = "heap:" + pair[0] + ":" + pair[1];
            Process p = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dbulix.threads=1", "-Xmx1g",
                    "-cp", cp, MemoryAndLatencyGate.class.getName(), "child", "heap", pair[0], pair[1])
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes());
            assertEquals(0, p.waitFor(), out);
            double mb = -1;
            for (String line : out.split("\\R")) {
                if (line.startsWith("HEAP ")) {
                    for (String tok : line.split("\\s+")) {
                        if (tok.startsWith("mb=")) mb = Double.parseDouble(tok.substring(3));
                    }
                }
            }
            assertTrue(mb >= 0, "HEAP 出力が見つからない:\n" + out);
            BaselineEntry cap = baseline.get(key);
            assertTrue(mb <= cap.maxAllowed(), key + " 保持ヒープ超過: " + mb + " > " + cap.maxAllowed());
        }
    }

    @Test
    @Tag("timing")
    void alternatingAbIncrementalBeatsFullRebuild() throws IOException {
        String html = MemoryAndLatencyGate.largeList(500);
        NoOpBackend backend = new NoOpBackend();
        try (StandaloneHost v = new StandaloneHost(html, MemoryAndLatencyGate.VIEWPORT_W, MemoryAndLatencyGate.VIEWPORT_H, FontResolver.FALLBACK)) {
            long[] now = {1000};
            v.frame(now[0], backend, true);
            ScenarioTarget t = ScenarioTarget.find(v, "large-list-500");
            StandaloneHost[] box = {v};
            for (int i = 0; i < 60; i++) {
                MemoryAndLatencyGate.step("text", box, backend, t, now, i, html, (i & 1) == 0);
            }
            double[] incRounds = new double[3], fullRounds = new double[3];
            for (int r = 0; r < 3; r++) {
                if ((r & 1) == 0) {
                    fullRounds[r] = measureMeanMs("text", box, backend, t, now, html, true);
                    incRounds[r] = measureMeanMs("text", box, backend, t, now, html, false);
                } else {
                    incRounds[r] = measureMeanMs("text", box, backend, t, now, html, false);
                    fullRounds[r] = measureMeanMs("text", box, backend, t, now, html, true);
                }
            }
            double incMedianMs = MemoryAndLatencyGate.median(incRounds);
            double fullMedianMs = MemoryAndLatencyGate.median(fullRounds);
            assertFalse(Double.isNaN(incMedianMs));
            assertTrue(incMedianMs < fullMedianMs,
                    "交互 A/B で増分が全再計算より遅い: inc=" + incMedianMs + " ms, full=" + fullMedianMs + " ms");
        }
    }

    private static double measureMeanMs(String scenario, StandaloneHost[] view, RenderBackend backend,
                                        ScenarioTarget t, long[] now, String html, boolean full) {
        int frames = 60;
        long totalNs = 0;
        for (int i = 0; i < frames; i++) {
            long t0 = System.nanoTime();
            MemoryAndLatencyGate.step(scenario, view, backend, t, now, i, html, full);
            totalNs += System.nanoTime() - t0;
            if (full) view[0].ui().markInvalidation(InvalidationLevel.RELAYOUT);
        }
        return totalNs / 1e6 / frames;
    }
}
