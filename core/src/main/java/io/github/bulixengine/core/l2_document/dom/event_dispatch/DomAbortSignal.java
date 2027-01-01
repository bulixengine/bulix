package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.api.event.AbortSignal;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.event.EventListenerOptions;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * {@link AbortSignal} の実装（DOM Standard §3.2）。中断は 1 度だけで、{@code abort} イベントを自分だけを経路にして配る（泡立たない）。
 * 中断した後に足したリスナーは呼ばない（標準どおり。購読の口は先に {@link #isAborted()} を見る）。
 */
public final class DomAbortSignal implements AbortSignal, ListenerTarget {

    private boolean aborted;
    private @Nullable Object reason;
    private final TargetListeners listeners = new TargetListeners();

    @Override
    public boolean isAborted() {
        return aborted;
    }

    @Nullable
    @Override
    public Object getReason() {
        return reason;
    }

    @Override
    public void throwIfAborted() {
        if (!aborted) return;
        if (reason instanceof RuntimeException re) throw re;
        throw new DOMException(String.valueOf(reason), "AbortError", DOMException.ABORT_ERR);
    }

    @Override
    public void addEventListener(String type, EventListener listener, AddEventListenerOptions options) {
        listeners.add(this, type, listener, options);
    }

    @Override
    public void removeEventListener(String type, EventListener listener, EventListenerOptions options) {
        listeners.remove(type, listener, options);
    }

    @Override
    public boolean dispatchEvent(Event event) {
        if (event == null) return false;
        CoreEvent.sentByPage(event);
        EventDispatcher.propagate(this, event, false, null);
        return !event.isDefaultPrevented();
    }

    @Override
    public List<EventListenerEntry> getEventListenersSnapshot() {
        return listeners.snapshot();
    }

    /** 中断する（{@code AbortController#abort}）。2 度目からは何もしない。{@code reason} が null なら {@code AbortError} の DOMException。 */
    void signalAbort(@Nullable Object abortReason) {
        if (aborted) return;
        aborted = true;
        reason = abortReason != null ? abortReason : new DOMException("The operation was aborted.", "AbortError", DOMException.ABORT_ERR);
        CoreEvent event = CoreEvent.trusted("abort", false, false);
        EventDispatcher.propagate(this, event, false, null);
        listeners.clear(); // 中断は 1 度だけ: 受け手（購読を外す口など）を持ち続けない
    }
}
