package io.github.bulixengine.api.event;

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

    /**
     * The pointer motion since the previous {@code mousemove} (or {@code pointermove}) event, in CSS px; 0 for other event types.
     * W3C Pointer Lock 2.0. While the pointer is captured ({@link io.github.bulixengine.api.dom.Element#requestPointerLock() Element#requestPointerLock()}) this is the only motion, because the
     * position does not change.
     */
    @ApiStatus.AvailableSince("2.0")
    double getMovementX();

    /** See {@link #getMovementX()}. */
    @ApiStatus.AvailableSince("2.0")
    double getMovementY();

    boolean isCtrlKey();

    boolean isShiftKey();

    boolean isAltKey();

    boolean isMetaKey();

    short getButton();

    short getButtons();

    @Nullable
    EventTarget getRelatedTarget();
}
