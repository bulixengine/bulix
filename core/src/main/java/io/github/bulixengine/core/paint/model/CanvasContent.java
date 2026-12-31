package io.github.bulixengine.core.paint.model;

/**
 * {@code <canvas>} の画素の大きさと確定した画素（BX-323B ②・BX-366B）。大きさは {@code width}・{@code height} 属性を箱の組み立て
 * （{@code ReplacedInput}）が 1 度だけ読んだ固有の大きさ（既定 300 × 150。HTML §4.12.5）から決め、画素は要素の描く文脈を箱の組み立てが写した
 * もの（描いていなければ null で、透明）。
 *
 * @param width  画素の幅（1〜{@link #MAX_SIDE}）
 * @param height 画素の高さ（1〜{@link #MAX_SIDE}）
 * @param pixels 確定した画素（無ければ null）
 */
public record CanvasContent(int width, int height, CanvasPixels pixels) implements ItemContent {
    /** 既定の大きさ（HTML §4.12.5）。 */
    public static final int DEFAULT_WIDTH = 300, DEFAULT_HEIGHT = 150;
    /** 1 辺の画素の上限（超える指定は既定の大きさ。資源の予算）。 */
    public static final int MAX_SIDE = 8192;

    public CanvasContent {
        if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
            throw new IllegalArgumentException("キャンバスの大きさが範囲の外: " + width + "x" + height);
        }
    }

    /** 画素の無い大きさだけの形。 */
    public CanvasContent(int width, int height) {
        this(width, height, null);
    }

    /** 箱の固有の大きさ {@code w × h}（CSS px）の画素の大きさ（画素は無い）。上限を超える辺・数でない辺は既定、0 は 1。 */
    public static CanvasContent of(float w, float h) {
        return new CanvasContent(side(w, DEFAULT_WIDTH), side(h, DEFAULT_HEIGHT), null);
    }

    /** 確定した画素 {@code pixels} を持つ形（大きさは画素の大きさ。無ければこのまま）。 */
    public CanvasContent with(CanvasPixels pixels) {
        return pixels == null ? this : new CanvasContent(pixels.width(), pixels.height(), pixels);
    }

    private static int side(float v, int def) {
        if (!(v >= 0f) || v > MAX_SIDE) return def;
        return Math.max(1, (int) v);
    }
}
