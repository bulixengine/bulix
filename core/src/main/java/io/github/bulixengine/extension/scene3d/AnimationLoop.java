package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 動きの繰り返し方（{@link AnimationAction#setLoop}）。 */
@ApiStatus.AvailableSince("2.0")
public enum AnimationLoop {
    /** 1 回だけ再生する。 */
    ONCE,
    /** 終わったら初めから。 */
    REPEAT,
    /** 終わったら逆向きに戻り、初めに着いたらまた進む（片道を 1 回と数える）。 */
    PING_PONG
}
