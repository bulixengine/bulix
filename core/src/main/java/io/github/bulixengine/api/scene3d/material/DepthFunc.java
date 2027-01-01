package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 描く画素の奥行きと、先に描いた物の奥行きの比べ方（{@link Material#setDepthFunc}。成り立つ画素だけを描く）。 */
@ApiStatus.AvailableSince("2.0")
public enum DepthFunc {
    /** 描かない。 */
    NEVER,
    /** 比べずに描く（壁の向こうの物も見える）。 */
    ALWAYS,
    /** より手前。 */
    LESS,
    /** 手前か同じ（初めの値）。 */
    LESS_EQUAL,
    /** 同じ（同じ形に別の材質を重ねる）。 */
    EQUAL,
    /** 奥か同じ。 */
    GREATER_EQUAL,
    /** より奥（隠れた所だけに描く）。 */
    GREATER,
    /** 同じでない。 */
    NOT_EQUAL
}
