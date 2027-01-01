package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link io.github.bulixengine.api.dom.Window#newCustomEvent Window#newCustomEvent} の設定（DOM Standard §2.4 {@code dictionary CustomEventInit : EventInit}）。 */
@ApiStatus.AvailableSince("2.0")
public final class CustomEventInit extends EventInit {

    private @Nullable Object detail;

    public CustomEventInit() {}

    @Nullable
    public Object getDetail() {
        return detail;
    }

    public CustomEventInit setDetail(@Nullable Object detail) {
        this.detail = detail;
        return this;
    }

    @Override
    public CustomEventInit setBubbles(boolean bubbles) {
        super.setBubbles(bubbles);
        return this;
    }

    @Override
    public CustomEventInit setCancelable(boolean cancelable) {
        super.setCancelable(cancelable);
        return this;
    }

    @Override
    public CustomEventInit setComposed(boolean composed) {
        super.setComposed(composed);
        return this;
    }
}
