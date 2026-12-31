package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;

/**
 * 敷き詰めの 1 軸の畳み方（{@link Tiling}。BX-323B ②）: 位置 {@code v} を最初のタイルへ畳んだ位置 {@link #a}（{@link #okA} = false は隙間）と、
 * 継ぎ目・隙間の境から半画素の内なら境の向こうの位置 {@link #b}（{@link #okB} = false は隙間）とその重み {@link #weight}（0〜0.5）。シェーダーの
 * {@code tileAxis} と {@code GradientRamp#colorAtPoint} と同じ式。呼び出し側が持って使い回す（スレッドごと）。
 */
final class TileFold {
    float a, b, weight;
    boolean okA, okB;

    /** 間隔 {@code step}（0 以下は並べない軸で、畳まない）・タイルの大きさ {@code size}・局所の 1 単位の画素数 {@code scale} で {@code v} を畳む。 */
    TileFold set(float v, float origin, float step, float size, float scale) {
        a = v;
        b = v;
        okA = true;
        okB = true;
        weight = 0f;
        if (step <= 0f) return this;
        float d = Tiling.fold(v, origin, step), half = 0.5f / scale;
        boolean gaps = size < step;
        okA = d < size;
        a = origin + d;
        // 境は近い方（タイル・隙間が 1 画素より狭くても、周期の境の両側で同じ側を選ぶ。シェーダーと同じ）
        if (d < size) {
            if (d <= size - d) { if (d < half) { weight = 0.5f - d * scale; b = origin + size; okB = !gaps; } }
            else if (size - d < half) { weight = 0.5f - (size - d) * scale; b = origin; okB = !gaps; }
        } else if (d - size <= step - d) { if (d - size < half) { weight = 0.5f - (d - size) * scale; b = origin + size; } }
        else if (step - d < half) { weight = 0.5f - (step - d) * scale; b = origin; }
        return this;
    }

    /** 最も近い画素を取る画像の継ぎ目（BX-397）: 両側を混ぜずに片方を取る。境にちょうど載る画素は手前のタイルのもの（シェーダーの {@code nearestTile} と同じ）。 */
    TileFold nearest() {
        if (!okA || !okB) return this;
        if (b > a && weight >= 0.5f - 1f / 256f) a = b;
        weight = 0f;
        return this;
    }

    /** 重みの 256 段（{@code SoftShapes#mix256} の比）。 */
    int weight256() {
        return weight <= 0f ? 0 : Math.min(256, (int) (weight * 256f + 0.5f));
    }
}
