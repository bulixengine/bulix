package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** Simple user interface events. W3C UI Events §3 Interface UIEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface UIEvent extends Event {

    /** Returns event detail (e.g. click count for mouse click events). */
    int getDetail();
}
