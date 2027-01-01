package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 測った値と基準の表の上限を比べ、超えた行を文にする。基準の行が無い場面も不合格にする（黙って通さない）。 */
public final class GateVerdict {
    private final List<String> failures = new ArrayList<>();

    private GateVerdict() { }

    public static List<String> failures(GateResults measured, GateBaseline baseline) {
        GateVerdict v = new GateVerdict();
        measured.heapMb().forEach((run, mb) -> v.heap(run.key(), mb, baseline.row(run.key())));
        measured.versus().forEach((run, ab) -> {
            GateBaseline.Row row = baseline.row(run.key());
            v.ratio(run.key(), ab, row != null ? row.maxAllowed() : run.maxRatio());
        });
        measured.latency().forEach((run, r) -> v.latency(run.key(), r, baseline.row(run.key())));
        return v.failures;
    }

    private void heap(String key, double mb, GateBaseline.Row row) {
        if (row == null) failures.add(key + ": ヒープ基準値が無い（-Pgate.update で追加）");
        else if (mb > row.maxAllowed()) {
            failures.add(String.format(Locale.ROOT, "%s: 保持ヒープ超過 %.2f MB > 上限 %.2f MB（基準 %.2f MB）", key, mb, row.maxAllowed(), row.measured()));
        }
    }

    private void ratio(String key, Alternating ab, double maxRatio) {
        String failure = slower(key, ab, maxRatio);
        if (failure != null) failures.add(failure);
    }

    private void latency(String key, GateResults.Latency r, GateBaseline.Row row) {
        if (row == null) failures.add(key + ": latency の基準値が無い（-Pgate.update で追加）");
        else if (!(r.ratio() <= row.maxAllowed())) { // 測れなかった（NaN）行も不合格
            failures.add(String.format(Locale.ROOT, "%s: 基準の仕事との比 %.3f > 上限 %.3f（基準 %.3f。%.4f ms ÷ 基準の仕事 %.4f ms）",
                    key, r.ratio(), row.maxAllowed(), row.measured(), r.ms(), r.refMs()));
        }
    }

    /** 比が上限を超えたときの文（超えなければ null）。 */
    static String slower(String key, Alternating ab, double maxRatio) {
        if (ab.ratio() <= maxRatio) return null;
        return String.format(Locale.ROOT, "%s: 交互 A/B 比 %.3fx > 上限 %.3fx (base=%.4f ms, cur=%.4f ms)", key, ab.ratio(), maxRatio, ab.base(), ab.current());
    }
}
