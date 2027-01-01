package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 中断の信号（DOM Standard §3.2 AbortSignal）。{@link AbortController#getSignal()} で得る。中断すると自分へ {@code abort} イベントを送る
 * （中断した後に足したリスナーは呼ばない）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AbortSignal extends EventTarget {

    /** 中断したか（{@code aborted}）。 */
    boolean isAborted();

    /** 中断の理由（{@code reason}）。中断していなければ null。理由を渡さずに中断したら {@code AbortError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。 */
    @Nullable
    Object getReason();

    /** 中断していれば理由を投げる（{@code throwIfAborted}）。 */
    void throwIfAborted();
}
