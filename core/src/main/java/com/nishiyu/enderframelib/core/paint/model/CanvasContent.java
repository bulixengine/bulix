package com.nishiyu.enderframelib.core.paint.model;

/**
 * {@code <canvas>} の画素の大きさ（M9-3B ②）。{@code width}・{@code height} 属性を箱の組み立て（{@code ReplacedInput}）が 1 度だけ読んだ
 * 固有の大きさ（既定 300 × 150。HTML §4.12.5）から決める。ホストのキャンバス（{@code CanvasSurface#adoptSize}）がこの大きさに合わせる。
 *
 * @param width  画素の幅（1〜{@link #MAX_SIDE}）
 * @param height 画素の高さ（1〜{@link #MAX_SIDE}）
 */
public record CanvasContent(int width, int height) implements ItemContent {
    /** 既定の大きさ（HTML §4.12.5）。 */
    public static final int DEFAULT_WIDTH = 300, DEFAULT_HEIGHT = 150;
    /** 1 辺の画素の上限（超える指定は既定の大きさ。資源の予算）。 */
    public static final int MAX_SIDE = 8192;

    public CanvasContent {
        if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
            throw new IllegalArgumentException("キャンバスの大きさが範囲の外: " + width + "x" + height);
        }
    }

    /** 箱の固有の大きさ {@code w × h}（CSS px）の画素の大きさ。上限を超える辺・数でない辺は既定、0 は 1。 */
    public static CanvasContent of(float w, float h) {
        return new CanvasContent(side(w, DEFAULT_WIDTH), side(h, DEFAULT_HEIGHT));
    }

    private static int side(float v, int def) {
        if (!(v >= 0f) || v > MAX_SIDE) return def;
        return Math.max(1, (int) v);
    }
}
