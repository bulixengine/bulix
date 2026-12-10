package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.raster.RasterImageEntry;

import com.nishiyu.enderframelib.core.paint.ObjectFit;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.raster.RasterImageStore;
import com.nishiyu.enderframelib.core.raster.svg.SvgSnapshot;

/**
 * SVG を描画項目の画像（{@code raster:<key>@<幅>x<高さ>}）にする。表示項目は文字列しか持てないので、
 * 画素は {@link RasterImageStore} に置き、項目にはキーと CSS px の大きさ（{@code object-fit} の縦横比の基準）を入れる。
 */
public final class RasterPainting {

    /** ラスタライズの一辺の上限（px）。 */
    private static final int MAX_SIDE = 2048;

    private RasterPainting() {}

    /**
     * SVG の写し {@code svg}（{@link SvgSnapshot}。inline の svg は箱の木が写した値、画像の SVG は {@code SvgImage} の値）を、{@code fit} で
     * 決まる中身の大きさ（デバイスピクセル比を掛けた画素数）に描いて置く。同じ内容・大きさ・色はキャッシュされる。描画は生きた DOM の木と
     * 文書のスタイルシートを読まない（M8-8 ②・決定 F）。
     *
     * @param intrW 固有の幅（CSS px）。{@code object-fit} の縦横比の基準
     * @param color {@code currentColor} になる色（非乗算 ARGB）
     */
    public static String svgSrc(SvgSnapshot svg, double intrW, double intrH, ImageFitMode fit, float boxW, float boxH, int color,
                                float devicePixelRatio) {
        if (!(boxW > 0) || !(boxH > 0)) return "";
        float[] obj = ObjectFit.objectSize(fit, (float) intrW, (float) intrH, boxW, boxH);
        float dpr = Math.max(1f, Math.min(4f, devicePixelRatio));
        double sw = obj[0] * dpr;
        double sh = obj[1] * dpr;
        double k = Math.min(1.0, MAX_SIDE / Math.max(1.0, Math.max(sw, sh)));
        int pw = (int) Math.max(1, Math.round(sw * k));
        int ph = (int) Math.max(1, Math.round(sh * k));
        String key = "svg:" + Long.toHexString(svg.signature()) + ":" + pw + "x" + ph + ":" + Integer.toHexString(color);
        // 字は文脈の書体の解決で引くので、描いた書体の解決を持ち主にする（別の書体の面の画素を使い回さない。M8-3）
        com.nishiyu.enderframelib.core.text.model.FontResolver fonts = PaintServices.fontResolver();
        RasterImageEntry entry = RasterImageStore.getOrCreate(key, fonts, () -> svg.render(pw, ph, color, fonts));
        if (entry == null) return "";
        return RasterImageStore.src(key) + "@" + Math.max(1, Math.round(obj[0])) + "x" + Math.max(1, Math.round(obj[1]));
    }

    /** {@code raster:<key>@<w>x<h>} の CSS px の大きさ。無ければ null。 */
    public static int[] cssSizeOf(String src) {
        int at = src.lastIndexOf('@');
        int x = src.lastIndexOf('x');
        if (at < 0 || x < at) return null;
        try {
            return new int[]{Integer.parseInt(src.substring(at + 1, x)), Integer.parseInt(src.substring(x + 1))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** {@code raster:<key>@...} のキー。 */
    public static String keyOf(String src) {
        int at = src.lastIndexOf('@');
        return RasterImageStore.keyOf(at < 0 ? src : src.substring(0, at));
    }
}
