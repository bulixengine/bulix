package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;

/**
 * 保つ層の合成の画素の処理（M3g-3。計画書 §1.20 決定 CI）: 段（画面と同じ座標の画素）を src-over で、保つ層の画素を姿勢で写して重ねる。
 * 保つ層は Chrome の合成と同じく双一次で写し（整数の平行移動なら写さずに読む）、不透明度・混合・クリップ（祖先の切り抜き）を掛ける。
 * 行ごとに並列（{@link Rows}）。状態を持たない。
 */
final class LayerComposite {
    private LayerComposite() {
    }

    /**
     * 段の画素 {@code src}（画面の座標の {@code (sx, sy)} に置いた画素）の、画面の矩形 {@code [x0, x1) × [y0, y1)}（{@code src} の中）を
     * {@code dst}（画面）へ src-over で重ねる。
     */
    static void segment(Pixmap src, int sx, int sy, Pixmap dst, int x0, int y0, int x1, int y1) {
        if (x1 <= x0 || y1 <= y0) return;
        int[] s = src.pixels(), d = dst.pixels();
        int w = dst.width(), sw = src.width();
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int so = (y - sy) * sw - sx;
                for (int o = y * w + x0, x = x0; x < x1; o++, x++) {
                    int c = s[so + x];
                    if (c == 0) continue;
                    d[o] = (c >>> 24) == 0xFF ? c : SoftShapes.over(c, d[o]);
                }
            }
        });
    }

    /**
     * 保つ層の画素 {@code src} を姿勢 {@code toDst}（層の画素 → {@code dst} の画素）で写し、{@code dst} の矩形 {@code [x0, x1) × [y0, y1)} へ
     * 重ねる。画素の中心を逆に写した点を双一次で読み（層の画素の縁は透明の余白なので外は透明）、クリップ {@code clip} の被覆率と
     * 不透明度 {@code opacity} を掛け、混合 {@code blend} で重ねる。
     */
    static void layer(Pixmap src, Matrix2D toDst, float opacity, BlendMode blend, Clip clip, Pixmap dst, int x0, int y0, int x1, int y1) {
        if (x1 <= x0 || y1 <= y0 || opacity <= 0f) return;
        Matrix2D inv = toDst.invert();
        if (inv == null || !inv.isFinite()) return;
        int[] d = dst.pixels(), s = src.pixels();
        int dw = dst.width(), sw = src.width(), sh = src.height();
        boolean clipped = clip != null && !clip.parts().isEmpty();
        boolean normal = blend == null || blend == BlendMode.NORMAL;
        boolean shift = inv.a() == 1.0 && inv.b() == 0.0 && inv.c() == 0.0 && inv.d() == 1.0
                && inv.e() == Math.rint(inv.e()) && inv.f() == Math.rint(inv.f());
        int tx = (int) inv.e(), ty = (int) inv.f();
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                double cy = y + 0.5;
                for (int x = x0; x < x1; x++) {
                    int c;
                    if (shift) {
                        int u = x + tx, v = y + ty;
                        if (u < 0 || v < 0 || u >= sw || v >= sh) continue;
                        c = s[v * sw + u];
                    } else {
                        double cx = x + 0.5;
                        double u = inv.a() * cx + inv.c() * cy + inv.e() - 0.5, v = inv.b() * cx + inv.d() * cy + inv.f() - 0.5;
                        if (u <= -1.0 || v <= -1.0 || u >= sw || v >= sh) continue;
                        c = bilinear(src, (float) u, (float) v);
                    }
                    if (c == 0) continue;
                    float k = opacity;
                    if (clipped) k *= clip.coverage(x + 0.5, cy);
                    if (k <= 0f) continue;
                    if (k < 1f) c = SoftShapes.scalePremul(c, k);
                    int o = y * dw + x;
                    d[o] = normal ? SoftShapes.over(c, d[o]) : PixelBlend.blend(blend, c, d[o]);
                }
            }
        });
    }

    /** 事前乗算の画素の双一次補間（範囲の外は端の画素）。 */
    static int bilinear(Pixmap pm, float u, float v) {
        int w = pm.width(), h = pm.height();
        int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
        float fx = u - x0, fy = v - y0;
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1);
        int ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        int c00 = pm.get(xa, ya), c10 = pm.get(xb, ya), c01 = pm.get(xa, yb), c11 = pm.get(xb, yb);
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
