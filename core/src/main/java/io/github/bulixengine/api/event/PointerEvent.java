package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** Synthetic pointer events. W3C Pointer Events Level 3 §5 Interface PointerEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface PointerEvent extends MouseEvent {

    int getPointerId();

    double getWidth();

    double getHeight();

    float getPressure();

    String getPointerType();

    boolean isPrimary();
}
