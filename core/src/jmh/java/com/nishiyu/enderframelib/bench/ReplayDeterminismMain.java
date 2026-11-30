package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.api.ReplayScenario;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * PX の比較実験（Chrome の {@code chrome-headless-shell --deterministic-mode} と同じ頁・同じ入力の列）: {@link ReplayScenario} を
 * {@code threads} 本の並列で各 {@code runs} 回流し、51 標本（0〜2500 ms・50 ms おき）の画素と状態の列がいくつの軌跡に分かれたかと、
 * 1 回の再生の所要時間を 1 行の JSON で出す。{@code burners} 本の空回りのスレッドで CPU を取り合わせられる。
 * <pre>
 *   ./gradlew :core:profile -Pprofile.main=com.nishiyu.enderframelib.bench.ReplayDeterminismMain -Pprofile.args="base 6 6 0"
 * </pre>
 * 引数: {@code <base|fork|full> <runs> <threads> <burners>}（fork は遷移 800 ms linear・回転 2 s の別案、full はプログラムからのスムーズスクロールを含む版）。
 */
public final class ReplayDeterminismMain {
    private ReplayDeterminismMain() {}

    private record Sample(String key, double ms) {}

    public static void main(String[] args) throws Exception {
        String variant = args.length > 0 ? args[0] : "base";
        int runs = args.length > 1 ? Integer.parseInt(args[1]) : 6;
        int threads = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        int burners = args.length > 3 ? Integer.parseInt(args[3]) : 0;
        String page = "fork".equals(variant) ? ReplayScenario.page("800ms linear", "2s") : ReplayScenario.page();
        boolean full = "full".equals(variant); // プログラムからのスムーズスクロールを含む全部入りの版（ReplayScenario#runFull）

        long c0 = System.nanoTime();
        Sample cold = once(page, full); // この JVM で最初の再生（JIT が温まる前）
        double coldMs = (System.nanoTime() - c0) / 1e6;
        once(page, full);

        List<Thread> burn = new ArrayList<>();
        for (int i = 0; i < burners; i++) {
            Thread t = new Thread(() -> { long x = 0; while (!Thread.currentThread().isInterrupted()) x += x * 31 + 7; });
            t.setDaemon(true);
            t.start();
            burn.add(t);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Sample>> futures = new ArrayList<>();
        for (int i = 0; i < threads * runs; i++) futures.add(pool.submit(() -> once(page, full)));
        Map<String, Integer> groups = new LinkedHashMap<>();
        groups.merge(cold.key(), 1, Integer::sum);
        double[] ms = new double[futures.size()];
        for (int i = 0; i < futures.size(); i++) {
            Sample s = futures.get(i).get();
            groups.merge(s.key(), 1, Integer::sum);
            ms[i] = s.ms();
        }
        pool.shutdown();
        burn.forEach(Thread::interrupt);
        Arrays.sort(ms);
        StringBuilder g = new StringBuilder();
        for (var e : groups.entrySet()) g.append(g.isEmpty() ? "" : ",").append('"').append(e.getKey()).append("\":").append(e.getValue());
        System.out.printf("RESULT {\"variant\":\"%s\",\"threads\":%d,\"runsPerThread\":%d,\"burners\":%d,\"replays\":%d,\"trajectories\":%d,"
                        + "\"groups\":{%s},\"coldMs\":%.1f,\"msMedian\":%.1f,\"msMin\":%.1f,\"msMax\":%.1f,\"cores\":%d}%n",
                variant, threads, runs, burners, ms.length + 1, groups.size(), g, coldMs, ms[ms.length / 2], ms[0], ms[ms.length - 1],
                Runtime.getRuntime().availableProcessors());
        System.exit(0);
    }

    /** 1 回の再生: 画素と状態の列をまとめた鍵（同じ軌跡なら同じ鍵）と、所要時間。 */
    private static Sample once(String page, boolean full) {
        long t0 = System.nanoTime();
        ReplayScenario.Run r = full ? ReplayScenario.runFull(50, 2500) : ReplayScenario.run(page, 50, 2500);
        double ms = (System.nanoTime() - t0) / 1e6;
        long h = 1469598103934665603L;
        for (long p : r.pixels()) h = (h ^ p) * 1099511628211L;
        h = (h ^ Arrays.hashCode(r.states())) * 1099511628211L;
        return new Sample(Long.toHexString(h), ms);
    }
}
