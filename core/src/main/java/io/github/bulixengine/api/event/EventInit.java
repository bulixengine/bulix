package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** {@link io.github.bulixengine.api.dom.Window#newEvent Window#newEvent} の設定（DOM Standard §2.2 {@code dictionary EventInit}）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public class EventInit {

    private boolean bubbles;
    private boolean cancelable;
    private boolean composed;

    public EventInit() {}

    public boolean isBubbles() {
        return bubbles;
    }

    public EventInit setBubbles(boolean bubbles) {
        this.bubbles = bubbles;
        return this;
    }

    public boolean isCancelable() {
        return cancelable;
    }

    public EventInit setCancelable(boolean cancelable) {
        this.cancelable = cancelable;
        return this;
    }

    public boolean isComposed() {
        return composed;
    }

    public EventInit setComposed(boolean composed) {
        this.composed = composed;
        return this;
    }
}
