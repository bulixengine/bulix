package io.github.bulixengine.core.l4_paint.shape_emission;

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

    /** 角の欠けの積分の 8 点のガウス・ルジャンドルの節点（対称の片側）と重み。 */
    private static final float[] GL_X = {0.18343464f, 0.52553241f, 0.79666648f, 0.96028986f};
    private static final float[] GL_W = {0.36268378f, 0.31370665f, 0.22238103f, 0.10122854f};
    /** 角の欠けの積分を打ち切る広さ（σ の倍数。外の裾は 0.1 段未満）。 */
    private static final float NOTCH_REACH = 3.5f;

    /**
     * 角丸矩形 {@code (x0,y0)-(x1,y1)}（角ごとの楕円の半径 {@code rx}・{@code ry}）を標準偏差 {@code sigma} のガウスで 2 次元に畳んだ濃さ
     * （CSS Backgrounds 3 §7.1: 影は形をガウスぼかしした絵。{@code filter: blur()} と同じ）。矩形は横と縦の誤差関数の積で厳密に、
     * 角の楕円の外の欠けは、縁の 1 次元の積分を 8 点のガウス・ルジャンドルで引く（ぼかしの効く ±3.5σ の窓の中だけ。誤差 1 段未満）。
     * 以前の、符号付き距離を 1 次元でぼかす式は角が濃かった（BX-322 ③）。GPU のシェーダーの {@code blurredRR} と同じ式。
     */
    public static float blurredRoundRect(float px, float py, float x0, float y0, float x1, float y1, float[] rx, float[] ry, float sigma) {
        if (!(x1 > x0) || !(y1 > y0)) return 0f;
        if (sigma <= 0f) return sdRoundRect(px, py, x0, y0, x1, y1, rx, ry) <= 0f ? 1f : 0f;
        float k = 0.70710678f / sigma;
        float a = (cdf(px - x0, k) - cdf(px - x1, k)) * (cdf(py - y0, k) - cdf(py - y1, k));
        float hx = (x1 - x0) * 0.5f, hy = (y1 - y0) * 0.5f;
        for (int c = 0; c < 4; c++) {
            float kx = Math.min(rx[c], hx), ky = Math.min(ry[c], hy);
            if (kx <= 0f || ky <= 0f) continue;
            boolean left = c == 0 || c == 3, top = c < 2;
            a -= notch(left ? px : -px, top ? py : -py, left ? x0 : -x1, top ? y0 : -y1, kx, ky, sigma, k); // 左上の角へ映して求める
        }
        return a <= 0f ? 0f : Math.min(a, 1f);
    }

    /** 正規分布の累積（{@code k = 1/(σ√2)}）。 */
    private static float cdf(float t, float k) {
        return 0.5f * erfc(-t * k);
    }

    /**
     * 左上の角の欠け（角の箱 {@code [x0, x0+kx] × [y0, y0+ky]} の楕円の外）をぼかした濃さ。楕円を {@code (x0+kx(1−cos t), y0+ky(1−sin t))}
     * と置き、縁の横の積分を {@code t} で数える: 欠けの横の幅が点から ±3.5σ より左で終わる {@code t} は誤差関数で、窓の中だけ数値で積む。
     */
    private static float notch(float px, float py, float x0, float y0, float kx, float ky, float sigma, float k) {
        float r = NOTCH_REACH * sigma, cy = y0 + ky;
        if (px > x0 + kx + r || px < x0 - r || py > cy + r || py < y0 - r) return 0f;
        float tA = tOfX(px - r, x0, kx), tB = tOfX(px + r, x0, kx);
        float a = cdf(px - x0, k) * (cdf(py - y0, k) - cdf(py - cy, k)) - (cdf(py - cy + ky * (float) Math.sin(tA), k) - cdf(py - cy, k));
        float lo = Math.max(tA, tOfY(py + r, cy, ky)), hi = Math.min(tB, tOfY(py - r, cy, ky));
        if (!(hi > lo)) return a;
        float m = (hi + lo) * 0.5f, h = (hi - lo) * 0.5f, acc = 0f;
        for (int i = 0; i < 4; i++) {
            float d = h * GL_X[i];
            acc += GL_W[i] * (notchNode(m - d, px, py, x0, cy, kx, ky, k) + notchNode(m + d, px, py, x0, cy, kx, ky, k));
        }
        return a - acc * h;
    }

    private static float notchNode(float t, float px, float py, float x0, float cy, float kx, float ky, float k) {
        float sn = (float) Math.sin(t), cs = (float) Math.cos(t);
        float u = (py - cy + ky * sn) * k;
        return (float) Math.exp(-u * u) * k * 0.56418958f * cdf(px - x0 - kx + kx * cs, k) * ky * cs; // 0.564… = 1/√π
    }

    private static float tOfX(float x, float x0, float kx) {
        float c = 1f - (x - x0) / kx;
        return c >= 1f ? 0f : c <= 0f ? 1.5707964f : (float) Math.acos(c);
    }

    private static float tOfY(float y, float cy, float ky) {
        float sn = (cy - y) / ky;
        return sn <= 0f ? 0f : sn >= 1f ? 1.5707964f : (float) Math.asin(sn);
    }

    /**
     * 事前乗算の ARGB に係数 {@code k}（0〜1）を成分ごとに掛けて丸める（GPU が浮動小数点で掛けて描画先へ丸めるのと同じ）。薄い裾の濃さを
     * 切り捨てない（ぼかした影。BX-322 ③）。
     */
    public static int scalePremulRounded(int pm, float k) {
        if (k >= 1f) return pm;
        if (k <= 0f) return 0;
        int a = (int) ((pm >>> 24) * k + 0.5f), r = (int) (((pm >>> 16) & 0xFF) * k + 0.5f);
        int g = (int) (((pm >>> 8) & 0xFF) * k + 0.5f), b = (int) ((pm & 0xFF) * k + 0.5f);
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** 事前乗算の ARGB に係数 {@code k}（0〜1）を掛ける（{@code k × 256} を丸めた {@link #scale256}）。 */
    public static int scalePremul(int pm, float k) {
        if (k >= 1f) return pm;
        if (k <= 0f) return 0;
        return scale256(pm, Math.round(k * 256f));
    }

    /**
     * 事前乗算の ARGB の各成分に {@code f / 256}（{@code f} は 0〜256）を掛けて切り捨てる。2 成分ずつ 16 ビットの区画に入れて 1 度に掛ける
     * SWAR（区画の最大は 255 × 256 = 65,280 で隣へ溢れない）で、成分ごとの {@code (v × f) >> 8} とビットで一致する。
     */
    public static int scale256(int c, int f) {
        int rb = (((c & 0x00FF00FF) * f) >>> 8) & 0x00FF00FF;
        int ag = (((c >>> 8) & 0x00FF00FF) * f) & 0xFF00FF00;
        return ag | rb;
    }

    /**
     * 事前乗算の 2 色を {@code c0 × (256 − w) + c1 × w} で混ぜて丸める（{@code w} は 0〜256）。2 成分ずつの SWAR（区画の最大は
     * 255 × 256 + 128 = 65,408 で隣へ溢れず、結果は 255 を越えない）で、成分ごとの {@code (v0 × (256 − w) + v1 × w + 128) >> 8} とビットで一致する。
     */
    public static int mix256(int c0, int c1, int w) {
        int iw = 256 - w;
        int rb = (((c0 & 0x00FF00FF) * iw + (c1 & 0x00FF00FF) * w + 0x00800080) >>> 8) & 0x00FF00FF;
        int ag = (((c0 >>> 8) & 0x00FF00FF) * iw + ((c1 >>> 8) & 0x00FF00FF) * w + 0x00800080) & 0xFF00FF00;
        return ag | rb;
    }

    /**
     * 枠線の辺の継ぎ目（外の角と内の角を結ぶ線）の色: 一番近い辺の色 {@code near} と次に近い辺の色 {@code far}（どちらも事前乗算の ARGB）を、
     * 継ぎ目の線からの距離 {@code dist}（局所の px。0 以上）で混ぜる。継ぎ目の上は半々、{@code 0.5 / scale} 以上離れれば {@code near} そのもの
     * （縁の被覆率 {@link #coverage} と同じ幅）。GPU のシェーダー（{@code ShaderSources} の {@code joinMix}）と同じ式。
     */
    public static int joinPremul(int near, int far, float dist, float scale) {
        float t = 0.5f + dist * scale;
        if (t >= 1f || near == far) return near;
        return mix256(far, near, Math.round(t * 256f));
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
     * 255 で頭打ちにする。2 色ずつ 16 ビットの区画に入れて 1 度に掛ける SWAR（BX-304。計画書 §1.20 決定 CO ④）: 255 で割る丸めは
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
