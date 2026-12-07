package com.nishiyu.enderframelib.core.paint.emit;

/**
 * ソフトウェア描画の図形計算。角ごとに楕円の半径を持つ角丸矩形の符号付き距離（SDF）と、
 * それを画素の被覆率・ぼかしの濃さに直す式。GLSL の {@code WebSdfShader} と同じ考え方を CPU で再現する。
 *
 * <p>角の順はすべて 左上・右上・右下・左下。
 */
public final class SoftShapes {
    private SoftShapes() {}

    /**
     * 角丸矩形 {@code (x0,y0)-(x1,y1)} までの符号付き距離（外が正）。{@code rx} / {@code ry} は角ごとの横・縦の半径で、
     * どちらかが 0 以下の角は直角。楕円の角は一次近似の距離（円なら厳密）。
     */
    public static float sdRoundRect(float px, float py, float x0, float y0, float x1, float y1, float[] rx, float[] ry) {
        float cx = (x0 + x1) * 0.5f, cy = (y0 + y1) * 0.5f;
        boolean right = px > cx, bottom = py > cy;
        int k = bottom ? (right ? 2 : 3) : (right ? 1 : 0);
        float rkx = rx[k], rky = ry[k];
        float hx = (x1 - x0) * 0.5f, hy = (y1 - y0) * 0.5f;
        if (rkx <= 0f || rky <= 0f) {
            float dx = Math.abs(px - cx) - hx, dy = Math.abs(py - cy) - hy;
            return hypot(Math.max(dx, 0f), Math.max(dy, 0f)) + Math.min(Math.max(dx, dy), 0f);
        }
        rkx = Math.min(rkx, hx);
        rky = Math.min(rky, hy);
        float qx = Math.abs(px - cx) - (hx - rkx), qy = Math.abs(py - cy) - (hy - rky);
        if (qx > 0f && qy > 0f) {
            float kx = qx / rkx, ky = qy / rky;
            float len = hypot(kx, ky);
            float gx = qx / (rkx * rkx), gy = qy / (rky * rky);
            float grad = hypot(gx, gy);
            return grad <= 0f ? 0f : (len - 1f) * len / grad;
        }
        return Math.max(qx - rkx, qy - rky);
    }

    /** {@code Math.hypot} の代わり。float 2 つの二乗和は double で正確に持てるので、桁落ちも溢れもなく {@code StrictMath} より速い。 */
    public static float hypot(float x, float y) {
        return (float) Math.sqrt((double) x * x + (double) y * y);
    }

    /** 距離 {@code sd}（レイアウト単位）の縁の被覆率。{@code scale} は 1 単位が何画素か。 */
    public static float coverage(float sd, float scale) {
        float c = 0.5f - sd * scale;
        return c <= 0f ? 0f : (c >= 1f ? 1f : c);
    }

