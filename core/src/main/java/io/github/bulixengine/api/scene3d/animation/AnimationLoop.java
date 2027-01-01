package io.github.bulixengine.api.scene3d.animation;

import org.jetbrains.annotations.ApiStatus;

/** 動きの繰り返し方（{@link io.github.bulixengine.api.scene3d.AnimationAction#setLoop AnimationAction#setLoop}）。 */
@ApiStatus.AvailableSince("2.0")
public enum AnimationLoop {
    /** 1 回だけ再生する。 */
    ONCE,
    /** 終わったら初めから。 */
    REPEAT,
    /** 終わったら逆向きに戻り、初めに着いたらまた進む（片道を 1 回と数える）。 */
    PING_PONG
}
