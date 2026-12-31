package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.raster.CompositeOp;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Rasterizer;
import io.github.bulixengine.core.l1_base.raster.vector_path.Stroker;
import java.util.ArrayList;
import java.util.List;

/** {@link CanvasRenderingContext2D} の被覆率の描画（塗り・合成演算・影・クリップ・消去・線の多角形化）。本体から分けた（BX-242）。 */
final class CanvasCompositor {
    private final CanvasRenderingContext2D ctx;

    CanvasCompositor(CanvasRenderingContext2D ctx) {
        this.ctx = ctx;
    }

    Rasterizer.Coverage clipToBitmap(Rasterizer.Coverage c) {
        int x0 = Math.max(0, c.x());
        int y0 = Math.max(0, c.y());
        int x1 = Math.min(ctx.bitmap.width(), c.x() + c.width());
        int y1 = Math.min(ctx.bitmap.height(), c.y() + c.height());
        if (x0 >= x1 || y0 >= y1) return null;
        if (x0 == c.x() && y0 == c.y() && x1 - x0 == c.width() && y1 - y0 == c.height()) return c;
        byte[] data = new byte[(x1 - x0) * (y1 - y0)];
        for (int y = y0; y < y1; y++) {
            System.arraycopy(c.data(), (y - c.y()) * c.width() + (x0 - c.x()), data, (y - y0) * (x1 - x0), x1 - x0);
        }
        return new Rasterizer.Coverage(x0, y0, x1 - x0, y1 - y0, data);
    }

    /**
     * 被覆率を、塗りと合成演算と影とクリップに従って描く。{@code paintToDevice} は塗りの座標系からデバイスへの変換。
     */
    void drawCoverage(Rasterizer.Coverage cov, Paint paint, Matrix2D paintToDevice) {
        if (cov != null && hasShadow()) drawShadow(cov);
        composite(cov, paint.shader(paintToDevice), ctx.state.globalAlpha);
        ctx.modCount++;
    }

    boolean hasShadow() {
        return (ctx.state.shadowColor >>> 24) != 0
                && (ctx.state.shadowBlur != 0 || ctx.state.shadowOffsetX != 0 || ctx.state.shadowOffsetY != 0);
    }

    void drawShadow(Rasterizer.Coverage cov) {
        double sigma = ctx.state.shadowBlur / 2;
        int pad = sigma > 0 ? (int) Math.ceil(sigma * 3) + 1 : 0;
        int ox = (int) Math.round(ctx.state.shadowOffsetX);
        int oy = (int) Math.round(ctx.state.shadowOffsetY);
        int w = cov.width() + pad * 2;
        int h = cov.height() + pad * 2;
        float[] a = new float[w * h];
        for (int y = 0; y < cov.height(); y++) {
            for (int x = 0; x < cov.width(); x++) {
                a[(y + pad) * w + x + pad] = (cov.data()[y * cov.width() + x] & 0xFF) / 255f;
            }
        }
        if (sigma > 0) blur(a, w, h, sigma);
        byte[] data = new byte[w * h];
        for (int i = 0; i < data.length; i++) data[i] = (byte) Math.min(255, Math.round(a[i] * 255f));
        Rasterizer.Coverage sc = clipToBitmap(new Rasterizer.Coverage(cov.x() - pad + ox, cov.y() - pad + oy, w, h, data));
        if (sc == null) return;
        final int shadow = Pixmap.premultiply(ctx.state.shadowColor);
        composite(sc, (x, y) -> shadow, ctx.state.globalAlpha);
    }

