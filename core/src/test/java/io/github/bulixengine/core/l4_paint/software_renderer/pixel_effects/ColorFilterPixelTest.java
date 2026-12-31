package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * CPU の色のフィルター（BX-313K の重さ「中」の不具合）: 前の画素と同じ色は前の結果を写し、不透明な画素はアルファで割らず、255 で割るのは表を引き、
 * {@code Math.round} は切り捨ての式で求める。どれも値を変えない近道なので、前の画素ごとの式（下の {@link #reference}。変更前の
 * {@code LayerFx#color} をそのまま写した独立の式）とビットで一致する。
 */
class ColorFilterPixelTest {
    private static final double[] IDENTITY = {1, 0, 0, 1};

    /** 変更前の式（事前乗算の画素 {@code c} に行列 {@code m} と不透明度 {@code k}）。 */
    private static int reference(int c, float[] m, float k) {
        int ia = c >>> 24;
        if (ia == 0) return c;
        float a = ia / 255f;
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        if (m != null) {
            float sr = r / a, sg = g / a, sb = b / a;
            r = clamp01(m[0] * sr + m[1] * sg + m[2] * sb + m[3]) * a;
            g = clamp01(m[4] * sr + m[5] * sg + m[6] * sb + m[7]) * a;
            b = clamp01(m[8] * sr + m[9] * sg + m[10] * sb + m[11]) * a;
        }
        int oa = to255(a * k);
        return (oa << 24) | (Math.min(oa, to255(r * k)) << 16) | (Math.min(oa, to255(g * k)) << 8) | Math.min(oa, to255(b * k));
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    private static int to255(float v) {
        return v <= 0f ? 0 : v >= 1f ? 255 : Math.round(v * 255f);
    }

    /** sepia(.6) saturate(1.5) と hue-rotate 相当の行列、範囲を外れる値を作る行列、単位行列でない明るさ。 */
    private static final float[][] MATRICES = {
            {0.6542f, 0.4614f, 0.1133f, 0f, 0.2101f, 0.8178f, 0.1020f, 0f, 0.1635f, 0.3205f, 0.5462f, 0f},
            {-0.574f, 1.43f, 0.144f, 0f, 0.426f, 0.43f, 0.144f, 0f, 0.426f, 1.43f, -0.856f, 0f},
            {1.8f, -0.3f, 0f, -0.1f, 0f, 1.2f, 0f, 0.05f, 0.2f, 0.2f, 0.9f, 0.02f},
            null,
    };
    private static final float[] OPACITIES = {1f, 0.5f, 0.37f};

    /** 全てのアルファと、そのアルファで取りうる色の格子の画素・乱数の画素を、行列と不透明度の組ごとに前の式と比べる。 */
    @Test
    void colorStageMatchesThePreviousFormulaBitForBit() {
        Random rnd = new Random(42);
        List<Integer> pixels = new ArrayList<>();
        for (int a = 1; a < 256; a++) {
            for (int v = 0; v <= a; v += Math.max(1, a / 17)) {
                pixels.add(a << 24 | v << 16 | (a - v) << 8 | v / 2);
                pixels.add(a << 24 | v << 16 | v << 8 | v); // 灰色の続き（同じ色の続く所の近道）
                pixels.add(a << 24 | v << 16 | v << 8 | v);
            }
        }
        for (int i = 0; i < 200_000; i++) {
            int a = rnd.nextInt(4) == 0 ? 255 : rnd.nextInt(256);
            pixels.add(a << 24 | rnd.nextInt(a + 1) << 16 | rnd.nextInt(a + 1) << 8 | rnd.nextInt(a + 1));
        }
        int w = 512, h = (pixels.size() + w - 1) / w;
        for (float[] m : MATRICES) {
            for (float k : OPACITIES) {
                if (m == null && k == 1f) continue; // 何もしない段は作られない
                Pixmap pm = new Pixmap(w, h);
                int[] px = pm.pixels();
                for (int i = 0; i < pixels.size(); i++) px[i] = pixels.get(i);
                List<FilterOp> ops = new ArrayList<>();
                if (m != null) ops.add(FilterOp.color(m));
                if (k < 1f) ops.add(FilterOp.opacity(k));
                LayerFx.filter(pm, new int[]{0, 0, w, h}, ops, IDENTITY, new FilterScratch());
                for (int i = 0; i < pixels.size(); i++) {
                    int in = pixels.get(i);
                    assertEquals(reference(in, m, k), px[i], () -> String.format("in %08x k %s", in, k));
                }
            }
        }
    }

    /** 8 ビットへ丸める速い式は、0 と 1 の間の値で {@code Math.round(v × 255)} と一致する（境目の 0.5 の近くは全ての浮動小数）。 */
    @Test
    void fastRoundingMatchesMathRoundNearEveryHalfStep() {
        for (int n = 0; n < 255; n++) {
            float mid = (n + 0.5f) / 255f;
            int bits = Float.floatToRawIntBits(mid);
            for (int d = -4096; d <= 4096; d++) {
                float v = Float.intBitsToFloat(bits + d);
                if (!(v > 0f) || !(v < 1f)) continue;
                assertEquals(to255(v), LayerFx.clamp255(v), "v=" + v);
            }
        }
        for (int bits = Float.floatToRawIntBits(0.49999f / 255f) - 100_000; bits < Float.floatToRawIntBits(0.5f / 255f) + 100_000; bits++) {
            float v = Float.intBitsToFloat(bits);
            assertEquals(to255(v), LayerFx.clamp255(v), "v=" + v);
        }
        Random rnd = new Random(7);
        for (int i = 0; i < 2_000_000; i++) {
            float v = rnd.nextFloat();
            assertEquals(to255(v), LayerFx.clamp255(v), "v=" + v);
        }
    }
}
