package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

/**
 * 費用の検査の設定（{@code -Pcostgate.…}）。
 *
 * @param update    基準値を取り直す
 * @param readonly  判定だけで、減った行の基準値も下げない（CI）
 * @param tolerance 量の許容（割合。既定 1%）
 * @param jvmArgs   子 JVM へ足す引数（検査が効くことの確認用。付けた実行の値は基準値にしない）
 * @param only      名前にこの文字列を含む場面だけ回す（手元の確認用）
 * @param parallel  子 JVM を同時に走らせる数。確保量は JIT の進み方に依らないので、並べても値は変わらない
 */
public record CostGateOptions(boolean update, boolean readonly, double tolerance, String jvmArgs, String only, int parallel) {
    public CostGateOptions {
        if (update && !only.isEmpty()) throw new IllegalArgumentException("costgate.only と costgate.update は併用できない（基準値の行が欠ける）");
    }

    public static CostGateOptions fromProperties() {
        return new CostGateOptions(Boolean.getBoolean("costgate.update"), Boolean.getBoolean("costgate.readonly"),
                Double.parseDouble(System.getProperty("costgate.tolerance", "0.01")), System.getProperty("costgate.jvmArgs", "").trim(),
                System.getProperty("costgate.only", "").trim(),
                Math.max(1, Integer.getInteger("costgate.parallel", Math.min(6, Runtime.getRuntime().availableProcessors() / 2))));
    }

    /** 量が減った行の基準値を下げてよいか（引数を足した実行の値は、既定の条件の基準値にしない）。 */
    public boolean mayLowerTheBaseline() { return !readonly && jvmArgs.isEmpty(); }
}