    /** 相補誤差関数（Abramowitz-Stegun 7.1.26。誤差 1.5e-7 以下）。 */
    public static float erfc(float x) {
        float z = Math.abs(x);
        float t = 1f / (1f + 0.3275911f * z);
        float poly = ((((1.061405429f * t - 1.453152027f) * t + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t;
        float r = poly * (float) Math.exp(-z * z);
        return x >= 0f ? r : 2f - r;
    }

    /** ガウスぼかし（標準偏差 {@code sigma}）をかけた図形の縁の濃さ。{@code sd} は図形までの符号付き距離。 */
    public static float blurredEdge(float sd, float sigma) {
        if (sigma <= 0f) return sd <= 0f ? 1f : 0f;
        return 0.5f * erfc(sd / (sigma * 1.41421356f));
    }

    /** 事前乗算の ARGB に係数 {@code k}（0〜1）を掛ける。 */
    public static int scalePremul(int pm, float k) {
        if (k >= 1f) return pm;
        if (k <= 0f) return 0;
        int f = Math.round(k * 256f);
        int a = ((pm >>> 24) * f) >> 8, r = (((pm >> 16) & 0xFF) * f) >> 8;
        int g = (((pm >> 8) & 0xFF) * f) >> 8, b = ((pm & 0xFF) * f) >> 8;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * 枠線の辺の継ぎ目（外の角と内の角を結ぶ線）の色: 一番近い辺の色 {@code near} と次に近い辺の色 {@code far}（どちらも事前乗算の ARGB）を、
     * 継ぎ目の線からの距離 {@code dist}（局所の px。0 以上）で混ぜる。継ぎ目の上は半々、{@code 0.5 / scale} 以上離れれば {@code near} そのもの
     * （縁の被覆率 {@link #coverage} と同じ幅）。GPU のシェーダー（{@code ShaderSources} の {@code joinMix}）と同じ式。
     */
    public static int joinPremul(int near, int far, float dist, float scale) {
        float t = 0.5f + dist * scale;
        if (t >= 1f || near == far) return near;
        int f = Math.round(t * 256f), g = 256 - f;
        int a = ((near >>> 24) * f + (far >>> 24) * g + 128) >> 8;
        int r = (((near >> 16) & 0xFF) * f + ((far >> 16) & 0xFF) * g + 128) >> 8;
        int gg = (((near >> 8) & 0xFF) * f + ((far >> 8) & 0xFF) * g + 128) >> 8;
        int b = ((near & 0xFF) * f + (far & 0xFF) * g + 128) >> 8;
        return (Math.min(a, 255) << 24) | (Math.min(r, 255) << 16) | (Math.min(gg, 255) << 8) | Math.min(b, 255);
    }

    /**
     * 辺 {@code a} と辺 {@code b}（0 上・1 右・2 下・3 左）の「辺からの距離 ÷ 幅」の差の勾配の大きさ。差をこれで割ると継ぎ目の線からの距離
     * （隣り合う辺は直交する 2 つの勾配、向かい合う辺は逆向きの 2 つの勾配）。
     */
    public static float joinGradient(int a, int b, float wa, float wb) {
        return ((a ^ b) & 1) != 0 ? hypot(1f / wa, 1f / wb) : 1f / wa + 1f / wb;
    }

    /**
     * {@code src} を {@code dst} に重ねる（どちらも事前乗算の ARGB。source-over）。各色を {@code src + round(dst × (255 − αs) / 255)} にして
     * 255 で頭打ちにする。2 色ずつ 16 ビットの区画に入れて 1 度に掛ける SWAR（M3g-6。計画書 §1.20 決定 CO ④）: 255 で割る丸めは
     * {@code t = v + 128} の {@code (t + (t >> 8)) >> 8} で、色ごとに計算した {@code ((v + 128) × 257) >> 16} とビットで一致する。
     */
    public static int over(int src, int dst) {
        int sa = src >>> 24;
        if (sa == 255) return src;
        if (sa == 0) return dst;
        int inv = 255 - sa;
        int rb = (dst & 0x00FF00FF) * inv + 0x00800080;
        int ag = ((dst >>> 8) & 0x00FF00FF) * inv + 0x00800080;
        rb = (((rb + ((rb >>> 8) & 0x00FF00FF)) >>> 8) & 0x00FF00FF) + (src & 0x00FF00FF);
        ag = (((ag + ((ag >>> 8) & 0x00FF00FF)) >>> 8) & 0x00FF00FF) + ((src >>> 8) & 0x00FF00FF);
        int o = rb & 0x01000100; // 255 を越えた区画（事前乗算として正しい色なら起きない）
        rb = (rb | (o - (o >>> 8))) & 0x00FF00FF;
        o = ag & 0x01000100;
        ag = (ag | (o - (o >>> 8))) & 0x00FF00FF;
        return (ag << 8) | rb;
    }

    /** 配列の最大値（空・全て負なら 0）。 */
    public static float maxOf(float[] v) {
        float m = 0f;
        for (float f : v) m = Math.max(m, f);
        return m;
    }
}
