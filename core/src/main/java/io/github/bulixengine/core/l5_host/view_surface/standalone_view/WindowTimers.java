package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import io.github.bulixengine.core.l2_document.dom.document_object.DomWindow;
import io.github.bulixengine.api.dom.FrameRequestCallback;

/**
 * 文書の Window のタイマーの口をビューの登録簿 {@link UiTimers} へつなぐ（単体の窓〈{@code StandaloneViewer}・デモ〉が文書を入れたとき）。
 * 公開の {@code View}（{@code EngineSurface}）は、論理の側から呼ばれたかを確かめる自分の口で差し替える。
 */
record WindowTimers(UiTimers timers) implements DomWindow.Host {
    @Override public int setTimeout(Runnable handler, long timeout) { return timers.setTimeout(handler, timeout); }

    @Override public void clearTimeout(int id) { timers.clearTimeout(id); }

    @Override public int setInterval(Runnable handler, long timeout) { return timers.setInterval(handler, timeout); }

    @Override public void clearInterval(int id) { timers.clearInterval(id); }

    @Override public int requestAnimationFrame(FrameRequestCallback callback) { return timers.requestAnimationFrame(callback::call); }

    @Override public void cancelAnimationFrame(int handle) { timers.cancelAnimationFrame(handle); }
}
