package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;

import java.util.List;

/**
 * フラグメントシェーダー（{@code WebSdfShader}）のグラデーションの計算を CPU で再現する参照（テスト専用）。
 * 式・範囲の外を捨てる・繰り返し・ヒント・色の補間を、シェーダーと同じ順で {@code double} の角度で行う。
 * CPU の描画器は区間を束ねた表 {@code GradientRamp}（M3g-4 ③）で描き、これとの差を {@code GradientRampTest} が確かめる。
 */
public final class ShaderGradientEmulator {
    private ShaderGradientEmulator() {}

    /** 1 区間が 1 画素に付ける色（ARGB）。範囲の外で捨てられるなら null。 */
    public static Integer colorOf(ShaderGradient s, float x, float y) {
        float t = position(s, x, y);
        return Float.isNaN(t) ? null : Gradients.lerpPremultiplied(s.color0(), s.color1(), t);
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

    /** 色の補間位置 0〜1（ガンマ適用後）。範囲の外で捨てられるなら NaN。 */
    private static float position(ShaderGradient s, float x, float y) {
        float[] b = s.gradB();
        int bounds = Math.round(s.gradA()[3]) / 10;
        float t = (rawU(s, x, y) - b[1]) * b[2];
        if (((bounds & 1) != 0 && t < -0.001f) || ((bounds & 2) != 0 && t > 1.001f)) return Float.NaN;
        t = Math.clamp(t, 0f, 1f);
        return b[3] != 1f ? (float) Math.pow(t, b[3]) : t;
    }

    private static float rawU(ShaderGradient s, float x, float y) {
        float[] a = s.gradA(), b = s.gradB();
        int kind = Math.round(a[3]) % 10;
        float u;
        if (kind == ShaderGradient.LINEAR) {
            u = x * a[0] + y * a[1] + a[2];
        } else if (kind == ShaderGradient.RADIAL) {
            float dx = (x - a[0]) * a[2], dy = (y - a[1]) * b[0];
            u = (float) Math.sqrt((double) dx * dx + (double) dy * dy);
        } else {
            double angle = atan2(x - a[0], -(y - a[1])) * 0.15915494;
            double v = angle - a[2];
            u = (float) (v - Math.floor(v));
        }
        if (s.repeatPeriod() > 0) {
            float d = u - s.repeatOrigin();
            u = s.repeatOrigin() + (d - s.repeatPeriod() * (float) Math.floor(d / s.repeatPeriod()));
        }
        return u;
    }

    /** 区間を重ねたときの 1 画素の色。どの区間も塗らなければ 0（抜け）。重なれば最初のもの。 */
    public static int colorOf(List<ShaderGradient> segments, float x, float y) {
        for (ShaderGradient s : segments) {
            Integer c = colorOf(s, x, y);
            if (c != null) return c;
        }
        return 0;
    }
}
