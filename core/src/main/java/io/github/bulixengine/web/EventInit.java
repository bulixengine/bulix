package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** {@link Window#newEvent} の設定（DOM Standard §2.2 {@code dictionary EventInit}）。 */
@ApiStatus.AvailableSince("2.0")
public sealed class EventInit permits ClipboardEventInit, CustomEventInit, DragEventInit {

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
