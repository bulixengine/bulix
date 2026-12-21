package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** {@link ResizeObserver} の通知 1 件（Resize Observer §3.3 ResizeObserverEntry）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ResizeObserverEntry {

    Element getTarget();

    /** content box（padding box の左上が原点）。 */
    DOMRect getContentRect();
}
