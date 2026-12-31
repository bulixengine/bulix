package io.github.bulixengine.core.l2_document.dom.element_definitions;

/**
 * ホストの場面の要素の固有の大きさ（BX-363C。拡張の {@code ElementSpec#intrinsicSize} が属性から決める。箱を作るときに 1 度だけ求め、
 * 置換要素の写し {@code ReplacedInput} に載る）。
 *
 * @param width      固有の幅（CSS px）。{@link #fillsWidth} なら最小の幅
 * @param height     固有の高さ（CSS px）
 * @param ratio      固有の縦横比（幅 / 高さ。持たなければ NaN）
 * @param fillsWidth 幅が auto なら包含ブロックの幅いっぱいに広がるか（{@link #width} より狭くしない）
 */
public record HostSize(float width, float height, float ratio, boolean fillsWidth) {
    /** 既定（幅は包含ブロックいっぱい・最小 64、高さ 120）。 */
    public static final HostSize DEFAULT = new HostSize(64, 120, Float.NaN, true);

    public HostSize {
        if (!(width >= 0) || !(height >= 0) || Float.isInfinite(width) || Float.isInfinite(height)) {
            throw new IllegalArgumentException("固有の大きさは 0 以上の有限の値: " + width + " x " + height);
        }
        if (!Float.isNaN(ratio) && !(ratio > 0 && !Float.isInfinite(ratio))) throw new IllegalArgumentException("縦横比は正の値か NaN: " + ratio);
    }
}
