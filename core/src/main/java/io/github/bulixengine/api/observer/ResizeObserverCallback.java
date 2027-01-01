package io.github.bulixengine.api.observer;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** {@link ResizeObserver} の呼び戻し（Resize Observer §3.1 {@code callback ResizeObserverCallback}）。 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface ResizeObserverCallback {

    void call(List<ResizeObserverEntry> entries, ResizeObserver observer);
}
