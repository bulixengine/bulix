package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.api.event.UIEvent;


public class CoreUIEvent extends CoreEvent implements UIEvent {
    private final int detail;

    public CoreUIEvent(String type, boolean bubbles, boolean cancelable, int detail) {
        super(type, bubbles, cancelable);
        this.detail = detail;
    }

    @Override
    public int getDetail() {
        return detail;
    }
}
