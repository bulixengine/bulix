package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * A controller object that allows you to abort one or more DOM requests as and when desired.
 *
 * <p>Conforms to WHATWG DOM Standard §2.8 Interface AbortController.</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AbortController {

    /** Returns the {@link AbortSignal} object associated with this controller. */
    AbortSignal getSignal();

    /** Sets this controller's signal's aborted flag to {@code true}. */
    void abort();

    /** Sets this controller's signal's aborted flag to {@code true} with a reason. */
    void abort(@Nullable Object reason);
}
