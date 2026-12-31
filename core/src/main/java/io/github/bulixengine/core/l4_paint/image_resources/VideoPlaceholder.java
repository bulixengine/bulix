package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;

/**
 * 復号の口が「この環境では再生できない」と答えた {@code <video>} に描く画（計画書 §3.8 BX-261）。暗い面の中央に一文を置く。
 * 描く大きさごとに作り、最後の大きさの 1 枚だけを覚える（面ごとの実例が持つ。static には置かない）。
 */
public final class VideoPlaceholder {

    /** 面の色（不透明）。 */
    public static final int BACKGROUND = 0xFF202020;
    static final String MESSAGE = "Video playback is not supported here";

    private ImageProvider.Image last;

    /** {@code boxW × boxH}（デバイス画素）の画。固有の大きさも同じにするので、{@code object-fit} は伸び縮みさせない。 */
    public synchronized ImageProvider.Image at(int boxW, int boxH) {
        int w = Math.max(1, Math.min(boxW, SvgImage.MAX_RASTER)), h = Math.max(1, Math.min(boxH, SvgImage.MAX_RASTER));
        ImageProvider.Image hit = last;
        if (hit != null && hit.pixmap().width() == w && hit.pixmap().height() == h) return hit;
        last = hit = new ImageProvider.Image(draw(w, h), w, h);
        return hit;
    }

    static Pixmap draw(int w, int h) {
        double size = Math.max(8, Math.min(16, Math.min(h * 0.12, w / 22.0)));
        String svg = "<svg xmlns='http://www.w3.org/2000/svg' width='" + w + "' height='" + h + "' viewBox='0 0 " + w + " " + h + "'>"
                + "<rect width='" + w + "' height='" + h + "' fill='#202020'/>"
                + "<text x='" + (w / 2.0) + "' y='" + (h / 2.0 + size * 0.35) + "' font-size='" + size
                + "' font-family='sans-serif' fill='#c8c8c8' text-anchor='middle'>" + MESSAGE + "</text></svg>";
        SvgImage image = SvgImage.parse(svg);
        Pixmap p = image == null ? null : image.rasterize(w, h, 0xFF000000, SystemFonts.system(),
                io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients::tile);
        if (p != null) return p;
        Pixmap plain = new Pixmap(w, h); // 書体の無い環境でも面は描く
        java.util.Arrays.fill(plain.pixels(), BACKGROUND);
        return plain;
    }
}
