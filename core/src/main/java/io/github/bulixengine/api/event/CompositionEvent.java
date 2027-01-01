package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** IME composition events. W3C UI Events §3 Interface CompositionEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CompositionEvent extends UIEvent {

    String getData();
}
