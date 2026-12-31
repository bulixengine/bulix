package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import io.github.bulixengine.core.l2_document.box_tree.box_types.NaturalSize;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerSizes;
import io.github.bulixengine.core.l2_document.svg.SvgImage;

/**
 * 背景・マスクの層の 1 枚のタイルの大きさを、箱の写しの固有の大きさ（{@link NaturalSize}）で引く口。決め方そのもの（CSS Backgrounds 3 §3.9 と
 * CSS Images 3 §5.3）は {@link LayerSizes.Size#tile} の 1 か所にあり、SVG の要素のマスクの層も同じ所を通る（BX-323B ②）。
 *
 * <p>何が壊れていたか: 以前は固有の大きさを「幅と高さが揃うか、無いか」の 2 通りでしか持たず、寸法の無い SVG は 300×150、{@code viewBox} だけの
 * SVG は {@code viewBox} の数で描いた。比だけを持つ画像は配置領域に収め（{@code contain}）、比も無い画像は配置領域の大きさにする。</p>
 */
public final class LayerTileSize {

    private LayerTileSize() {}

    /** SVG の文書 {@code svg} の固有の大きさ（{@link SvgImage#naturalWidth} ほか）。 */
    public static NaturalSize of(SvgImage svg) {
        return new NaturalSize((float) svg.naturalWidth(), (float) svg.naturalHeight(), (float) svg.naturalRatio());
    }

    /** 大きさの指定 {@code size}・配置領域 {@code areaW × areaH}・固有の大きさ {@code n}（無ければ null。グラデーション）のタイルの {@code [幅, 高さ]}。 */
    static float[] of(LayerSizes.Size size, float areaW, float areaH, NaturalSize n) {
        return n == null
                ? size.tile(areaW, areaH, Float.NaN, Float.NaN, Float.NaN)
                : size.tile(areaW, areaH, n.width(), n.height(), n.ratio());
    }

    /** {@link LayerSizes#defaultSize} を固有の大きさ {@code n}（無ければ null）で引く。 */
    public static float[] defaultSize(float w, float h, NaturalSize n, float dw, float dh) {
        return n == null ? LayerSizes.defaultSize(w, h, Float.NaN, Float.NaN, Float.NaN, dw, dh)
                : LayerSizes.defaultSize(w, h, n.width(), n.height(), n.ratio(), dw, dh);
    }
}
