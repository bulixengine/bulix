package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Events from a pointing device. W3C UI Events §3 Interface MouseEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface MouseEvent extends UIEvent {

    /** The pointer position on the screen. Embedded views report the same value as {@link #getClientX()}. */
    double getScreenX();

    /** The pointer position on the screen. Embedded views report the same value as {@link #getClientY()}. */
    double getScreenY();

    /** The pointer position in the view's viewport, in CSS px (not relative to the target element). */
    double getClientX();

    /** The pointer position in the view's viewport, in CSS px (not relative to the target element). */
    double getClientY();

    boolean isCtrlKey();

    boolean isShiftKey();

    boolean isAltKey();

    boolean isMetaKey();

    short getButton();

    short getButtons();

    @Nullable
    EventTarget getRelatedTarget();
}
