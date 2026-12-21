package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/**
 * 要素の content box の大きさの変化を知らせる（Resize Observer §3.2 ResizeObserver）。{@link Window#newResizeObserver} で作る。
 *
 * <p>観測を始めた後の最初のレイアウトでも 1 回知らせる（ブラウザと同じ）。知らせはレイアウトが確定した後に論理の側で呼ぶ。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ResizeObserver {

    void observe(Element target);

    void unobserve(Element target);

    void disconnect();
}
