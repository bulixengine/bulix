package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.Median;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 場面の表を上から順に、場面ごとに新しい JVM で測る。時間を見るので、子は同時に 1 つだけ動かす。 */
public final class GateMeasurement {
    private final MeasuredBuild build = MeasuredBuild.current();
    private final String only;

    private GateMeasurement(String only) { this.only = only; }

    /** 名前に {@code only} を含む場面（空なら全て）を測る。 */
    public static GateResults of(String only) throws Exception {
        GateMeasurement m = new GateMeasurement(only);
        return new GateResults(m.heap(), m.incrementalVersusFull(), m.latency());
    }

    private Map<GateRun, Double> heap() throws IOException, InterruptedException {
        Map<GateRun, Double> out = new LinkedHashMap<>();
        for (GateRun r : GateRun.matching(GateRun.ALL_HEAP, only)) {
            double mb = build.heapMb(r);
            out.put(r, mb);
            System.out.printf(Locale.ROOT, "GATE %-34s %.3f MB%n", r.key(), mb);
        }
        return out;
    }

    private Map<GateRun, Alternating> incrementalVersusFull() throws Exception {
        Map<GateRun, Alternating> out = new LinkedHashMap<>();
        for (GateRun r : GateRun.matching(GateRun.INCREMENTAL_VS_FULL, only)) {
            Alternating ab = Alternating.measure(() -> build.latency(r, true).meanMs(), () -> build.latency(r, false).meanMs());
            out.put(r, ab);
            System.out.printf(Locale.ROOT, "GATE %-34s inc=%.4f ms  full=%.4f ms (ratio=%.3fx)%n", r.key(), ab.current(), ab.base(), ab.ratio());
        }
        return out;
    }

    private Map<GateRun, GateResults.Latency> latency() throws IOException, InterruptedException {
        Map<GateRun, GateResults.Latency> out = new LinkedHashMap<>();
        for (GateRun r : GateRun.matching(GateRun.LATENCY, only)) {
            double[] ms = new double[Alternating.ROUNDS], refs = new double[Alternating.ROUNDS], ratios = new double[Alternating.ROUNDS];
            LatencySample last = null;
            for (int round = 0; round < ms.length; round++) {
                last = build.latency(r, false);
                ms[round] = last.meanMs();
                refs[round] = last.refMs();
                ratios[round] = last.meanMs() / last.refMs();
                last.notes().forEach(note -> System.out.println("  " + note));
            }
            GateResults.Latency result = new GateResults.Latency(Median.of(ms), Median.of(refs), Median.of(ratios));
            out.put(r, result);
            System.out.printf(Locale.ROOT, "GATE %-34s median=%.4f ms  ref=%.4f ms  ratio=%.3f  (last round: p50=%.4f ms p99=%.4f ms)%n",
                    r.key(), result.ms(), result.refMs(), result.ratio(), last.p50Ms(), last.p99Ms());
        }
        return out;
    }
}
