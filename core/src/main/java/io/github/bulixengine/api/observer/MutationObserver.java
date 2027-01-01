package io.github.bulixengine.api.observer;

import io.github.bulixengine.api.dom.Node;
import org.jetbrains.annotations.ApiStatus;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Provides the ability to watch for changes being made to the DOM tree.
 *
 * <p>Conforms to WHATWG DOM Standard §4.3 MutationObserver. {@link io.github.bulixengine.api.dom.Window#newMutationObserver Window#newMutationObserver} で作る。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface MutationObserver {

    /**
     * Configures the MutationObserver to begin receiving notifications through its callback when DOM changes occur.
     */
    void observe(Node target, MutationObserverInit options);

    /**
     * Configures the MutationObserver with default options (childList + subtree).
     */
    default void observe(Node target) {
        observe(target, MutationObserverInit.builder().childList(true).subtree(true).build());
    }

    /**
     * Stops the MutationObserver instance from receiving further notifications until and unless observe() is called again.
     */
    void disconnect();

    /**
     * Empties the MutationObserver instance's record queue and returns what was in there.
     */
    List<MutationRecord> takeRecords();
}
