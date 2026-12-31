package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;

/**
 * {@code mix-blend-mode} の画素の合成（Compositing and Blending 1 §10。BX-302 ①。計画書 §1.20 決定 CO）。{@code src}・{@code dst} は事前乗算の
 * ARGB で、結果も事前乗算。画素ごとに配列を作らない（以前は 1 画素に {@code float[]} を 4 つ作り、層の混合が 1 フレームに数十 MB を確保した）。
 *
 * <p>式は仕様の {@code co = cs·αs·(1 − αb) + cb·αb·(1 − αs) + αs·αb·B(cb, cs)} を 0〜255 の整数で 255² 倍して解く:
 * {@code 255·co = S·(255 − ab) + D·(255 − as) + X}（{@code S}・{@code D} は事前乗算の色、{@code as}・{@code ab} はアルファ、
 * {@code X = as·ab·B}）。割り算は最後に 1 度だけ丸める。分離できる混合のうち乗算・スクリーン・比較明・比較暗・差・除外・ハードライト・
 * オーバーレイは {@code X} を事前乗算の整数の積で書けるので浮動小数点を使わない。覆い焼き・焼き込み・ソフトライトと非分離の 4 つ
 * （色相・彩度・カラー・輝度）は {@code B} をアルファで割った色の値（局所の変数の {@code float}）で求める。状態を持たない。</p>
 */
public final class PixelBlend {
    private PixelBlend() {}

