package io.github.bulixengine.api.observer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import java.util.List;

/**
 * Callback invoked when DOM mutations occur.
 *
 * <p>Conforms to WHATWG DOM Standard §4.3 Callback.</p>
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface MutationCallback {

    /**
     * Handles the queued DOM mutations.
     *
     * @param mutations list of mutation records
     * @param observer  the observer invoking this callback
     */
    void call(List<MutationRecord> mutations, MutationObserver observer);
}
