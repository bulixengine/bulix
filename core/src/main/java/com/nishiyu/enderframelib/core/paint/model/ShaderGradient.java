package com.nishiyu.enderframelib.core.paint.model;

import java.util.Arrays;

/**
 * シェーダーが画素ごとに計算して描く多段のグラデーション（{@code Gradients#shaderGradient}。1 つの描く命令。M9-3B ②）。帯や格子に刻まない
 * ので、継ぎ目も段もない。色はプリマルチプライドで補間する。
 *
 * <p>画素の位置から、停止点の位置と同じ尺度の値 {@code u} を求める。
 * <ul>
 *   <li>線形: {@code (g0, g1, g2) = (dx, dy, offset)}、{@code u = dx*x + dy*y + offset}（線の長さを 1 とした位置）</li>
 *   <li>放射: {@code (g0, g1, g2, g3) = (cx, cy, 1/rx, 1/ry)}、{@code u = |((x-cx)/rx, (y-cy)/ry)|}</li>
 *   <li>円錐: {@code (g0, g1, g2) = (cx, cy, 開始角(周))}、{@code u = 真上から時計回りの角(周) - 開始角} の小数部</li>
 * </ul>
 * 繰り返し（{@code repeatPeriod > 0}）なら {@code u} を {@code [repeatOrigin, repeatOrigin + repeatPeriod)} に畳む。
 *
 * <p>敷き詰め（{@link Tiling}）を持てば、{@code u} を求める前に画素の位置を最初のタイルへ畳み、タイルの間の隙間（{@code background-repeat:
 * space}）は塗らない。背景・マスクの層の全てのタイルが 1 つの命令になる（M9-3B ②）。
 *
 * <p>停止点 {@code positions}（{@code u} の尺度。減らない並び。2 つ以上）・色 {@code colors}（ARGB）・区間ごとの補間のヒントの指数
 * {@code hints}（区間 {@code i} は停止点 {@code i}〜{@code i+1}。無ければ 1）。{@code u} を塗る区間は、位置が {@code u} 以下の最後の停止点
 * （0〜{@code n−2}。{@link #segmentAt}）から始まる区間で、同じ位置に並んだ停止点は後ろの区間（色の切り替わり）。区間の中の割合 {@code t}
 * は 0〜1 に切り詰めるので、最初の停止点の手前と最後の停止点の先は端の色が伸びる。
 *
 * <p>何が壊れていたか: 以前は区間（2 色）ごとに 1 つの命令を作り、同じ矩形に重ねて描いた（範囲の外を捨てる印で 1 区間だけが塗る）。補間の
 * 色空間の指定（{@code in oklab} など）は区間を 32 に刻むので、1 つの背景のタイルが最大 512 の命令になり、CPU の描画器は区間を束ね直していた。
 * 配列は呼び出し側で書き換えない。
 */