    /** {@code mode} で {@code src} を {@code dst} に重ねる。 */
    public static int blend(BlendMode mode, int src, int dst) {
        int as = src >>> 24;
        if (as == 0) return dst;
        switch (mode) {
            case NORMAL -> {
                return SoftShapes.over(src, dst);
            }
            case PLUS_LIGHTER -> {
                return plusLighter(src, dst);
            }
            case SCREEN -> {
                return screen(src, dst);
            }
            default -> {
            }
        }
        int ab = dst >>> 24;
        if (ab == 0) return src; // 背景が透明なら混ぜない（式の αb = 0 は前景そのもの）
        int a = as + ab - div255(as * ab);
        int sr = (src >> 16) & 0xFF, sg = (src >> 8) & 0xFF, sb = src & 0xFF;
        int dr = (dst >> 16) & 0xFF, dg = (dst >> 8) & 0xFF, db = dst & 0xFF;
        int r, g, b;
        switch (mode) {
            case HUE, SATURATION, COLOR, LUMINOSITY -> {
                long mix = nonSeparable(mode, dr / (float) ab, dg / (float) ab, db / (float) ab, sr / (float) as, sg / (float) as, sb / (float) as);
                float k = as * ab / UNIT;
                r = finish(sr * (255 - ab) + dr * (255 - as) + k * (int) ((mix >>> 42) & MASK21), a);
                g = finish(sg * (255 - ab) + dg * (255 - as) + k * (int) ((mix >>> 21) & MASK21), a);
                b = finish(sb * (255 - ab) + db * (255 - as) + k * (int) (mix & MASK21), a);
            }
            case COLOR_DODGE, COLOR_BURN, SOFT_LIGHT -> {
                r = finish(sr * (255 - ab) + dr * (255 - as) + as * ab * divided(mode, dr / (float) ab, sr / (float) as), a);
                g = finish(sg * (255 - ab) + dg * (255 - as) + as * ab * divided(mode, dg / (float) ab, sg / (float) as), a);
                b = finish(sb * (255 - ab) + db * (255 - as) + as * ab * divided(mode, db / (float) ab, sb / (float) as), a);
            }
            default -> {
                r = finish(sr * (255 - ab) + dr * (255 - as) + product(mode, sr, as, dr, ab), a);
                g = finish(sg * (255 - ab) + dg * (255 - as) + product(mode, sg, as, dg, ab), a);
                b = finish(sb * (255 - ab) + db * (255 - as) + product(mode, sb, as, db, ab), a);
            }
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * {@code screen}: 一般の式 {@code sr(255 − αb) + dr(255 − αs) + (sr·αb + dr·αs − sr·dr)} を約めた {@code 255(sr + dr) − sr·dr}（同じ値。
     * 分岐を引かない。保つ層の重ねで画面の多くを覆う層が使う。BX-303）。
     */
    private static int screen(int src, int dst) {
        int ab = dst >>> 24;
        if (ab == 0) return src;
        int a = (src >>> 24) + ab - div255((src >>> 24) * ab);
        int sr = (src >> 16) & 0xFF, sg = (src >> 8) & 0xFF, sb = src & 0xFF;
        int dr = (dst >> 16) & 0xFF, dg = (dst >> 8) & 0xFF, db = dst & 0xFF;
        int r = finish(255 * (sr + dr) - sr * dr, a), g = finish(255 * (sg + dg) - sg * dg, a), b = finish(255 * (sb + db) - sb * db, a);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** {@code plus-lighter}: 色もアルファも足して 1 で切る。 */
    private static int plusLighter(int src, int dst) {
        int a = Math.min(255, (src >>> 24) + (dst >>> 24));
        int r = Math.min(a, ((src >> 16) & 0xFF) + ((dst >> 16) & 0xFF));
        int g = Math.min(a, ((src >> 8) & 0xFF) + ((dst >> 8) & 0xFF));
        int b = Math.min(a, (src & 0xFF) + (dst & 0xFF));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * 事前乗算の整数で書ける分離できる混合の {@code X = 255²·αs·αb·B(cb, cs)}（{@code S}・{@code D} は事前乗算の色、{@code as}・{@code ab} は
     * アルファ。どれも 0〜255）。
     */
    private static int product(BlendMode mode, int s, int as, int d, int ab) {
        return switch (mode) {
            case MULTIPLY -> s * d;
            case SCREEN -> s * ab + d * as - s * d;
            case OVERLAY -> hardLight(s, as, d, ab);
            case HARD_LIGHT -> hardLight(d, ab, s, as);
            case DARKEN -> Math.min(s * ab, d * as);
            case LIGHTEN -> Math.max(s * ab, d * as);
            case DIFFERENCE -> Math.abs(s * ab - d * as);
            case EXCLUSION -> s * ab + d * as - 2 * s * d;
            default -> s * ab; // NORMAL（B = cs）
        };
    }

    /**
     * {@code 255²·αs·αb·HardLight(cb, cs)} を、背景の役 {@code (pb, ab)} と前景の役 {@code (ps, as)} の事前乗算の整数で（オーバーレイは
     * 役を入れ替える）。{@code cs ≤ ½} なら乗算 {@code 2·cb·cs}、そうでなければスクリーン {@code screen(cb, 2·cs − 1)}。
     */
    private static int hardLight(int pb, int ab, int ps, int as) {
        if (2 * ps <= as) return 2 * ps * pb;
        int t = 2 * ps - as; // 255²·αs·(2cs − 1) / 255
        return pb * as + ab * t - pb * t;
    }

    /** 割り算か平方根の要る分離できる混合（覆い焼き・焼き込み・ソフトライト）の {@code B(cb, cs)}。色はアルファで割った 0〜1。 */
    private static float divided(BlendMode mode, float cb, float cs) {
        return switch (mode) {
            case COLOR_DODGE -> cb == 0f ? 0f : cs >= 1f ? 1f : Math.min(1f, cb / (1f - cs));
            case COLOR_BURN -> cb >= 1f ? 1f : cs <= 0f ? 0f : 1f - Math.min(1f, (1f - cb) / cs);
            default -> { // SOFT_LIGHT
                if (cs <= 0.5f) yield cb - (1f - 2f * cs) * cb * (1f - cb);
                float d = cb <= 0.25f ? ((16f * cb - 12f) * cb + 4f) * cb : (float) Math.sqrt(cb);
                yield cb + (2f * cs - 1f) * (d - cb);
            }
        };
    }

    /** 非分離の混合の値 {@code B} の 3 成分を 21 ビットの固定小数点（0〜{@link #UNIT}）で 1 語に詰める。 */
    private static final int MASK21 = (1 << 21) - 1;
    private static final float UNIT = MASK21;

    /** 非分離の混合（色相・彩度・カラー・輝度）の {@code B(cb, cs)} を、R・G・B の順に 21 ビットずつ詰めて返す。 */
    private static long nonSeparable(BlendMode mode, float br, float bg, float bb, float sr, float sg, float sb) {
        float r, g, b, l;
        switch (mode) {
            case HUE -> { // setLum(setSat(cs, sat(cb)), lum(cb))
                float s = sat(br, bg, bb);
                float lo = min3(sr, sg, sb), range = max3(sr, sg, sb) - lo;
                if (range == 0f) { r = g = b = 0f; } else { r = (sr - lo) * s / range; g = (sg - lo) * s / range; b = (sb - lo) * s / range; }
                l = lum(br, bg, bb);
            }
            case SATURATION -> { // setLum(setSat(cb, sat(cs)), lum(cb))
                float s = sat(sr, sg, sb);
                float lo = min3(br, bg, bb), range = max3(br, bg, bb) - lo;
                if (range == 0f) { r = g = b = 0f; } else { r = (br - lo) * s / range; g = (bg - lo) * s / range; b = (bb - lo) * s / range; }
                l = lum(br, bg, bb);
            }
            case COLOR -> { r = sr; g = sg; b = sb; l = lum(br, bg, bb); } // setLum(cs, lum(cb))
            default -> { r = br; g = bg; b = bb; l = lum(sr, sg, sb); } // LUMINOSITY: setLum(cb, lum(cs))
        }
        // setLum: 輝度を l にずらしてから、範囲の外を輝度を保ったまま 0〜1 へ寄せる（clipColor）
        float d = l - lum(r, g, b);
        r += d;
        g += d;
        b += d;
        float cl = lum(r, g, b), n = min3(r, g, b), x = max3(r, g, b);
        if (n < 0f) {
            float k = cl / (cl - n);
            r = cl + (r - cl) * k;
            g = cl + (g - cl) * k;
            b = cl + (b - cl) * k;
        }
        if (x > 1f) {
            float k = (1f - cl) / (x - cl);
            r = cl + (r - cl) * k;
            g = cl + (g - cl) * k;
            b = cl + (b - cl) * k;
        }
        return ((long) fixed(r) << 42) | ((long) fixed(g) << 21) | fixed(b);
    }

    private static int fixed(float v) {
        return v <= 0f ? 0 : v >= 1f ? MASK21 : Math.round(v * UNIT);
    }

    private static float lum(float r, float g, float b) {
        return 0.3f * r + 0.59f * g + 0.11f * b;
    }

    private static float sat(float r, float g, float b) {
        return max3(r, g, b) - min3(r, g, b);
    }

    private static float min3(float a, float b, float c) {
        return Math.min(a, Math.min(b, c));
    }

    private static float max3(float a, float b, float c) {
        return Math.max(a, Math.max(b, c));
    }

    /** {@code 255·co}（整数）を丸めて 0〜{@code a} に切る。 */
    private static int finish(int n, int a) {
        int v = (n + 127) / 255;
        return v <= 0 ? 0 : Math.min(v, a);
    }

    /** {@code 255·co}（浮動小数点）を丸めて 0〜{@code a} に切る。 */
    private static int finish(float n, int a) {
        int v = Math.round(n / 255f);
        return v <= 0 ? 0 : Math.min(v, a);
    }

    private static int div255(int v) {
        return (v + 127) / 255;
    }
}
