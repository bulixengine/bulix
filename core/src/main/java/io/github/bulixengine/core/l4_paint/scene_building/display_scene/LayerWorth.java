package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.Arrays;
import java.util.Set;

/**
 * 層割りの保つ層ごとの費用の入力（BX-313G。{@link LayerCost}）: 層を作るときに 1 度だけシーンから読む型つきの量で、描画器に依らない。保つ値打ち
 * （{@link #worth}）は描画器の重み {@link LayerCost.Weights} との積で決める。不変。
 *
 * <p>層 {@code i} の入力は {@code raster} の {@code i × INPUTS} から（倍率の 2 乗を掛けた部分木の量。たどる層が上限を越えた層は {@code heavy}）、
 * 動いて描き直す範囲（包含矩形をタイルの境界まで広げた画素の数）は {@code reach}、重ねる画素の数は {@code area}。止まった中身の入力は {@code under}
 * （面積 {@code underArea} の上。動く層が無ければ負で、下の描き直しを数えない）。</p>
 */
public final class LayerWorth {
    public static final LayerWorth NONE = new LayerWorth(new float[0], new boolean[0], new float[0], new float[0], new boolean[0],
            new float[LayerCost.INPUTS], -1f);

    private final float[] raster;
    private final boolean[] heavy;
    private final float[] reach, area;
    /** スクロールの中身の層（いつも値打ちがある。スクロールのたびに中身を描かない）。 */
    private final boolean[] scroll;
    private final float[] under;
    private final float underArea;

    private LayerWorth(float[] raster, boolean[] heavy, float[] reach, float[] area, boolean[] scroll, float[] under, float underArea) {
        this.raster = raster;
        this.heavy = heavy;
        this.reach = reach;
        this.area = area;
        this.scroll = scroll;
        this.under = under;
        this.underArea = underArea;
    }

    /**
     * シーン {@code scene} の保つ層 {@code layers}（倍率 {@code scales}・スクロールの中身か {@code scroll}）の入力。{@code moving} は層割りの
     * 候補の層（止まった中身から除く。空なら下の描き直しを数えない）。
     */
    public static LayerWorth of(DisplayScene scene, SceneLayer[] layers, float[] scales, boolean[] scroll, Set<SceneLayer> moving) {
        int n = layers.length, k = LayerCost.INPUTS;
        LayerCost.Meter meter = new LayerCost.Meter();
        float[] under = new float[k];
        float underArea = moving.isEmpty() ? -1f : LayerCost.still(meter, scene, moving, under);
        float[] raster = new float[n * k], reach = new float[n], area = new float[n];
        boolean[] heavy = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (scroll[i]) continue;
            SceneLayer l = layers[i];
            float s2 = scales[i] * scales[i];
            heavy[i] = !LayerCost.subtree(meter, l, raster, i * k);
            for (int j = 0; j < k; j++) raster[i * k + j] *= s2;
            float w = Math.max(0f, l.boundsMaxX - l.boundsMinX) * scales[i], h = Math.max(0f, l.boundsMaxY - l.boundsMinY) * scales[i];
            reach[i] = (w + 64f) * (h + 64f);
            area[i] = LayerCost.compositeArea(l) * s2;
        }
        return new LayerWorth(raster, heavy, reach, area, scroll.clone(), under, underArea);
    }

    /**
     * 重み {@code w} での保つ値打ち（層ごと）: 保たずに描く費用（部分木を描く費用と、{@code withUnder} なら動いて描き直す範囲の下を止まった中身の
     * 密度で描き直す費用）が、重ねる費用の {@link LayerCost#PROMOTE} 倍を越えるか。
     */
    public boolean[] worth(LayerCost.Weights w, boolean withUnder) {
        int n = area.length;
        boolean[] out = new boolean[n];
        float density = withUnder && underArea >= 0f ? w.density(under, underArea) : 0f;
        for (int i = 0; i < n; i++) {
            if (scroll[i] || heavy[i]) {
                out[i] = true;
                continue;
            }
            float r = w.cost(raster, i * LayerCost.INPUTS) + reach[i] * density;
            out[i] = LayerCost.worth(r, w.composite(area[i]));
        }
        return out;
    }

    /** {@code keep} が真の層だけの入力（並びは保つ）。 */
    public LayerWorth subset(boolean[] keep) {
        int n = 0, k = LayerCost.INPUTS;
        for (boolean b : keep) if (b) n++;
        float[] r2 = new float[n * k], reach2 = new float[n], area2 = new float[n];
        boolean[] h2 = new boolean[n], s2 = new boolean[n];
        for (int i = 0, j = 0; i < keep.length; i++) {
            if (!keep[i]) continue;
            System.arraycopy(raster, i * k, r2, j * k, k);
            h2[j] = heavy[i];
            reach2[j] = reach[i];
            area2[j] = area[i];
            s2[j++] = scroll[i];
        }
        return new LayerWorth(r2, h2, reach2, area2, s2, under, underArea);
    }

    @Override
    public String toString() {
        return "LayerWorth" + Arrays.toString(area);
    }
}
