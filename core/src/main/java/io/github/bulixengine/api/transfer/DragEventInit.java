package io.github.bulixengine.api.transfer;

import io.github.bulixengine.api.event.EventInit;
import io.github.bulixengine.api.event.EventTarget;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link io.github.bulixengine.api.dom.Window#newDragEvent Window#newDragEvent} の設定（HTML §6.11.3 {@code dictionary DragEventInit}。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
public final class DragEventInit extends EventInit {

    private @Nullable DataTransfer dataTransfer;
    private double screenX;
    private double screenY;
    private double clientX;
    private double clientY;
    private boolean ctrlKey;
    private boolean shiftKey;
    private boolean altKey;
    private boolean metaKey;
    private short button;
    private short buttons;
    private @Nullable EventTarget relatedTarget;

    public DragEventInit() {}

    @Override
    public DragEventInit setBubbles(boolean bubbles) {
        super.setBubbles(bubbles);
        return this;
    }

    @Override
    public DragEventInit setCancelable(boolean cancelable) {
        super.setCancelable(cancelable);
        return this;
    }

    @Override
    public DragEventInit setComposed(boolean composed) {
        super.setComposed(composed);
        return this;
    }

    @Nullable
    public DataTransfer getDataTransfer() {
        return dataTransfer;
    }

    public DragEventInit setDataTransfer(@Nullable DataTransfer dataTransfer) {
        this.dataTransfer = dataTransfer;
        return this;
    }

    public double getScreenX() { return screenX; }

    public DragEventInit setScreenX(double screenX) {
        this.screenX = screenX;
        return this;
    }

    public double getScreenY() { return screenY; }

    public DragEventInit setScreenY(double screenY) {
        this.screenY = screenY;
        return this;
    }

    public double getClientX() { return clientX; }

    public DragEventInit setClientX(double clientX) {
        this.clientX = clientX;
        return this;
    }

    public double getClientY() { return clientY; }

    public DragEventInit setClientY(double clientY) {
        this.clientY = clientY;
        return this;
    }

    public boolean isCtrlKey() { return ctrlKey; }

    public DragEventInit setCtrlKey(boolean ctrlKey) {
        this.ctrlKey = ctrlKey;
        return this;
    }

    public boolean isShiftKey() { return shiftKey; }

    public DragEventInit setShiftKey(boolean shiftKey) {
        this.shiftKey = shiftKey;
        return this;
    }

    public boolean isAltKey() { return altKey; }

    public DragEventInit setAltKey(boolean altKey) {
        this.altKey = altKey;
        return this;
    }

    public boolean isMetaKey() { return metaKey; }

    public DragEventInit setMetaKey(boolean metaKey) {
        this.metaKey = metaKey;
        return this;
    }

    public short getButton() { return button; }

    public DragEventInit setButton(short button) {
        this.button = button;
        return this;
    }

    public short getButtons() { return buttons; }

    public DragEventInit setButtons(short buttons) {
        this.buttons = buttons;
        return this;
    }

    @Nullable
    public EventTarget getRelatedTarget() { return relatedTarget; }

    public DragEventInit setRelatedTarget(@Nullable EventTarget relatedTarget) {
        this.relatedTarget = relatedTarget;
        return this;
    }
}
