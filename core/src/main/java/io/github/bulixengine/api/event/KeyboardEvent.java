package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** Keyboard interactions. W3C UI Events §3 Interface KeyboardEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface KeyboardEvent extends UIEvent {

    int DOM_KEY_LOCATION_STANDARD = 0x00;
    int DOM_KEY_LOCATION_LEFT = 0x01;
    int DOM_KEY_LOCATION_RIGHT = 0x02;
    int DOM_KEY_LOCATION_NUMPAD = 0x03;

    String getKey();

    String getCode();

    int getLocation();

    boolean isCtrlKey();

    boolean isShiftKey();

    boolean isAltKey();

    boolean isMetaKey();

    boolean isRepeat();

    boolean isComposing();
}
