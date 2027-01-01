package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.api.event.EventTarget;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.DragEventInit;
import org.jetbrains.annotations.Nullable;

/**
 * {@link DragEvent} の実装（HTML §6.11.3・§6.11.5。BX-361F）。
 */
public final class CoreDragEvent extends CoreEvent.CoreMouseEvent implements DragEvent {

    private final @Nullable DataTransfer dataTransfer;

    public CoreDragEvent(String type, DragEventInit init) {
        this(type,
                init.isBubbles(),
                init.isCancelable(),
                init.getScreenX(),
                init.getScreenY(),
                init.getClientX(),
                init.getClientY(),
                init.isCtrlKey(),
                init.isShiftKey(),
                init.isAltKey(),
                init.isMetaKey(),
                init.getButton(),
                init.getButtons(),
                init.getRelatedTarget(),
                init.getDataTransfer());
    }

    private CoreDragEvent(String type, boolean bubbles, boolean cancelable,
                          double screenX, double screenY, double clientX, double clientY,
                          boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                          short button, short buttons, @Nullable EventTarget relatedTarget,
                          @Nullable DataTransfer dataTransfer) {
        super(type, bubbles, cancelable, 0, screenX, screenY, clientX, clientY,
                ctrlKey, shiftKey, altKey, metaKey, button, buttons, relatedTarget);
        this.dataTransfer = dataTransfer;
    }

    @Nullable
    @Override
    public DataTransfer getDataTransfer() {
        return dataTransfer;
    }

    /** HTML §6.11.5 の信頼済み DnD イベントを生成する（全種別 bubbles、{@code dragleave}/{@code dragend} 以外は cancelable）。 */
    public static CoreDragEvent trusted(String type, double clientX, double clientY, int button, int buttons,
                                        boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                                        @Nullable EventTarget relatedTarget, CoreDataTransfer dataTransfer) {
        boolean cancelable = !"dragleave".equals(type) && !"dragend".equals(type);
        CoreDragEvent ev = new CoreDragEvent(type, true, cancelable,
                clientX, clientY, clientX, clientY,
                ctrlKey, shiftKey, altKey, metaKey,
                (short) button, (short) buttons, relatedTarget, dataTransfer);
        ev.markTrusted(true);
        return ev;
    }
}
