package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import io.github.bulixengine.api.event.AbortController;
import io.github.bulixengine.api.event.AbortSignal;
import org.jetbrains.annotations.Nullable;

/** {@link AbortController} の実装（DOM Standard §3.1。{@code Window#newAbortController} と内部の寿命が作る）。 */
public final class DomAbortController implements AbortController {

    private final DomAbortSignal signal = new DomAbortSignal();

    @Override
    public AbortSignal getSignal() {
        return signal;
    }

    @Override
    public void abort() {
        signal.signalAbort(null);
    }

    @Override
    public void abort(@Nullable Object reason) {
        signal.signalAbort(reason);
    }
}
