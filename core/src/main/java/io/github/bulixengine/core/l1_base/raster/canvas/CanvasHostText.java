package io.github.bulixengine.core.l1_base.raster.canvas;

import io.github.bulixengine.core.l1_base.raster.CanvasPattern;
import io.github.bulixengine.core.l1_base.raster.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Paint;
import io.github.bulixengine.core.l1_base.raster.Path2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.Rasterizer;
import io.github.bulixengine.core.l1_base.text.model.BidiFormat;
import io.github.bulixengine.core.l1_base.text.model.FontStyle;

/**
 * ホストが描く書体（{@link HostCanvasFace}）の {@code fillText}・{@code strokeText}（BX-397）。書体が返した画素の不透明度を被覆率にして、輪郭の書体と同じ
 * 合成（影・切り抜き・合成演算・{@code globalAlpha}）へ通す。塗りが単色なら色は書体が決めた画素の色（影つき・色つきの字形もそのまま）、グラデーションと
 * パターンなら字形の形だけを使って塗る。輪郭が無いので {@code strokeText} は縁取らず、線の塗りで同じ字形を描く。
 */
final class CanvasHostText {
    /** 書体に求める画素の 1 辺の上限（大きく拡げた文字は、この大きさで描かせて引き伸ばす）。 */
    private static final double MAX_PIXELS = 4096;

    private final CanvasRenderingContext2D ctx;

    CanvasHostText(CanvasRenderingContext2D ctx) {
        this.ctx = ctx;
    }

    /**
     * ベースラインの左の端 {@code (ox, oy)}（ユーザー空間）から描く。
     *
     * @param upright 変換が一様な拡大と平行移動だけか（字形の画素をデバイスの画素の境へそろえる）
     */
    void draw(HostCanvasFace face, String text, FontStyle style, double ox, double oy, double width, double asc, double desc, Paint paint,
              Matrix2D m, double scale, boolean upright) {
        text = BidiFormat.strip(text);
        double height = asc + desc;
        if (text.isBlank() || !(width > 0) || !(height > 0)) return;
        double k = Math.min(scale, MAX_PIXELS / Math.max(width, height));
        int pw = Math.max(1, (int) Math.ceil(width * k)), ph = Math.max(1, (int) Math.ceil(height * k));
        Matrix2D to = m;
        double left = ox, top = oy - asc, w = pw / k, h = ph / k;
        if (upright) {
            to = Matrix2D.IDENTITY;
            left = Math.round(m.applyX(ox, oy));
            top = Math.round(m.applyY(ox, oy) - asc * scale);
            w *= scale;
            h *= scale;
        }
        Rasterizer.Coverage box = Rasterizer.fill(new Path2D().rect(left, top, w, h).flatten(to, CanvasRenderingContext2D.FLATTEN_TOLERANCE),
                false, ctx.bitmap.width(), ctx.bitmap.height());
        if (box == null) return; // 面の外: 書体に描かせない
        boolean solid = paint instanceof Paint.Solid;
        Pixmap img = face.canvasText(text, style, (float) asc, (float) width, (float) height, solid ? ((Paint.Solid) paint).argb() : 0xFF000000, pw, ph);
        if (img == null || img.width() <= 0 || img.height() <= 0) return;
        CanvasPattern glyphs = new CanvasPattern(img, "no-repeat").smoothing(ctx.state.smoothing);
        glyphs.setTransform(Matrix2D.translate(left, top).multiply(Matrix2D.scale(w / img.width(), h / img.height())));
        ctx.compositor.drawCoverage(shapeOf(box, glyphs.shader(to)), solid ? new Opaque(glyphs) : paint, solid ? to : m);
    }

    /** 箱の被覆率に、字形の画素の不透明度を掛けたもの（影も字形の形になる）。 */
    private static Rasterizer.Coverage shapeOf(Rasterizer.Coverage box, Paint.Shader glyphs) {
        byte[] data = new byte[box.width() * box.height()];
        for (int y = 0, i = 0; y < box.height(); y++) {
            for (int x = 0; x < box.width(); x++, i++) {
                int cover = box.data()[i] & 0xFF;
                if (cover == 0) continue;
                int a = glyphs.colorAt(box.x() + x + 0.5, box.y() + y + 0.5) >>> 24;
                data[i] = (byte) ((cover * a + 127) / 255);
            }
        }
        return new Rasterizer.Coverage(box.x(), box.y(), box.width(), box.height(), data);
    }

    /** 字形の画素の、不透明にした色（不透明度は {@link #shapeOf} の被覆率が持つ）。 */
    private static final class Opaque extends Paint {
        private final Paint glyphs;

        Opaque(Paint glyphs) {
            this.glyphs = glyphs;
        }

        @Override
        public Shader shader(Matrix2D toDevice) {
            Shader s = glyphs.shader(toDevice);
            return (x, y) -> {
                int c = s.colorAt(x, y), a = c >>> 24;
                if (a == 0 || a == 255) return c;
                return 0xFF000000 | full(c >> 16 & 0xFF, a) << 16 | full(c >> 8 & 0xFF, a) << 8 | full(c & 0xFF, a);
            };
        }

        private static int full(int premultiplied, int a) {
            return Math.min(255, (premultiplied * 255 + a / 2) / a);
        }
    }
}
