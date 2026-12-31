package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import io.github.bulixengine.core.l1_base.raster.CanvasPixels;
import io.github.bulixengine.core.l1_base.raster.CanvasSize;

/**
 * {@code <canvas>} の画素の大きさと確定した画素（BX-323B ②・BX-366B）。大きさは {@code width}・{@code height} 属性を箱の組み立て
 * （{@code ReplacedInput}）が 1 度だけ読んだ固有の大きさ（既定 300 × 150。HTML §4.12.5）から決め、画素は要素の描く文脈を箱の組み立てが写した
 * もの（描いていなければ null で、透明）。
 *
 * @param width  画素の幅（1〜{@link CanvasSize#MAX_SIDE}）
 * @param height 画素の高さ（1〜{@link CanvasSize#MAX_SIDE}）
 * @param pixels 確定した画素（無ければ null）
 */
public record CanvasContent(int width, int height, CanvasPixels pixels) implements ItemContent {
    public CanvasContent {
        if (width < 1 || height < 1 || width > CanvasSize.MAX_SIDE || height > CanvasSize.MAX_SIDE) {
            throw new IllegalArgumentException("キャンバスの大きさが範囲の外: " + width + "x" + height);
        }
    }

    /** 画素の無い大きさだけの形。 */
    public CanvasContent(int width, int height) {
        this(width, height, null);
    }

    /** 箱の固有の大きさ {@code w × h}（CSS px）の画素の大きさ（{@link CanvasSize#of}。画素は無い）。 */
    public static CanvasContent of(float w, float h) {
        CanvasSize size = CanvasSize.of(w, h);
        return new CanvasContent(size.width(), size.height(), null);
    }

    /** 確定した画素 {@code pixels} を持つ形（大きさは画素の大きさ。無ければこのまま）。 */
    public CanvasContent with(CanvasPixels pixels) {
        return pixels == null ? this : new CanvasContent(pixels.width(), pixels.height(), pixels);
    }
}
