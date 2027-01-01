package io.github.bulixengine.core.l4_paint.paint_item.gradient_paint;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;

/**
 * フラグメントシェーダー（{@code ShaderSources} の op 5）の多段のグラデーションの計算を CPU で再現する参照（テスト専用）。
 * 式・敷き詰め（位置を最初のタイルへ畳み、隙間は透明）・繰り返し・停止点の探し方（位置が u 以下の最後の停止点。端の区間は 0〜n−2）・ヒント・色の補間を、シェーダーと同じ順で
 * {@code double} の角度で行う。製品の {@link ShaderGradient#segmentAt} は使わない（線形に探す）。
 * CPU の描画器は表 {@code GradientRamp}（BX-302 ③）で描き、これとの差を {@code GradientRampTest} が確かめる。
 */
public final class ShaderGradientEmulator {
    private ShaderGradientEmulator() {}

    /** 横の位置 {@code v} を最初のタイルへ畳んだ 1 点（継ぎ目を混ぜない）。隙間なら NaN。並べない軸はそのまま。 */
    public static float wrapX(Tiling t, float v) {
        return wrap(v, t.x(), t.stepX(), t.w());
    }

    /** 縦の位置 {@code v} を最初のタイルへ畳んだ 1 点。隙間なら NaN。 */
    public static float wrapY(Tiling t, float v) {
        return wrap(v, t.y(), t.stepY(), t.h());
    }

    private static float wrap(float v, float origin, float step, float size) {
        if (!(step > 0f)) return v;
        float d = Tiling.fold(v, origin, step);
        return size < step && d >= size ? Float.NaN : origin + d;
    }

    /** 1 画素に付ける色（ARGB。ストレート）。敷き詰めの隙間は 0（透明。継ぎ目は混ぜず 1 点で取る）。 */
    public static int colorOf(ShaderGradient s, float x, float y) {
        Tiling tiling = s.tiling();
        x = wrapX(tiling, x);
        y = wrapY(tiling, y);
        if (Float.isNaN(x) || Float.isNaN(y)) return 0;
        float u = rawU(s, x, y);
        float[] p = s.positions();
        int n = p.length, k = 0;
        for (int i = 1; i <= n - 2; i++) if (p[i] <= u) k = i;
        float p0 = p[k], p1 = p[k + 1];
        float t = p1 > p0 ? Math.clamp((u - p0) / (p1 - p0), 0f, 1f) : (u >= p1 ? 1f : 0f);
        float e = s.hints()[k];
        if (e != 1f) t = (float) Math.pow(t, e);
        return Gradients.lerpPremultiplied(s.colors()[k], s.colors()[k + 1], t);
    }

    private static final double SQRT3 = Math.sqrt(3.0), TAN_PI_12 = 2.0 - SQRT3;

    /**
     * {@code Math.atan2} と同じ値を、{@code StrictMath} より桁違いに速く返す（誤差 1e-9 rad 以下）。
     * 円錐グラデーションが画素ごとに呼ぶので、ここが支配的になる。
     */
    static double atan2(double y, double x) {
        double ax = Math.abs(x), ay = Math.abs(y);
        if (ax == 0.0 && ay == 0.0) return Math.atan2(y, x); // 符号つきゼロの扱いを標準に任せる
        boolean swap = ay > ax;
        double z = swap ? ax / ay : ay / ax; // 0..1
        double r;
        if (z > TAN_PI_12) {
            double w = (z * SQRT3 - 1.0) / (SQRT3 + z); // |w| <= tan(pi/12)
            r = Math.PI / 6 + atanSmall(w);
        } else {
            r = atanSmall(z);
        }
        if (swap) r = Math.PI / 2 - r;
        if (x < 0) r = Math.PI - r;
        return Math.copySign(r, y);
    }

    private static double atanSmall(double z) {
        double z2 = z * z;
        return z * (1.0 + z2 * (-1.0 / 3 + z2 * (1.0 / 5 + z2 * (-1.0 / 7 + z2 * (1.0 / 9 + z2 * (-1.0 / 11 + z2 * (1.0 / 13)))))));
    }

    private static float rawU(ShaderGradient s, float x, float y) {
        int kind = s.kind();
        float u;
        if (kind == ShaderGradient.LINEAR) {
            u = x * s.g0() + y * s.g1() + s.g2();
        } else if (kind == ShaderGradient.RADIAL) {
            float dx = (x - s.g0()) * s.g2(), dy = (y - s.g1()) * s.g3();
            u = (float) Math.sqrt((double) dx * dx + (double) dy * dy);
        } else {
            double angle = atan2(x - s.g0(), -(y - s.g1())) * 0.15915494;
            double v = angle - s.g2();
            u = (float) (v - Math.floor(v));
        }
        if (s.repeatPeriod() > 0) {
            float d = u - s.repeatOrigin();
            u = s.repeatOrigin() + (d - s.repeatPeriod() * (float) Math.floor(d / s.repeatPeriod()));
        }
        return u;
    }
}
