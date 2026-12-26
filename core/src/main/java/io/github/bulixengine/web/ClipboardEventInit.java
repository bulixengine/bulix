package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link Window#newClipboardEvent} の設定（Clipboard API and events §7 {@code dictionary ClipboardEventInit}。M6f-12）。 */
@ApiStatus.AvailableSince("2.0")
public final class ClipboardEventInit extends EventInit {

    private @Nullable DataTransfer clipboardData;

    public ClipboardEventInit() {}

    @Override
    public ClipboardEventInit setBubbles(boolean bubbles) {
        super.setBubbles(bubbles);
        return this;
    }

    @Override
    public ClipboardEventInit setCancelable(boolean cancelable) {
        super.setCancelable(cancelable);
        return this;
    }

    @Override
    public ClipboardEventInit setComposed(boolean composed) {
        super.setComposed(composed);
        return this;
    }

    @Nullable
    public DataTransfer getClipboardData() {
        return clipboardData;
    }

    public ClipboardEventInit setClipboardData(@Nullable DataTransfer clipboardData) {
        this.clipboardData = clipboardData;
        return this;
    }
}
