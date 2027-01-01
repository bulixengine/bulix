package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.api.transfer.ClipboardEvent;
import io.github.bulixengine.api.transfer.ClipboardEventInit;
import io.github.bulixengine.api.transfer.DataTransfer;
import org.jetbrains.annotations.Nullable;

/** {@link ClipboardEvent} の実装（Clipboard API and events §7。BX-376）。 */
public final class CoreClipboardEvent extends CoreEvent implements ClipboardEvent {

    private final @Nullable DataTransfer clipboardData;

    public CoreClipboardEvent(String type, ClipboardEventInit init) {
        super(type, init.isBubbles(), init.isCancelable(), init.isComposed());
        this.clipboardData = init.getClipboardData();
    }

    /** 利用者の操作のイベント（{@code copy}・{@code cut}・{@code paste}）。 */
    public CoreClipboardEvent(String type, CoreDataTransfer data) {
        super(type, true, true, true);
        this.clipboardData = data;
        markTrusted(true);
    }

    @Nullable
    @Override
    public DataTransfer getClipboardData() {
        return clipboardData;
    }
}
