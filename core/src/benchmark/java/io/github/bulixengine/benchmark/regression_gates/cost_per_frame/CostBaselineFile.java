package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** 費用の検査の基準値のファイル。読み方と比べ方は {@link CostBaseline}。 */
public final class CostBaselineFile {
    public static final Path PATH = Path.of("core/src/benchmark/baselines/cost-per-frame.txt");

    private CostBaselineFile() { }

    private static String text() throws IOException { return Files.exists(PATH) ? Files.readString(PATH, StandardCharsets.UTF_8) : ""; }

    public static CostBaseline read() throws IOException { return CostBaseline.parse(text()); }

    /** 測った値で書き直す。許容の内側の行は今の基準値のまま残す。 */
    public static void rewrite(Map<String, Map<String, Long>> measured, double tolerance) throws IOException {
        CostBaseline baseline = read();
        StringBuilder sb = new StringBuilder("# CostGateMain の基準値。./gradlew :core:costGate -Pcostgate.update で書き換える（差分を目で確認してからコミット）。\n");
        sb.append("# 条件: 新しい JVM・C1 だけ・ワーカー 1 本・FontResolver.FALLBACK・null バックエンド（cpu の行だけソフトウェア描画）・ウォームアップ ")
                .append(CostMeasurement.WARMUP).append(" + 計測 ").append(CostMeasurement.FRAMES).append(" フレーム。\n");
        sb.append("# allocBytes と classes は 1% を超えて増えたら赤、同じだけ減ったら costGate がその行を下げる。ほかの項目は完全一致で比べる。cold の行は新しい JVM の最初の 1 回。\n");
        measured.forEach((key, m) -> sb.append(key).append(" | ").append(CostBaseline.format(baseline.updated(key, m, tolerance))).append('\n'));
        Files.writeString(PATH, sb.toString(), StandardCharsets.UTF_8);
        System.out.println("COSTGATE baseline updated: " + PATH + " (" + measured.size() + " scenarios)");
    }

    /** 量が減った行の、その項目だけを下げる。 */
    public static void lower(Map<String, Map<String, Long>> lowered) throws IOException {
        Files.writeString(PATH, CostBaseline.lower(text(), lowered), StandardCharsets.UTF_8);
    }
}
