package io.github.bulixengine.api.form;

import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.html.HTMLElement;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Fired at a {@code <form>} when it is submitted. WHATWG HTML Standard §4.10.21.5 Interface SubmitEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface SubmitEvent extends Event {

    /** Returns the submit button that was invoked to submit the form, or {@code null} if not applicable. */
    @Nullable
    HTMLElement getSubmitter();
}