public record ShaderGradient(int kind, float g0, float g1, float g2, float g3, float repeatOrigin, float repeatPeriod,
                             float[] positions, float[] hints, int[] colors, Tiling tiling) {
    public static final int LINEAR = 1;
    public static final int RADIAL = 2;
    public static final int CONIC = 3;

    public ShaderGradient {
        if (positions.length < 2 || colors.length != positions.length || hints.length != positions.length - 1) {
            throw new IllegalArgumentException("停止点は 2 つ以上、色は停止点と同じ数、ヒントは区間の数");
        }
        if (tiling == null) tiling = Tiling.NONE;
    }

    /** 敷き詰めない（1 つのタイルの）グラデーション。 */
    public ShaderGradient(int kind, float g0, float g1, float g2, float g3, float repeatOrigin, float repeatPeriod,
                          float[] positions, float[] hints, int[] colors) {
        this(kind, g0, g1, g2, g3, repeatOrigin, repeatPeriod, positions, hints, colors, Tiling.NONE);
    }

    /**
     * 敷き詰めの格子（背景・マスクの層のタイル。CSS Backgrounds 3 §3.4〜§3.6）: 最初のタイルの左上 {@code (x, y)}、軸ごとの並びの間隔
     * {@code stepX}・{@code stepY}（0 はその軸に並べない）、タイルの大きさ {@code w × h}（間隔より小さければ残りは隙間）。座標は項目の局所の座標。
     */
    public record Tiling(float x, float y, float stepX, float stepY, float w, float h) {
        public static final Tiling NONE = new Tiling(0f, 0f, 0f, 0f, 0f, 0f);

        /** 敷き詰めるか（どちらかの軸に並べる）。 */
        public boolean tiles() {
            return stepX > 0f || stepY > 0f;
        }

        /** 縦に隙間があるか（行の位置で色が塗る・塗らないに分かれる）。 */
        public boolean gapsY() {
            return stepY > 0f && h < stepY;
        }

        /** 横に隙間があるか。 */
        public boolean gapsX() {
            return stepX > 0f && w < stepX;
        }

        /**
         * 位置 {@code v} を {@code origin} から間隔 {@code step} ごとに畳んだ {@code [0, step)} の位置（シェーダーと同じ式）。割り算の丸めで外へ
         * 1 ulp はみ出した値は畳み直す。隙間は間隔がタイルより広い軸の {@code [大きさ, 間隔)}。描画器は継ぎ目・隙間の境から半画素の内の画素を
         * 両側の色で混ぜるので（{@code GradientRamp#colorAtPoint}・シェーダーの op 5）、境の上の点がどちらへ畳まれても色はなめらかにつながる。
         */
        public static float fold(float v, float origin, float step) {
            float d = v - origin;
            d -= step * (float) Math.floor(d / step);
            if (d >= step) d -= step;
            if (d < 0f) d += step;
            return d;
        }

        Tiling shift(float dx, float dy) {
            return this == NONE || dx == 0f && dy == 0f ? this : new Tiling(x + dx, y + dy, stepX, stepY, w, h);
        }
    }

    /** 敷き詰め {@code t} を持つ同じグラデーション。 */
    public ShaderGradient tiled(Tiling t) {
        return new ShaderGradient(kind, g0, g1, g2, g3, repeatOrigin, repeatPeriod, positions, hints, colors, t);
    }

    /** 停止点の数。 */
    public int stopCount() {
        return positions.length;
    }

    /** 位置 {@code u} を塗る区間の番号（位置が {@code u} 以下の最後の停止点。0〜{@code n−2}）。シェーダーと同じ二分探索。 */
    public int segmentAt(float u) {
        int lo = 0, hi = positions.length - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (positions[mid] <= u) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** 区間 {@code i} の中の位置 {@code u} の割合（0〜1 に切り詰め、ヒントの指数を掛けた値）。シェーダーと同じ式。 */
    public float t(int i, float u) {
        float p0 = positions[i], p1 = positions[i + 1];
        float t = p1 > p0 ? Math.clamp((u - p0) / (p1 - p0), 0f, 1f) : (u >= p1 ? 1f : 0f);
        float e = hints[i];
        return e != 1f ? (float) Math.pow(t, e) : t;
    }

    /**
     * 形の値 {@code i}（0〜2。{@code g0}〜{@code g2}）を、座標を {@code (dx, dy)} ずらした座標系で読んだ値（描く項目の基準のずれ
     * {@code PaintItem#shapeShiftX} を足すときに、オブジェクトを作らずに同じ値を読む。M3b-4.30f）。
     */
    public float shifted(int i, float dx, float dy) {
        float v = i == 0 ? g0 : i == 1 ? g1 : g2;
        if (dx == 0f && dy == 0f) return v;
        if (kind == LINEAR) return i == 2 ? (float) ((double) g2 - ((double) g0 * dx + (double) g1 * dy)) : v;
        return i == 0 ? g0 + dx : i == 1 ? g1 + dy : v;
    }

    /** 座標を (dx, dy) だけ平行移動した座標系で同じグラデーションになるよう位置パラメータをずらす。 */
    public ShaderGradient offset(float dx, float dy) {
        if (dx == 0f && dy == 0f) return this;
        return new ShaderGradient(kind, shifted(0, dx, dy), shifted(1, dx, dy), shifted(2, dx, dy), g3, repeatOrigin, repeatPeriod,
                positions, hints, colors, tiling.shift(dx, dy));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ShaderGradient g && kind == g.kind && g0 == g.g0 && g1 == g.g1 && g2 == g.g2 && g3 == g.g3
                && repeatOrigin == g.repeatOrigin && repeatPeriod == g.repeatPeriod && tiling.equals(g.tiling)
                && Arrays.equals(positions, g.positions) && Arrays.equals(hints, g.hints) && Arrays.equals(colors, g.colors);
    }

    @Override
    public int hashCode() {
        int h = java.util.Objects.hash(kind, g0, g1, g2, g3, repeatOrigin, repeatPeriod, tiling);
        h = h * 31 + Arrays.hashCode(positions);
        h = h * 31 + Arrays.hashCode(hints);
        return h * 31 + Arrays.hashCode(colors);
    }

    @Override
    public String toString() {
        return "ShaderGradient[kind=" + kind + ", g=(" + g0 + ", " + g1 + ", " + g2 + ", " + g3 + "), repeat=" + repeatOrigin + "+" + repeatPeriod
                + ", positions=" + Arrays.toString(positions) + ", colors=" + Arrays.toString(colors)
                + (tiling.tiles() ? ", tiling=" + tiling : "") + "]";
    }
}
