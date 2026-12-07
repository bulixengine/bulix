package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;

/**
 * 保つ層の合成の画素の処理（M3g-3。計画書 §1.20 決定 CI）: 保つ層の画素（疎なタイルの面 {@link TileSurface}。M3g-5）を姿勢で写して重ねる。
 * Chrome の合成と同じく双一次で写し（整数の平行移動なら写さずに読む）、不透明度・混合・クリップ（祖先の切り抜き）を掛ける。段（画面と同じ座標）は
 * {@link TileSurface#composite} が重ねる。行ごとに並列（{@link Rows}）。状態を持たない。
 */
final class LayerComposite {
    private LayerComposite() {
    }

    /**
     * 保つ層の画素 {@code src} を姿勢 {@code toDst}（層の画素 → {@code dst} の画素）で写し、{@code dst} の矩形 {@code [x0, x1) × [y0, y1)} へ
     * 重ねる。画素の中心を逆に写した点を双一次で読み（層の画素の縁は透明の余白なので外は透明）、クリップ {@code clip} の被覆率と
     * 不透明度 {@code opacity} を掛け、混合 {@code blend} で重ねる。整数の平行移動はそのまま読む。それ以外は、行のうち層の画素（縁の外 1 画素
     * まで）に掛かる区間だけを、読む点を 16.16 の固定小数で足しながら読む（M3g-5。点ごとに浮動小数で写して丸めると、回る層の重ねが 1 画素
     * 15 ns かかり、層を保たずに描き直すより遅かった）。
     */
    static void layer(TileSurface src, Matrix2D toDst, float opacity, BlendMode blend, Clip clip, Pixmap dst, int x0, int y0, int x1, int y1) {
        if (x1 <= x0 || y1 <= y0 || opacity <= 0f) return;
        Matrix2D inv = toDst.invert();
        if (inv == null || !inv.isFinite()) return;
        int[] d = dst.pixels();
        int dw = dst.width(), sw = src.width, sh = src.height;
        boolean clipped = clip != null && !clip.parts().isEmpty();
        boolean normal = blend == null || blend == BlendMode.NORMAL;
        boolean shift = inv.a() == 1.0 && inv.b() == 0.0 && inv.c() == 0.0 && inv.d() == 1.0
                && inv.e() == Math.rint(inv.e()) && inv.f() == Math.rint(inv.f());
        int tx = (int) inv.e(), ty = (int) inv.f();
        double ia = inv.a(), ib = inv.b(), ic = inv.c(), id = inv.d(), ie = inv.e(), jf = inv.f();
        long du = fixed(ia), dv = fixed(ib), uMax = (long) sw << 16, vMax = (long) sh << 16;
        // 双一次で読む画素は塗りの約 4 倍の仕事なので、並列にする閾値をその分だけ早める
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0) * (shift ? 1 : 4), (ya, yb) -> {
            double[] span = new double[2];
            for (int y = ya; y < yb; y++) {
                double cy = y + 0.5;
                int row = y * dw;
                if (shift) {
                    int v = y + ty;
                    if (v < 0 || v >= sh) continue;
                    for (int x = Math.max(x0, -tx), xe = Math.min(x1, sw - tx); x < xe; x++) {
                        int c = src.get(x + tx, v);
                        if (c != 0) put(d, row + x, c, opacity, clipped ? clip.coverage(x + 0.5, cy) : 1f, normal, blend);
                    }
                    continue;
                }
                double u0 = ia * (x0 + 0.5) + ic * cy + ie - 0.5, v0 = ib * (x0 + 0.5) + id * cy + jf - 0.5;
                span[0] = x0;
                span[1] = x1;
                if (!clampSpan(u0, ia, -1.0, sw, x0, span) || !clampSpan(v0, ib, -1.0, sh, x0, span)) continue;
                int xs = Math.max(x0, (int) Math.floor(span[0]) - 1), xe = Math.min(x1, (int) Math.ceil(span[1]) + 1);
                long u = fixed(u0 + ia * (xs - x0)), v = fixed(v0 + ib * (xs - x0));
                for (int x = xs; x < xe; x++, u += du, v += dv) {
                    if (u <= -65536L || v <= -65536L || u >= uMax || v >= vMax) continue;
                    int c = sample(src, u, v);
                    if (c != 0) put(d, row + x, c, opacity, clipped ? clip.coverage(x + 0.5, cy) : 1f, normal, blend);
                }
            }
        });
    }

    private static long fixed(double s) {
        return Math.round(s * 65536.0);
    }

    /** 1 画素を不透明度と被覆率 {@code cover} を掛けて重ねる。 */
    private static void put(int[] d, int o, int c, float opacity, float cover, boolean normal, BlendMode blend) {
        float k = opacity * cover;
        if (k <= 0f) return;
        if (k < 1f) c = SoftShapes.scalePremul(c, k);
        d[o] = normal ? SoftShapes.over(c, d[o]) : PixelBlend.blend(blend, c, d[o]);
    }

    /**
     * 行の上の 1 次式 {@code s(x) = s0 + ds × (x − x0)} が {@code (lo, hi)} に入る {@code x} の区間を {@code span = {from, to}} と交わす（空なら偽）。
     * 区間の端は丸めの分だけ外へ広げて使い、画素ごとの判定が最後の線を引く。
     */
    private static boolean clampSpan(double s0, double ds, double lo, double hi, int x0, double[] span) {
        if (ds == 0.0) return s0 > lo && s0 < hi;
        double a = x0 + (lo - s0) / ds, b = x0 + (hi - s0) / ds;
        if (a > b) {
            double t = a;
            a = b;
            b = t;
        }
        span[0] = Math.max(span[0], a);
        span[1] = Math.min(span[1], b);
        return span[0] < span[1] + 2;
    }

    /** 事前乗算の画素の双一次補間（範囲の外は端の画素）。 */
    static int bilinear(Pixmap pm, float u, float v) {
        int w = pm.width(), h = pm.height();
        int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1);
        int ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        return mix(pm.get(xa, ya), pm.get(xb, ya), pm.get(xa, yb), pm.get(xb, yb), u - x0, v - y0);
    }

    /**
     * タイルの面の双一次補間（16.16 の固定小数の点 {@code (u, v)}。端は端の画素。重みは 1/256 の整数〈{@link Blur#bilinear}〉）。4 点が 1 枚の
     * タイルに収まれば（ほとんどの点）タイルを 1 度だけ引き、4 点が同じ色なら混ぜない（M3g-5。点ごとに {@link TileSurface#get} を 4 度呼び
     * 浮動小数で混ぜると、回る層の重ねの時間の 9 割を占めた）。
     */
    static int sample(TileSurface pm, long u, long v) {
        int w = pm.width, h = pm.height;
        int x0 = (int) (u >> 16), y0 = (int) (v >> 16);
        int fx = (int) ((u >> 8) & 0xFF), fy = (int) ((v >> 8) & 0xFF);
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1);
        int ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        int c00, c10, c01, c11;
        if ((xa >> TileSurface.SHIFT) == (xb >> TileSurface.SHIFT) && (ya >> TileSurface.SHIFT) == (yb >> TileSurface.SHIFT)) {
            int t = (ya >> TileSurface.SHIFT) * pm.cols + (xa >> TileSurface.SHIFT);
            int[] a = pm.tile(t);
            if (a == null) return pm.solid(t);
            int m = TileSurface.SIZE - 1, ra = (ya & m) << TileSurface.SHIFT, rb = (yb & m) << TileSurface.SHIFT;
            c00 = a[ra | (xa & m)];
            c10 = a[ra | (xb & m)];
            c01 = a[rb | (xa & m)];
            c11 = a[rb | (xb & m)];
        } else {
            c00 = pm.get(xa, ya);
            c10 = pm.get(xb, ya);
            c01 = pm.get(xa, yb);
            c11 = pm.get(xb, yb);
        }
        if (c00 == c10 && c00 == c01 && c00 == c11) return c00; // 平らな所は混ぜない
        return Blur.bilinear(c00, c10, c01, c11, fx, fy);
    }

    private static int mix(int c00, int c10, int c01, int c11, float fx, float fy) {
        if ((c00 | c10 | c01 | c11) == 0) return 0;
        int out = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            float top = ((c00 >>> shift) & 0xFF) * (1 - fx) + ((c10 >>> shift) & 0xFF) * fx;
            float bot = ((c01 >>> shift) & 0xFF) * (1 - fx) + ((c11 >>> shift) & 0xFF) * fx;
            out |= Math.clamp(Math.round(top * (1 - fy) + bot * fy), 0, 255) << shift;
        }
        return out;
    }
}
