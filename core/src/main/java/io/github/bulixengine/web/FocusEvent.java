package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Focus-related events (focus, blur, focusin, focusout). W3C UI Events §3 Interface FocusEvent. */
@ApiStatus.AvailableSince("1.0")
public interface FocusEvent extends UIEvent {

    @Nullable
    EventTarget getRelatedTarget();
}
