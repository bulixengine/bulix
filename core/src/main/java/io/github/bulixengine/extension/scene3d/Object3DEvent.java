package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.web.MouseEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 3D の物に届いたポインタのイベント。受け手の中だけで使う。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Object3DEvent {

    String getType();

    /** ポインタのある窓（{@code pointerleave} では、最後に物を映していた窓）。 */
    Viewport3D getViewport();

    /** ポインタの下でいちばん手前の物（{@code pointerenter}・{@code pointerleave} では受け手の物）。 */
    Object3D getTarget();

    /** 今呼ばれている受け手の持ち主。 */
    SceneNode getCurrentTarget();

    /** 当たった所（{@code pointerleave} では {@code null}）。 */
    @Nullable
    Intersection getIntersection();

    /** 元の DOM のイベント（{@code pointerenter}・{@code pointerleave} では {@code null}）。 */
    @Nullable
    MouseEvent getMouseEvent();

    /** 親の物・場面・窓の要素の受け手へ進ませない（同じ物のほかの受け手には届く）。 */
    void stopPropagation();

    /** 元の DOM のイベントの既定動作を止める（{@code wheel} なら文書のスクロールと窓のズーム）。 */
    void preventDefault();

    boolean isDefaultPrevented();
}
