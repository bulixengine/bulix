package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Edits to editable content (beforeinput, input). W3C Input Events Level 2 §2 Interface InputEvent. */
@ApiStatus.AvailableSince("1.0")
public interface InputEvent extends UIEvent {

    @Nullable
    String getData();

    boolean isComposing();

    String getInputType();
}
