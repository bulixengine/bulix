package io.github.bulixengine.api.observer;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** {@link IntersectionObserver} の呼び戻し（Intersection Observer §3.1 {@code callback IntersectionObserverCallback}）。 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface IntersectionObserverCallback {

    void call(List<IntersectionObserverEntry> entries, IntersectionObserver observer);
}
