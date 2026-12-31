package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.raster.ImageData;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;


/** {@link CanvasRenderingContext2D} の画像（{@code drawImage} の切り抜きと拡大・{@code getImageData}・{@code putImageData}）。本体から分けた（BX-242）。 */
final class CanvasImages {
    private final CanvasRenderingContext2D ctx;

    CanvasImages(CanvasRenderingContext2D ctx) {
        this.ctx = ctx;
    }

    void draw(Pixmap img, double sx, double sy, double sw, double sh,
                          double dx, double dy, double dw, double dh) {
        if (img == null || !CanvasRenderingContext2D.finite(sx, sy) || !CanvasRenderingContext2D.finite(sw, sh) || !CanvasRenderingContext2D.finite(dx, dy) || !CanvasRenderingContext2D.finite(dw, dh)) return;
        if (sw == 0 || sh == 0 || dw == 0 || dh == 0) return;
        // 負の幅・高さは、反対側を起点にした同じ矩形
        if (sw < 0) {
            sx += sw;
            sw = -sw;
        }
        if (sh < 0) {
            sy += sh;
            sh = -sh;
        }
        double cx0 = Math.max(0, sx);
        double cy0 = Math.max(0, sy);
        double cx1 = Math.min(img.width(), sx + sw);
        double cy1 = Math.min(img.height(), sy + sh);
        if (cx0 >= cx1 || cy0 >= cy1) return;
        // 元の矩形が画像からはみ出す分は、先の矩形も同じ比で切る
        double kx = dw / sw;
        double ky = dh / sh;
        double ndx = dx + (cx0 - sx) * kx;
        double ndy = dy + (cy0 - sy) * ky;
        double ndw = (cx1 - cx0) * kx;
        double ndh = (cy1 - cy0) * ky;
        int isx = (int) Math.floor(cx0);
        int isy = (int) Math.floor(cy0);
        int isw = Math.max(1, (int) Math.ceil(cx1) - isx);
        int ish = Math.max(1, (int) Math.ceil(cy1) - isy);
        CanvasPattern pattern = new CanvasPattern(img, isx, isy, isw, ish, "no-repeat").smoothing(ctx.state.smoothing);
        pattern.setTransform(Matrix2D.translate(ndx - (cx0 - isx) * ndw / (cx1 - cx0), ndy - (cy0 - isy) * ndh / (cy1 - cy0))
                .multiply(Matrix2D.scale(ndw / (cx1 - cx0), ndh / (cy1 - cy0))));
        ctx.fillPolys(new Path2D().rect(ndx, ndy, ndw, ndh).flatten(ctx.state.transform, CanvasRenderingContext2D.FLATTEN_TOLERANCE), false, pattern);
    }

    ImageData get(int sx, int sy, int sw, int sh) {
        if (sw == 0 || sh == 0) throw new IllegalArgumentException("IndexSizeError: zero size");
        if (sw < 0) {
            sx += sw;
            sw = -sw;
        }
        if (sh < 0) {
            sy += sh;
            sh = -sh;
        }
        ImageData out = new ImageData(sw, sh);
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                int argb = ctx.bitmap.getStraight(sx + x, sy + y);
                if (argb != 0) out.setArgb(x, y, argb);
            }
        }
        return out;
    }

    void put(ImageData img, int dx, int dy, int dirtyX, int dirtyY, int dirtyW, int dirtyH) {
        if (dirtyW < 0) {
            dirtyX += dirtyW;
            dirtyW = -dirtyW;
        }
        if (dirtyH < 0) {
            dirtyY += dirtyH;
            dirtyH = -dirtyH;
        }
        int x0 = Math.max(0, dirtyX);
        int y0 = Math.max(0, dirtyY);
        int x1 = Math.min(img.width(), dirtyX + dirtyW);
        int y1 = Math.min(img.height(), dirtyY + dirtyH);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int bx = dx + x;
                int by = dy + y;
                if (bx < 0 || by < 0 || bx >= ctx.bitmap.width() || by >= ctx.bitmap.height()) continue;
                ctx.bitmap.setStraight(bx, by, img.argbAt(x, y));
            }
        }
        ctx.modCount++;
    }
}
