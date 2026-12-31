package io.github.bulixengine.core.l4_paint.box_painting.image_placement;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageEntry;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageStore;
import io.github.bulixengine.core.l2_document.svg.SvgReference;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;

/**
 * SVG を描く項目の画像（置換の中身 {@link RasterImage}）にする。画素は項目が直に持つ。同じ内容・大きさ・色・持ち主の描き直しは
 * {@link RasterImageStore} の覚えで省く（BX-323B ②。以前は項目の文字 {@code raster:<鍵>@<幅>x<高さ>} から描くたびに鍵と大きさを区切り直した）。
 */
public final class RasterPainting {

    /** ラスタライズの一辺の上限（px）。 */
    private static final int MAX_SIDE = 2048;

    private RasterPainting() {}

    /**
     * SVG の写し {@code svg}（{@link SvgSnapshot}。inline の svg は箱の木が写した値、画像の SVG は {@code SvgImage} の値）を、{@code fit} で
     * 決まる中身の大きさ（デバイスピクセル比を掛けた画素数）に描く。同じ内容・大きさ・色は覚えた画素を返す。描けなければ・箱が空なら null。
     * 描画は生きた DOM の木と文書のスタイルシートを読まない（BX-330 ②・決定 F）。
     *
     * @param intrW 固有の幅（CSS px）。{@code object-fit} の縦横比の基準
     * @param color {@code currentColor} になる色（非乗算 ARGB）
     */
    public static RasterImage svgImage(SvgSnapshot svg, double intrW, double intrH, ImageFitMode fit, float boxW, float boxH, int color,
                                       float devicePixelRatio) {
        if (svg == null || !(boxW > 0) || !(boxH > 0)) return null;
        float[] obj = ObjectFit.objectSize(fit, (float) intrW, (float) intrH, boxW, boxH);
        float dpr = Math.max(1f, Math.min(4f, devicePixelRatio));
        double sw = obj[0] * dpr;
        double sh = obj[1] * dpr;
        double k = Math.min(1.0, MAX_SIDE / Math.max(1.0, Math.max(sw, sh)));
        int pw = (int) Math.max(1, Math.round(sw * k));
        int ph = (int) Math.max(1, Math.round(sh * k));
        // 寸法の無い文書は具体的な大きさ（CSS px）をビューポートにする（同じ画素数でも DPR が違えば別の絵）
        String key = "svg:" + Long.toHexString(svg.signature()) + ":" + pw + "x" + ph + "@" + obj[0] + "x" + obj[1] + ":" + Integer.toHexString(color);
        // 字は文脈の書体の解決で引くので、描いた書体の解決を持ち主にする（別の書体の面の画素を使い回さない。BX-324）
        io.github.bulixengine.core.l1_base.text.text_types.FontResolver fonts = PaintServices.fontResolver();
        RasterImageEntry entry = RasterImageStore.getOrCreate(key, fonts, () -> svg.render(pw, ph, obj[0], obj[1], color, fonts, Gradients::tile));
        if (entry == null) return null;
        return new RasterImage(entry, Math.max(1, Math.round(obj[0])), Math.max(1, Math.round(obj[1])));
    }

    /**
     * 文書の中の {@code <mask>} の写し {@code mask} を、領域 {@code region}（枠の箱 {@code boxW × boxH} の左上が原点の CSS px）について DPR を掛けた
     * 画素数に描く（{@link SvgReference#renderMask}。BX-323B ②）。同じ内容・領域・枠の箱・切り方・色は覚えた画素を返す。
     */
    public static RasterImage maskImage(SvgReference mask, float[] region, float boxW, float boxH, boolean luminance, int color,
                                        float devicePixelRatio) {
        if (mask == null || !(region[2] > 0) || !(region[3] > 0)) return null;
        float dpr = Math.max(1f, Math.min(4f, devicePixelRatio));
        double k = Math.min(1.0, MAX_SIDE / Math.max(1.0, Math.max(region[2] * dpr, region[3] * dpr)));
        int pw = (int) Math.max(1, Math.round(region[2] * dpr * k));
        int ph = (int) Math.max(1, Math.round(region[3] * dpr * k));
        String key = "mask:" + Long.toHexString(mask.signature()) + ":" + pw + "x" + ph + "@" + region[0] + "," + region[1] + ","
                + region[2] + "," + region[3] + "/" + boxW + "x" + boxH + (luminance ? ":l:" : ":a:") + Integer.toHexString(color);
        io.github.bulixengine.core.l1_base.text.text_types.FontResolver fonts = PaintServices.fontResolver();
        RasterImageEntry entry = RasterImageStore.getOrCreate(key, fonts,
                () -> mask.renderMask(pw, ph, region, boxW, boxH, luminance, color, fonts, Gradients::tile));
        if (entry == null) return null;
        return new RasterImage(entry, Math.max(1, Math.round(region[2])), Math.max(1, Math.round(region[3])));
    }
}
