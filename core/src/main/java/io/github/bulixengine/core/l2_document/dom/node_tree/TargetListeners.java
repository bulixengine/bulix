package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.node_tree.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * 節でない EventTarget（{@link DomWindow}・{@link DomAbortSignal}）のリスナーの表。節の {@link NodeEvents} と同じ規則（同じ種類・受け手・
 * 捕捉の組は 1 度だけ、中断済みの信号では足さない、信号の中断で外す。種類は大文字小文字を区別する）。
 */
final class TargetListeners {
    private List<EventListenerEntry> entries;

    void add(ListenerTarget owner, String type, EventListener listener, AddEventListenerOptions options) {
        if (type == null || listener == null) return;
        boolean capture = options != null && options.isCapture();
        AbortSignal signal = options != null ? options.getSignal() : null;
        if (signal != null && signal.isAborted()) return;
        if (entries == null) entries = new ArrayList<>(2);
        for (EventListenerEntry e : entries) {
            if (e.matches(type, listener, capture)) return;
        }
        entries.add(new EventListenerEntry(type, listener, capture, options != null && options.isOnce(),
                options != null && options.isPassive(), signal));
        if (signal != null) signal.addEventListener("abort", ev -> owner.removeEventListener(type, listener, EventListenerOptions.of(capture)));
    }

    void remove(String type, EventListener listener, EventListenerOptions options) {
        if (entries == null || type == null || listener == null) return;
        boolean capture = options != null && options.isCapture();
        entries.removeIf(e -> e.removeIfMatches(type, listener, capture));
    }

    List<EventListenerEntry> snapshot() {
        return entries == null || entries.isEmpty() ? List.of() : new ArrayList<>(entries);
    }

    void clear() {
        if (entries != null) for (EventListenerEntry e : entries) e.removeIfMatches(e.type(), e.listener(), e.capture());
        entries = null;
    }
}