    /** ガウスぼかしを 3 回の箱ぼかしで近似する。 */
    static void blur(float[] a, int w, int h, double sigma) {
        int d = Math.max(1, (int) Math.floor(sigma * 3 * Math.sqrt(2 * Math.PI) / 4 + 0.5));
        float[] tmp = new float[Math.max(w, h)];
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < h; y++) boxLine(a, y * w, 1, w, d, tmp);
            for (int x = 0; x < w; x++) boxLine(a, x, w, h, d, tmp);
        }
    }

    static void boxLine(float[] a, int start, int step, int n, int d, float[] tmp) {
        int r0 = d / 2;
        int r1 = d - r0 - 1;
        float sum = 0;
        for (int i = -r0; i <= r1; i++) if (i >= 0 && i < n) sum += a[start + i * step];
        float inv = 1f / d;
        for (int i = 0; i < n; i++) {
            tmp[i] = sum * inv;
            int add = i + r1 + 1;
            int sub = i - r0;
            if (add < n) sum += a[start + add * step];
            if (sub >= 0) sum -= a[start + sub * step];
        }
        for (int i = 0; i < n; i++) a[start + i * step] = tmp[i];
    }

    void composite(Rasterizer.Coverage cov, Paint.Shader shader, double globalAlpha) {
        CompositeOp op = ctx.state.composite;
        int w = ctx.bitmap.width();
        int h = ctx.bitmap.height();
        int[] px = ctx.bitmap.pixels();
        byte[] clip = ctx.state.clip;
        int alpha256 = (int) Math.round(globalAlpha * 255);
        boolean everywhere = op.affectsOutsideShape();
        int x0 = everywhere ? 0 : cov.x();
        int y0 = everywhere ? 0 : cov.y();
        int x1 = everywhere ? w : cov.x() + cov.width();
        int y1 = everywhere ? h : cov.y() + cov.height();
        boolean solid = shader.isSolid();
        int solidColor = shader.solidColor();
        boolean fast = op == CompositeOp.SOURCE_OVER;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int c = cov == null ? 0 : cov.at(x, y);
                if (c == 0 && !everywhere) continue;
                int idx = y * w + x;
                int mask = clip == null ? 255 : (clip[idx] & 0xFF);
                if (mask == 0) continue;
                int src = c == 0 ? 0 : (solid ? solidColor : shader.colorAt(x + 0.5, y + 0.5));
                int scale = c == 0 ? 0 : Pixmap.div255(c * alpha256);
                if (scale != 255 && src != 0) src = scalePremultiplied(src, scale);
                if (fast && src == 0) continue;
                int dst = px[idx];
                int out = op.apply(src, dst);
                if (mask != 255) out = lerp(dst, out, mask);
                px[idx] = out;
            }
        }
    }

    /** 事前乗算の画素の全成分に {@code k / 255} を掛ける。 */
    static int scalePremultiplied(int pm, int k) {
        if (k >= 255) return pm;
        if (k <= 0) return 0;
        return (Pixmap.div255((pm >>> 24) * k) << 24)
                | (Pixmap.div255(((pm >> 16) & 0xFF) * k) << 16)
                | (Pixmap.div255(((pm >> 8) & 0xFF) * k) << 8)
                | Pixmap.div255((pm & 0xFF) * k);
    }

    static int lerp(int from, int to, int t) {
        int it = 255 - t;
        return (Pixmap.div255((from >>> 24) * it + (to >>> 24) * t) << 24)
                | (Pixmap.div255(((from >> 16) & 0xFF) * it + ((to >> 16) & 0xFF) * t) << 16)
                | (Pixmap.div255(((from >> 8) & 0xFF) * it + ((to >> 8) & 0xFF) * t) << 8)
                | Pixmap.div255((from & 0xFF) * it + (to & 0xFF) * t);
    }

    /** {@code clearRect}: 変換した矩形の領域を透明にする（クリップは効く）。 */
    void clearRect(double x, double y, double w, double h) {
        if (!CanvasRenderingContext2D.finite(x, y) || !CanvasRenderingContext2D.finite(w, h) || w == 0 || h == 0) return;
        Rasterizer.Coverage cov = Rasterizer.fill(
                new Path2D().rect(x, y, w, h).flatten(ctx.state.transform, CanvasRenderingContext2D.FLATTEN_TOLERANCE), false, ctx.bitmap.width(), ctx.bitmap.height());
        if (cov == null) return;
        int[] px = ctx.bitmap.pixels();
        byte[] clip = ctx.state.clip;
        for (int row = 0; row < cov.height(); row++) {
            int y0 = cov.y() + row;
            for (int col = 0; col < cov.width(); col++) {
                int c = cov.data()[row * cov.width() + col] & 0xFF;
                if (c == 0) continue;
                int x0 = cov.x() + col;
                int idx = y0 * ctx.bitmap.width() + x0;
                if (clip != null) c = Pixmap.div255(c * (clip[idx] & 0xFF));
                if (c == 0) continue;
                px[idx] = c == 255 ? 0 : scalePremultiplied(px[idx], 255 - c);
            }
        }
        ctx.modCount++;
    }

    void clipPolys(List<Path2D.Polyline> polys, boolean evenOdd) {
        int w = ctx.bitmap.width();
        int h = ctx.bitmap.height();
        byte[] next = new byte[w * h];
        Rasterizer.Coverage cov = Rasterizer.fill(polys, evenOdd, w, h);
        if (cov != null) {
            byte[] old = ctx.state.clip;
            for (int row = 0; row < cov.height(); row++) {
                for (int col = 0; col < cov.width(); col++) {
                    int c = cov.data()[row * cov.width() + col] & 0xFF;
                    if (c == 0) continue;
                    int idx = (cov.y() + row) * w + cov.x() + col;
                    next[idx] = (byte) (old == null ? c : Pixmap.div255(c * (old[idx] & 0xFF)));
                }
            }
        }
        ctx.state.clip = next;
    }

    /** ユーザー空間の折れ線を太らせ、デバイス座標の多角形にする。 */
    List<Path2D.Polyline> strokePolygons(List<Path2D.Polyline> userLines, double scale) {
        List<Path2D.Polyline> user = Stroker.stroke(userLines, ctx.state.lineWidth, ctx.state.lineCap, ctx.state.lineJoin,
                ctx.state.miterLimit, ctx.state.lineDash, ctx.state.lineDashOffset, CanvasRenderingContext2D.FLATTEN_TOLERANCE / Math.max(1e-6, scale));
        List<Path2D.Polyline> out = new ArrayList<>(user.size());
        Matrix2D m = ctx.state.transform;
        for (Path2D.Polyline pl : user) {
            double[] xy = new double[pl.count() * 2];
            for (int i = 0; i < pl.count(); i++) {
                xy[i * 2] = m.applyX(pl.x(i), pl.y(i));
                xy[i * 2 + 1] = m.applyY(pl.x(i), pl.y(i));
            }
            out.add(new Path2D.Polyline(xy, pl.count(), true));
        }
        return out;
    }
}
