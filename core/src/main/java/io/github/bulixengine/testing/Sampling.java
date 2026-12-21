package io.github.bulixengine.testing;

import org.jetbrains.annotations.ApiStatus;

/**
 * 標本を採る時刻: {@code 0, stepMs, 2·stepMs, … ≤ endMs}。その間はホストと同じく {@code frameMs} おきにフレームを出す
 * （補間・rAF・スクロールの減速はフレームの刻みに依るので、刻みも決めて揃える）。
 *
 * @param stepMs  標本の間隔（ms）
 * @param endMs   最後の標本の時刻（ms）
 * @param frameMs 標本の間のフレームの間隔（ms。既定 16 = 60 Hz）
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record Sampling(int stepMs, int endMs, int frameMs) {

    public Sampling {
        if (stepMs <= 0 || frameMs <= 0) throw new IllegalArgumentException("stepMs and frameMs must be positive");
        if (endMs < 0) throw new IllegalArgumentException("endMs must be >= 0");
    }

    /** {@code stepMs} おきに {@code endMs} まで、間は 16 ms おきのフレーム。 */
    public static Sampling every(int stepMs, int endMs) {
        return new Sampling(stepMs, endMs, 16);
    }

    /** 標本の数。 */
    public int count() {
        return endMs / stepMs + 1;
    }
}
