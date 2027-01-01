package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/** ポインターの種別（{@link PointerState#type}。DOM の {@code PointerEvent#pointerType} の {@code "mouse"}・{@code "pen"}・{@code "touch"}）。 */
@ApiStatus.AvailableSince("2.0")
public enum PointerType {
    MOUSE, PEN, TOUCH
}
