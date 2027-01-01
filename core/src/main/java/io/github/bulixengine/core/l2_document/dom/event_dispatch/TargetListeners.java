package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import java.util.concurrent.CopyOnWriteArrayList;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.api.event.AbortSignal;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.event.EventListenerOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * 1 つの的（節・{@code Window}・{@code AbortSignal}）のリスナーの表。同じ種類・受け手・捕捉の組は 1 度だけで（DOM §2.7）、中断済みの信号では足さず、
 * 信号の中断で外す。種類は大文字小文字を区別する。
 */
public final class TargetListeners {
    private List<EventListenerEntry> entries = List.of();

    public void add(ListenerTarget owner, String type, EventListener listener, AddEventListenerOptions options) {
        if (type == null || listener == null) return;
        boolean capture = options != null && options.isCapture();
        AbortSignal signal = options != null ? options.getSignal() : null;
        if (signal != null && signal.isAborted()) return;
        for (EventListenerEntry e : entries) {
            if (e.matches(type, listener, capture)) return;
        }
        if (entries.isEmpty()) entries = new CopyOnWriteArrayList<>();
        entries.add(new EventListenerEntry(type, listener, capture, options != null && options.isOnce(),
                options != null && options.isPassive(), signal));
        if (signal != null) signal.addEventListener("abort", ev -> owner.removeEventListener(type, listener, EventListenerOptions.of(capture)));
    }

    public void remove(String type, EventListener listener, EventListenerOptions options) {
        if (entries.isEmpty() || type == null || listener == null) return;
        boolean capture = options != null && options.isCapture();
        entries.removeIf(e -> e.removeIfMatches(type, listener, capture));
    }

    /** 種類 {@code type} のリスナーがあるか（空の表では確保しない。毎フレーム、{@code Window} の表にも聞く）。 */
    public boolean has(String type) {
        if (entries.isEmpty()) return false;
        for (EventListenerEntry e : entries) if (e.type().equals(type)) return true;
        return false;
    }

    public List<EventListenerEntry> snapshot() {
        return entries.isEmpty() ? List.of() : new ArrayList<>(entries);
    }

    void clear() {
        for (EventListenerEntry e : entries) e.removeIfMatches(e.type(), e.listener(), e.capture());
        entries = List.of();
    }
}
