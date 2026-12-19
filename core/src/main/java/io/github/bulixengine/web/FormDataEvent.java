package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/**
 * Fired at a {@code <form>} when its entry list is being constructed.
 * WHATWG HTML Standard §4.10.21.4 Interface FormDataEvent.
 */
@ApiStatus.AvailableSince("1.0")
public interface FormDataEvent extends Event {

    /** Returns the {@link FormData} object containing the form's current entry list. */
    FormData getFormData();
}
