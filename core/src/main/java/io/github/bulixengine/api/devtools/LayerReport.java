package io.github.bulixengine.api.devtools;

import io.github.bulixengine.api.dom.DOMRect;
import org.jetbrains.annotations.ApiStatus;

/**
 * 要素の描く層（最後に確定したフレームのシーンから）。
 *
 * @param stacking         描く順の種類
 * @param zIndex           {@code z-index}（{@code auto} は 0）
 * @param transformed      要素自身に変形があるか
 * @param transformedBounds    変形と祖先の変形を掛けた後の箱の外接矩形（ビューの座標。{@code FrameSnapshot#bounds} と同じ値）
 * @param clipsDescendants 子孫を切り抜くか（{@code overflow} が {@code visible} でない・{@code contain: paint} ほか）
 * @param clipPath         {@code clip-path} の形を持つか
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record LayerReport(Stacking stacking, int zIndex, boolean transformed, DOMRect transformedBounds, boolean clipsDescendants,
        boolean clipPath) {

    /** 描く順の種類（CSS 2 付録 E の層）。{@link #STACKING} と {@link #ROOT} は重ね合わせの文脈を作る。 */
    public enum Stacking { ROOT, BLOCK, INLINE, FLOAT, ATOMIC, POSITIONED, STACKING }

    /** 重ね合わせの文脈を作るか。 */
    public boolean stackingContext() {
        return stacking == Stacking.ROOT || stacking == Stacking.STACKING;
    }
}
