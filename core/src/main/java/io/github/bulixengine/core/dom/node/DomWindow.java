package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.core.dom.node.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.web.AbortController;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.CSSStyleSheet;
import io.github.bulixengine.web.CustomEvent;
import io.github.bulixengine.web.CustomEventInit;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventInit;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import io.github.bulixengine.web.FrameRequestCallback;
import io.github.bulixengine.web.IntersectionObserver;
import io.github.bulixengine.web.IntersectionObserverCallback;
import io.github.bulixengine.web.IntersectionObserverInit;
import io.github.bulixengine.web.MediaQueryList;
import io.github.bulixengine.web.MutationCallback;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.ResizeObserver;
import io.github.bulixengine.web.ResizeObserverCallback;
import io.github.bulixengine.web.Window;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * 文書 1 つの {@link Window}（M6f-3A）。文書が 1 つ持ち（{@link HtmlDocument#window}）、節へ送ったイベントは文書の後にここへ伝わる。
 * タイマーと {@code requestAnimationFrame} はビューが差し込む {@link Host} が持ち、文書をビューに読み込んでいない間（{@link Host} が無い）は
 * {@link IllegalStateException}。寸法・スクロール・算出スタイルは文書のレイアウトの問い合わせ（{@link HtmlDocument#layoutQuery}）を読む。
 */
public final class DomWindow implements Window, ListenerTarget {

    /** ビューが差し込むタイマーの口（論理の側の確認もここで行う）。 */
    public interface Host {
        int setTimeout(Runnable handler, long timeout);

        void clearTimeout(int id);

        int setInterval(Runnable handler, long timeout);

        void clearInterval(int id);

        int requestAnimationFrame(FrameRequestCallback callback);

        void cancelAnimationFrame(int handle);
    }

    private final HtmlDocument document;
    private final TargetListeners listeners = new TargetListeners();
    private volatile @Nullable Host host;

    DomWindow(HtmlDocument document) {
        this.document = document;
    }

    /** 内部の文書。 */
    public HtmlDocument document() {
        return document;
    }

    /** ビューがタイマーの口を差し込む（{@code null} で外す: 文書を替えた・閉じた）。 */
    public void attach(@Nullable Host host) {
        this.host = host;
    }

    /** 文書を替える・ビューを閉じるときの {@code pagehide}（HTML §7.4.2.2。泡立たない）。タイマーの口も外す。 */
    public void firePageHide() {
        host = null;
        CoreEvent event = new CoreEvent("pagehide", false, false);
        event.markTrusted(false);
        EventDispatcher.dispatchTo(this, event);
    }

    private Host host(String what) {
        Host h = host;
        if (h == null) throw new IllegalStateException(what + " は文書をビューに読み込んでいる間だけ使える");
        return h;
    }

    @Override
    public Document getDocument() {
        return document;
    }

    // ---- EventTarget ----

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
        return EventDispatcher.dispatchTo(this, Objects.requireNonNull(event, "event"));
    }

    @Override
    public List<EventListenerEntry> getEventListenersSnapshot() {
        return listeners.snapshot();
    }

    // ---- タイマー ----

    @Override public int setTimeout(Runnable handler, long timeout) { return host("setTimeout").setTimeout(Objects.requireNonNull(handler, "handler"), Math.max(0, timeout)); }

    @Override public void clearTimeout(int id) { host("clearTimeout").clearTimeout(id); }

    @Override public int setInterval(Runnable handler, long timeout) { return host("setInterval").setInterval(Objects.requireNonNull(handler, "handler"), Math.max(0, timeout)); }

    @Override public void clearInterval(int id) { host("clearInterval").clearInterval(id); }

    @Override
    public int requestAnimationFrame(FrameRequestCallback callback) {
        return host("requestAnimationFrame").requestAnimationFrame(Objects.requireNonNull(callback, "callback"));
    }

    @Override public void cancelAnimationFrame(int handle) { host("cancelAnimationFrame").cancelAnimationFrame(handle); }

    // ---- CSSOM View ----

    @Override
    public int getInnerWidth() {
        LayoutQuery q = document.layoutQuery();
        return q != null ? q.viewportWidth() : 0;
    }

    @Override
    public int getInnerHeight() {
        LayoutQuery q = document.layoutQuery();
        return q != null ? q.viewportHeight() : 0;
    }

    @Override
    public double getDevicePixelRatio() {
        LayoutQuery q = document.layoutQuery();
        return q != null ? q.devicePixelRatio() : 1;
    }

    @Override
    public double getScrollX() {
        LayoutQuery q = document.layoutQuery();
        return q != null ? q.scrollLeft(document) : 0;
    }

    @Override
    public double getScrollY() {
        LayoutQuery q = document.layoutQuery();
        return q != null ? q.scrollTop(document) : 0;
    }

    @Override
    public void scrollTo(double x, double y) {
        if (document.getScrollingElement() instanceof HtmlElement root) root.scrollTo((float) x, (float) y); // ビューポートの箱の口（M8-23）
    }

    @Override
    public void scrollBy(double x, double y) {
        scrollTo(getScrollX() + x, getScrollY() + y);
    }

    @Override
    public MediaQueryList matchMedia(String query) {
        String text = query == null ? "" : query;
        return new MediaQueryList() {
            @Override public String getMedia() { return text; }

            @Override
            public boolean isMatches() {
                LayoutQuery q = document.layoutQuery();
                return q != null && q.matchMedia(text);
            }
        };
    }

    @Override
    public CSSStyleDeclaration getComputedStyle(Element element) {
        return document.computedStyle(Objects.requireNonNull(element, "element"));
    }

    // ---- コンストラクタ ----

    @Override
    public Event newEvent(String type) {
        return newEvent(type, new EventInit());
    }

    @Override
    public Event newEvent(String type, EventInit init) {
        Objects.requireNonNull(type, "type");
        EventInit i = init != null ? init : new EventInit();
        return new CoreEvent(type, i.isBubbles(), i.isCancelable(), i.isComposed());
    }

    @Override
    public CustomEvent newCustomEvent(String type) {
        return newCustomEvent(type, new CustomEventInit());
    }

    @Override
    public CustomEvent newCustomEvent(String type, CustomEventInit init) {
        Objects.requireNonNull(type, "type");
        CustomEventInit i = init != null ? init : new CustomEventInit();
        return new CoreEvent.CoreCustomEvent(type, i.isBubbles(), i.isCancelable(), i.isComposed(), i.getDetail());
    }

    @Override
    public AbortController newAbortController() {
        return new DomAbortController();
    }

    @Override
    public MutationObserver newMutationObserver(MutationCallback callback) {
        return new MutationObserverManager.HtmlMutationObserver(callback);
    }

    @Override
    public ResizeObserver newResizeObserver(ResizeObserverCallback callback) {
        return new DomResizeObserver(callback);
    }

    @Override
    public IntersectionObserver newIntersectionObserver(IntersectionObserverCallback callback) {
        return newIntersectionObserver(callback, new IntersectionObserverInit());
    }

    @Override
    public IntersectionObserver newIntersectionObserver(IntersectionObserverCallback callback, IntersectionObserverInit options) {
        return new DomIntersectionObserver(callback, options != null ? options : new IntersectionObserverInit());
    }

    @Override
    public CSSStyleSheet newCSSStyleSheet() {
        return new DomStyleSheet(document);
    }
}
