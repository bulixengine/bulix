package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** Mouse wheel or similar device events. W3C UI Events §3 Interface WheelEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface WheelEvent extends MouseEvent {

    int DOM_DELTA_PIXEL = 0x00;
    int DOM_DELTA_LINE = 0x01;
    int DOM_DELTA_PAGE = 0x02;

    double getDeltaX();

    double getDeltaY();

    double getDeltaZ();

    int getDeltaMode();
}
