package io.github.bulixengine.core.l4_paint.paint_item.gradient_paint;

/**
 * 敷き詰めの格子（背景・マスクの層のタイルと枠画像の辺の区画。CSS Backgrounds 3 §3.4〜§3.6・§6.5）: 最初のタイルの左上 {@code (x, y)}、軸ごとの
 * 並びの間隔 {@code stepX}・{@code stepY}（0 はその軸に並べない）、タイルの大きさ {@code w × h}（間隔より小さければ残りは隙間）。座標は項目の
 * 局所の座標（項目の箱と同じ座標系）。
 *
 * <p>全てのタイルを 1 つの命令にし、描画器が画素の位置を最初のタイルへ畳む（{@link #fold}）。グラデーション（{@link ShaderGradient#tiling()}）
 * と画像の項目（{@code PaintItem#imageTiling()}）が同じ格子を持つ。継ぎ目・隙間の境から半画素の内の画素は、CPU（{@code GradientRamp#colorAtPoint}・
 * {@code ImageOp}）と GPU のシェーダー（{@code tileAxis}）が同じ式で両側の色を被覆率で混ぜる（BX-323B ②）。</p>
 *
 * <p>何が壊れていたか: 以前はタイルごとに 1 項目（画像は隙間なく並ぶ軸を {@code 512 × 512} 画素までの塊）にし、1 層 400 項目で打ち切ったので、
 * 小さなタイルを大きな箱に敷くと下の行が抜け、費用もタイルの数に比例した。</p>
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
     * 両側の色で混ぜるので、境の上の点がどちらへ畳まれても色はなめらかにつながる。
     */
    public static float fold(float v, float origin, float step) {
        float d = v - origin;
        d -= step * (float) Math.floor(d / step);
        if (d >= step) d -= step;
        if (d < 0f) d += step;
        return d;
    }

    /** 座標を {@code (dx, dy)} だけ平行移動した座標系の同じ格子（項目を層の原点へ寄せるとき。{@code DrawOpsBuilder.Hints#shift}）。 */
    public Tiling shift(float dx, float dy) {
        return this == NONE || dx == 0f && dy == 0f ? this : new Tiling(x + dx, y + dy, stepX, stepY, w, h);
    }
}
