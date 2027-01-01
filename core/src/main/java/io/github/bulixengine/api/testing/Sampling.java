package io.github.bulixengine.api.testing;

import org.jetbrains.annotations.ApiStatus;

/**
 * 標本を採る時刻: {@code 0, stepMs, 2·stepMs, … ≤ endMs}。その間はホストと同じく {@code frameMs} おきにフレームを出す
 * （時刻は 1 ミリ秒より細かくてよい。例 240 Hz は {@code new Sampling(50, 1000, 1000.0 / 240)}。補間・rAF・スクロールの減速はフレームの刻みに依るので、刻みも決めて揃える）。
 *
 * @param stepMs  標本の間隔（ms）
 * @param endMs   最後の標本の時刻（ms）
 * @param frameMs 標本の間のフレームの間隔（ms。既定 16 = 60 Hz）
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record Sampling(double stepMs, double endMs, double frameMs) {

    public Sampling {
        if (!(stepMs > 0) || !(frameMs > 0) || Double.isInfinite(stepMs)) throw new IllegalArgumentException("stepMs and frameMs must be positive");
        if (!(endMs >= 0) || Double.isInfinite(endMs)) throw new IllegalArgumentException("endMs must be >= 0");
    }

    /** {@code stepMs} おきに {@code endMs} まで、間は 16 ms おきのフレーム。 */
    public static Sampling every(double stepMs, double endMs) {
        return new Sampling(stepMs, endMs, 16);
    }

    /** 標本の数。 */
    public int count() {
        return steps(endMs, stepMs) + 1;
    }

    /** {@code i} 番目の標本の時刻（ms）。 */
    double at(int i) {
        return i * stepMs;
    }

    /** {@code span} に {@code step} が幾つ入るか（割り切れる組の計算の誤差で 1 つ減らさない）。 */
    static int steps(double span, double step) {
        return (int) Math.floor(span / step + 1e-9);
    }

    /** 報告とファイルに書く時刻（整数なら小数点を付けない）。 */
    static String text(double ms) {
        return ms == Math.rint(ms) && Math.abs(ms) < 1e15 ? Long.toString((long) ms) : Double.toString(ms);
    }
}
