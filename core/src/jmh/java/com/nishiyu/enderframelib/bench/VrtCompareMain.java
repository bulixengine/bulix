package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.api.ReplayScenario;
import com.nishiyu.enderframelib.api.testing.InputScript;
import com.nishiyu.enderframelib.api.testing.Sampling;
import com.nishiyu.enderframelib.api.testing.UiCase;
import com.nishiyu.enderframelib.api.testing.UiDiff;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Playwright の見た目の回帰テストの実証（{@code core/src/bench-crossengine/px27/run-vrt.js}）と同じ 4 つの版を、{@link UiDiff} で比べる。
 * base どうしを {@code R} 回（揺れ）、各版を base と {@code D} 回（検出）、{@code threads} 本の並列で流し、版ごとに 1 行の JSON を出す。
 * <pre>
 *   ./gradlew :core:profile -Pprofile.main=com.nishiyu.enderframelib.bench.VrtCompareMain -Pprofile.args="20 5 6"
 * </pre>
 */
public final class VrtCompareMain {
    private VrtCompareMain() {}

    /** Playwright の台本と同じ: hover → ボタンを押す（250 ms 後に通知）→ スクロール箱でホイール。 */
    static final InputScript SCRIPT = InputScript.empty().move(200, 140, 100).click(700, 100, 240).wheel(1600, 190, 400, -5);

    public static void main(String[] args) throws Exception {
        int r = args.length > 0 ? Integer.parseInt(args[0]) : 20;
        int d = args.length > 1 ? Integer.parseInt(args[1]) : 5;
        int threads = args.length > 2 ? Integer.parseInt(args[2]) : 6;
        Sampling sampling = Sampling.every(50, 2500);
        UiDiff.between(cases("base"), cases("base"), SCRIPT, sampling); // 温める
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (String v : List.of("base", "layout", "motion", "text", "refactor")) {
                int n = "base".equals(v) ? r : d;
                List<Future<double[]>> fs = new ArrayList<>();
                List<UiDiff> diffs = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    fs.add(pool.submit(() -> {
                        long t0 = System.nanoTime();
                        UiDiff diff = UiDiff.between(cases("base"), cases(v), SCRIPT, sampling);
                        synchronized (diffs) { diffs.add(diff); }
                        return new double[] {(System.nanoTime() - t0) / 1e6};
                    }));
                }
                double[] ms = new double[n];
                for (int i = 0; i < n; i++) ms[i] = fs.get(i).get()[0];
                Arrays.sort(ms);
                long differing = diffs.stream().filter(x -> !x.isEmpty()).count();
                long pixel = diffs.stream().filter(x -> x.finding(UiDiff.Layer.PIXELS).isPresent()).count();
                long distinctReports = diffs.stream().map(UiDiff::report).distinct().count();
                UiDiff one = diffs.get(0);
                System.out.printf("RESULT {\"variant\":\"%s\",\"runs\":%d,\"anyLayer\":%d,\"pixels\":%d,\"distinctReports\":%d,\"msMedian\":%.0f,\"summary\":\"%s\"}%n",
                        v, n, differing, pixel, distinctReports, ms[n / 2], String.join(" ", one.summary()));
                if (!one.isEmpty()) System.out.println("REPORT " + v + "\n" + one.report());
            }
        } finally {
            pool.shutdownNow();
        }
        System.exit(0);
    }

    private static UiCase cases(String v) {
        return UiCase.of(ReplayScenario.variant(v)).setup(ReplayScenario::wire);
    }
}
