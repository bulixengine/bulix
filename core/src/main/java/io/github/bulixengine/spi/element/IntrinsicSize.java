package io.github.bulixengine.spi.element;

import org.jetbrains.annotations.ApiStatus;

/**
 * 独自の置換要素の固有の大きさ（{@link IntrinsicSizer} が返す）。最終の大きさ・flex や grid への参加・折り返しはエンジンが CSS で決める
 * （{@code width}・{@code height}・{@code aspect-ratio}・{@code object-fit} は {@code <canvas>} と同じに効く）。
 *
 * @param width               固有の幅（CSS px。0 以上の有限の値）。{@link #fillsAvailableWidth} なら最小の幅
 * @param height              固有の高さ（CSS px。0 以上の有限の値）
 * @param aspectRatio         固有の縦横比（幅 / 高さ。持たなければ {@link Float#NaN}）
 * @param fillsAvailableWidth 幅が {@code auto} なら包含ブロックの幅いっぱいに広がるか（{@link #width} より狭くしない）
 */
@ApiStatus.AvailableSince("2.0")
public record IntrinsicSize(float width, float height, float aspectRatio, boolean fillsAvailableWidth) {

    public IntrinsicSize {
        if (!(width >= 0) || !(height >= 0) || Float.isInfinite(width) || Float.isInfinite(height)) {
            throw new IllegalArgumentException("固有の大きさは 0 以上の有限の値: " + width + " x " + height);
        }
        if (!Float.isNaN(aspectRatio) && !(aspectRatio > 0 && !Float.isInfinite(aspectRatio))) {
            throw new IllegalArgumentException("縦横比は正の有限の値か NaN: " + aspectRatio);
        }
    }

    /** 幅 {@code width}・高さ {@code height}（比はその比。どちらかが 0 なら比を持たない）。 */
    public static IntrinsicSize of(float width, float height) {
        return new IntrinsicSize(width, height, width > 0 && height > 0 ? width / height : Float.NaN, false);
    }

    /** 幅は包含ブロックいっぱい（{@code minWidth} より狭くしない）、高さ {@code height}、比は持たない。 */
    public static IntrinsicSize fillingWidth(float minWidth, float height) {
        return new IntrinsicSize(minWidth, height, Float.NaN, true);
    }
}
