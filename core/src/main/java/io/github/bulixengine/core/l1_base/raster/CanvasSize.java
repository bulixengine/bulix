package io.github.bulixengine.core.l1_base.raster;

/** {@code <canvas>} の画素の大きさ（1〜{@link #MAX_SIDE}）。固有の大きさ（CSS px）から決める規則はここだけに書く。 */
public record CanvasSize(int width, int height) {
    /** 既定の大きさ（HTML §4.12.5）。 */
    public static final int DEFAULT_WIDTH = 300, DEFAULT_HEIGHT = 150;
    /** 1 辺の画素の上限（超える指定は既定の大きさ。資源の予算）。 */
    public static final int MAX_SIDE = 8192;

    /** 箱の固有の大きさ {@code w × h}（CSS px）の画素の大きさ。上限を超える辺・数でない辺は既定、0 は 1。 */
    public static CanvasSize of(float w, float h) {
        return new CanvasSize(side(w, DEFAULT_WIDTH), side(h, DEFAULT_HEIGHT));
    }

    private static int side(float v, int def) {
        if (!(v >= 0f) || v > MAX_SIDE) return def;
        return Math.max(1, (int) v);
    }
}
