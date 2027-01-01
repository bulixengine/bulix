package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/**
 * Options that may be supplied to {@code removeEventListener} and related methods.
 *
 * <p>Conforms to WHATWG DOM Standard §2.7 Dictionary EventListenerOptions.</p>
 */
@ApiStatus.AvailableSince("2.0")
public sealed class EventListenerOptions permits AddEventListenerOptions {

    private final boolean capture;

    public EventListenerOptions(boolean capture) {
        this.capture = capture;
    }

    public static EventListenerOptions of(boolean capture) {
        return new EventListenerOptions(capture);
    }

    /**
     * Returns whether the listener will be dispatched in the capture phase.
     */
    public boolean isCapture() {
        return capture;
    }
}
