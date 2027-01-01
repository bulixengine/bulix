package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Events initialized by an application for any purpose. WHATWG DOM Standard §2.4 Interface CustomEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CustomEvent extends Event {

    @Nullable
    Object getDetail();
}
