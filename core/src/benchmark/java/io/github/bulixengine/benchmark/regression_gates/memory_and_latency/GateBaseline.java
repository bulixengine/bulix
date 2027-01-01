package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 基準の表（場面の名前 → 測った値と上限）の読み書き。 */
public final class GateBaseline {
    static final Path PATH = Path.of("core/src/benchmark/baselines/memory-and-latency.txt");

    private final Map<String, Row> rows = new LinkedHashMap<>();

    /** 1 行: 測った値（ヒープは MB、時間は比）と上限。 */
    record Row(double measured, double maxAllowed) { }

    private GateBaseline() { }

    public static GateBaseline read() throws IOException {
        GateBaseline b = new GateBaseline();
        for (String line : Files.readAllLines(PATH, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\\|"); // 4 欄目（latency の ms と基準の仕事の ms）は記録だけ
            b.rows.put(p[0].trim(), new Row(Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim())));
        }
        return b;
    }

    /** 場面 {@code key} の行（無ければ null）。 */
    Row row(String key) { return rows.get(key); }

    /** 測った値で書き直す。{@code heap-pixels}・{@code heap-stages} の上限は手で置いた値を保つ。 */
    public static void rewrite(GateResults measured) throws IOException {
        GateBaseline old = read();
        StringBuilder sb = new StringBuilder("""
                # MemoryAndLatencyGate 基準値（キー | 基準値 | 上限）。./gradlew :core:memoryAndLatencyGate -Pgate.update で更新。
                # 内部カウンタ（memo*）不使用。ヒープは MB、交互 A/B は inc/full 比。
                # latency は 基準の仕事（ReferenceWork）との比 | 上限の比 | 記録（1 フレームの ms・基準の仕事の ms）。上限は実測の 2 倍＋3 ms を比に直した値（決定 T）。
                """);
        measured.heapMb().forEach((run, mb) -> {
            Row kept = run.kind() == GateRun.Kind.HEAP ? null : old.row(run.key());
            sb.append(String.format(Locale.ROOT, "%s | %.3f | %.3f%n", run.key(), mb, kept != null ? kept.maxAllowed() : heapCeiling(run.kind(), mb)));
        });
        measured.versus().forEach((run, ab) -> sb.append(String.format(Locale.ROOT, "%s | %.4f | %.4f%n", run.key(), ab.ratio(), run.maxRatio())));
        measured.latency().forEach((run, r) -> sb.append(String.format(Locale.ROOT, "%s | %.4f | %.4f | ms=%.4f ref=%.4f%n",
                run.key(), r.ratio(), latencyCeiling(r), r.ms(), r.refMs())));
        Files.writeString(PATH, sb.toString(), StandardCharsets.UTF_8);
        System.out.println("MEMORY_AND_LATENCY_GATE baseline updated: " + PATH);
    }

    /** 新しい行のヒープの上限: 段の合計は実測の 1.1 倍（0.1 MB に切り上げ）、ほかは実測の 1.25 倍＋2 MB。 */
    private static double heapCeiling(GateRun.Kind kind, double mb) {
        return kind == GateRun.Kind.HEAP_OF_STAGES ? Math.ceil(mb * 11.0) / 10.0 : mb * 1.25 + 2.0;
    }

    /** latency の上限の比: 実測の 2 倍＋3 ms（以前の絶対値の上限と同じ幅を、測った時の基準の仕事で比に直す）。 */
    static double latencyCeiling(GateResults.Latency r) { return r.ratio() * 2.0 + 3.0 / r.refMs(); }
}
