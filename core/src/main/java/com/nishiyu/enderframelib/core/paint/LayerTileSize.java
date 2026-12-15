package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.box.NaturalSize;
import com.nishiyu.enderframelib.core.css.LayerSizes;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;

/**
 * 背景・マスクの層の 1 枚のタイルの大きさ（CSS Backgrounds 3 §3.9 の {@code background-size} と CSS Images 3 §5.3 の既定の大きさの決め方。
 * 既定の物の大きさは配置領域）。{@link BoxDecorations#tiles} から分けた（M9-3B ②）。
 *
 * <p>何が壊れていたか: 以前は固有の大きさを「幅と高さが揃うか、無いか」の 2 通りでしか持たず、寸法の無い SVG は 300×150、{@code viewBox} だけの
 * SVG は {@code viewBox} の数で描いた。比だけを持つ画像は配置領域に収め（{@code contain}）、比も無い画像は配置領域の大きさにする。</p>
 */
final class LayerTileSize {

    private LayerTileSize() {}

    /** SVG の文書 {@code svg} の固有の大きさ（{@link SvgImage#naturalWidth} ほか）。 */
    static NaturalSize of(SvgImage svg) {
        return new NaturalSize((float) svg.naturalWidth(), (float) svg.naturalHeight(), (float) svg.naturalRatio());
    }

    /** 大きさの指定 {@code size}・配置領域 {@code areaW × areaH}・固有の大きさ {@code n}（無ければ null。グラデーション）のタイルの {@code [幅, 高さ]}。 */
    static float[] of(LayerSizes.Size size, float areaW, float areaH, NaturalSize n, float rootW, float rootH, float fontSize, float rootFontSize) {
        boolean ratio = n != null && n.hasRatio();
        if (size.auto()) return defaultSize(Float.NaN, Float.NaN, n, areaW, areaH);
        if (size.fit() != LayerSizes.Fit.LENGTH) {
            if (!ratio) return new float[]{areaW, areaH};
            boolean cover = size.fit() == LayerSizes.Fit.COVER;
            float w = areaW, h = areaW / n.ratio();
            if (cover ? h < areaH : h > areaH) {
                h = areaH;
                w = areaH * n.ratio();
            }
            return new float[]{w, h};
        }
        float w = size.hasWidth() ? size.widthPx(areaW, rootW, rootH, fontSize, rootFontSize) : Float.NaN;
        float h = size.hasHeight() ? size.heightPx(areaH, rootW, rootH, fontSize, rootFontSize) : Float.NaN;
        return defaultSize(w, h, n, areaW, areaH);
    }

    /**
     * 既定の大きさの決め方（CSS Images 3 §5.3.1）: 指定の幅 {@code w}・高さ {@code h}（{@code auto} は NaN）を、固有の大きさと比で補い、
     * どちらも無ければ既定の物の大きさ {@code dw × dh}。両方とも指定が無く比だけなら、既定の物の大きさに収める。
     */
    static float[] defaultSize(float w, float h, NaturalSize n, float dw, float dh) {
        boolean hasW = !Float.isNaN(w), hasH = !Float.isNaN(h);
        if (hasW && hasH) return new float[]{w, h};
        boolean ratio = n != null && n.hasRatio();
        if (hasW) return new float[]{w, ratio ? w / n.ratio() : n != null && n.hasHeight() ? n.height() : dh};
        if (hasH) return new float[]{ratio ? h * n.ratio() : n != null && n.hasWidth() ? n.width() : dw, h};
        if (n == null) return new float[]{dw, dh};
        if (n.hasWidth() && n.hasHeight()) return new float[]{n.width(), n.height()};
        if (n.hasWidth()) return new float[]{n.width(), ratio ? n.width() / n.ratio() : dh};
        if (n.hasHeight()) return new float[]{ratio ? n.height() * n.ratio() : dw, n.height()};
        if (!ratio) return new float[]{dw, dh};
        return dw / n.ratio() <= dh ? new float[]{dw, dw / n.ratio()} : new float[]{dh * n.ratio(), dh};
    }
}
