package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import io.github.bulixengine.benchmark.ChildJvm;
import io.github.bulixengine.benchmark.stage_profiling.FineProfileMain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** 場面ごとに新しい JVM で {@link FineProfileMain} を走らせ、{@code COST} の行（確保量と経路の回数）を読む。 */
public final class CostMeasurement {
    static final int WARMUP = 60, FRAMES = 120;

    private CostMeasurement() { }

    /** 全ての場面の値（場面の名前 → 項目 → 値。順は場面の並び）。 */
    public static Map<String, Map<String, Long>> of(List<CostScenario> scenarios, CostGateOptions options) throws Exception {
        long started = System.nanoTime();
        Map<String, Map<String, Long>> measured = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(options.parallel());
        try {
            Map<String, Future<Map<String, Long>>> pending = new LinkedHashMap<>();
            for (CostScenario s : scenarios) pending.put(s.key(), pool.submit(() -> one(s, options.jvmArgs())));
            for (var e : pending.entrySet()) measured.put(e.getKey(), e.getValue().get());
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        } finally {
            pool.shutdownNow();
        }
        System.out.printf("COSTGATE %d scenarios in %.0f s (parallel %d)%n", measured.size(), (System.nanoTime() - started) / 1e9, options.parallel());
        return measured;
    }

    private static Map<String, Long> one(CostScenario s, String extraJvmArgs) throws IOException, InterruptedException {
        long started = System.nanoTime();
        List<String> jvm = new ArrayList<>(List.of("-Dbulix.threads=1", "-Xmx1g", "-XX:TieredStopAtLevel=1", "-Dprofile.warmup=" + WARMUP));
        if (!extraJvmArgs.isEmpty()) jvm.addAll(List.of(extraJvmArgs.split("\\s+")));
        Map<String, Long> cost = CostBaseline.fields(ChildJvm.result(ChildJvm.command(jvm, System.getProperty("java.class.path"), FineProfileMain.class,
                s.scenario(), s.doc(), String.valueOf(FRAMES), s.backend()), "COST "));
        System.out.printf("measured %s (%.1f s) %s%n", s.key(), (System.nanoTime() - started) / 1e9, CostBaseline.format(cost));
        return cost;
    }
}
