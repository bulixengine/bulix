package io.github.bulixengine.core.l1_base.primitives;

/**
 * レイアウト座標の格子（1/64 px。Chrome の {@code LayoutUnit} と同じ分解能）。
 *
 * <p>座標は float のままだが、<b>縦方向の寸法の源（行の高さ）をこの格子に載せる</b>ことで、
 * 格子の倍数どうしの加減算が float で厳密になる（絶対値が {@link #EXACT_LIMIT} 未満の間は仮数部に収まる）。
 * すると「部分木を小数ぶん平行移動した結果」が「原点を変えて置き直した結果」とビット単位で一致するので、
 * 整数ぶんの移動に限っていた平行移動の近道（{@code LayoutBox.layout}）を格子の倍数へ広げられる。
 */
public final class LayoutUnit {
    private LayoutUnit() {}

    public static final int SCALE = 64;
    /**
     * この絶対値未満なら、格子の倍数は float の仮数部（24 bit）に収まり、和も厳密になる（2^24 / 64 = 2^18）。
     * 和そのものがこの範囲に収まることは、呼び出し側が余裕を見て確かめる（{@link #SHIFT_MARGIN}）。
     */
    public static final float EXACT_LIMIT = 262144f;
    /** 平行移動の原点の絶対値に取る余裕（部分木の内側の相対位置と移動量がこの範囲に収まる前提）。 */
    public static final float SHIFT_MARGIN = 16384f;

    /** 最も近い格子点へ丸める。非有限値・極端に大きい値はそのまま返す。 */
    public static float snap(float v) {
        if (!(Math.abs(v) < EXACT_LIMIT)) return v;
        return Math.round(v * SCALE) / (float) SCALE;
    }

    /** 格子の上の長さ {@code total} を {@code n} 個に等しく分けた 1 つ分（格子の上。0 の側へ切り捨てる。Chrome の {@code LayoutUnit} の割り算と同じ）。 */
    public static float share(float total, int n) {
        if (!(Math.abs(total) < EXACT_LIMIT)) return total / n;
        return Math.round(total * SCALE) / n / (float) SCALE;
    }

    /**
     * 格子の上の長さ {@code total} を {@code n} 個に等しく分けたときの、初めの {@code i} 個分（最も近い格子点。ちょうど半分は大きい側）。割り切れない
     * 余りは {@code i} が進むにつれて配られ、{@code i == n} で {@code total} そのものになる。1 つ分を足し重ねないので、どこで区切って足しても同じ値。
     */
    public static float share(float total, int n, int i) {
        if (!(Math.abs(total) < EXACT_LIMIT)) return total / n * i;
        long twice = 2L * Math.round(total * SCALE) * i + n;
        return Math.floorDiv(twice, 2L * n) / (float) SCALE;
    }
}
