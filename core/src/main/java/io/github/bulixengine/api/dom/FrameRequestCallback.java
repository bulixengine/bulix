package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/** {@link Window#requestAnimationFrame} の呼び戻し（HTML §8.11 {@code callback FrameRequestCallback}）。 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface FrameRequestCallback {

    /** @param time フレームの時刻（ビューの時計のミリ秒。{@code DOMHighResTimeStamp}） */
    void call(double time);
}
