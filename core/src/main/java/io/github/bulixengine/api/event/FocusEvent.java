package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Focus-related events (focus, blur, focusin, focusout). W3C UI Events §3 Interface FocusEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface FocusEvent extends UIEvent {

    @Nullable
    EventTarget getRelatedTarget();
}
