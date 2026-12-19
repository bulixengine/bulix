package io.github.bulixengine.host;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フレームの当たり判定の答え（PUBLIC_API_DESIGN の M6f-4。{@link FrameSnapshot#hitTest}・{@link FrameSnapshot#localCoords}・
 * {@link FrameSnapshot#scrollContainersAt}）。
 *
 * @param element 当たった要素（文字に当たれば文字を持つ要素、疑似要素に当たれば持ち主の要素。DOM の事象の対象と同じ）
 * @param localX  要素の枠の箱（border-box）の左上を原点にした、要素と祖先の変形を戻した後の点の X（CSS px）
 * @param localY  同じく Y（CSS px）
 */
@ApiStatus.AvailableSince("1.0")
public record HitResult(ElementHandle element, double localX, double localY) {
    public HitResult {
        Objects.requireNonNull(element, "element");
    }
}
