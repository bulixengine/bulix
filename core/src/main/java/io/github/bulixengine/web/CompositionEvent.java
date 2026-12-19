package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** IME composition events. W3C UI Events §3 Interface CompositionEvent. */
@ApiStatus.AvailableSince("1.0")
public interface CompositionEvent extends UIEvent {

    String getData();
}
