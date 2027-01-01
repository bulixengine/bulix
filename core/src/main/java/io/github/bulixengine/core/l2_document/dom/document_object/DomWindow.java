package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.DomAbortController;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.ListenerTarget;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.Microtasks;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.TargetListeners;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreClipboardEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDataTransfer;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDragEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.core.l2_document.dom.dom_types.CoreBlob;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.PointerLock;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.tree_observers.DomIntersectionObserver;
import io.github.bulixengine.core.l2_document.dom.tree_observers.DomResizeObserver;
import io.github.bulixengine.core.l2_document.dom.tree_observers.HtmlMutationObserver;
import io.github.bulixengine.api.event.AbortController;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.transfer.Blob;
import io.github.bulixengine.api.transfer.BlobPropertyBag;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.transfer.ClipboardEvent;
import io.github.bulixengine.api.transfer.ClipboardEventInit;
import io.github.bulixengine.api.event.CustomEvent;
import io.github.bulixengine.api.event.CustomEventInit;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.DragEventInit;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventInit;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.event.EventListenerOptions;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.IntersectionObserverCallback;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import io.github.bulixengine.api.cssom.MediaQueryList;
import io.github.bulixengine.api.observer.MutationCallback;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.api.observer.ResizeObserverCallback;
import io.github.bulixengine.api.dom.Window;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * 文書 1 つの {@link Window}（BX-361A）。文書が 1 つ持ち（{@link HtmlDocument#window}）、節へ送ったイベントは文書の後にここへ伝わる。
 * タイマーと {@code requestAnimationFrame} はビューが差し込む {@link Host} が持ち、文書をビューに読み込んでいない間（{@link Host} が無い）は
 * {@code IllegalStateException}。寸法・スクロール・算出スタイルは文書のレイアウトの問い合わせ（{@link HtmlDocument#layoutQuery}）を読む。
 *
 * <p>マイクロタスクの列（{@link Microtasks}。BX-361B）もここが持つ。エンジンが利用者のコールバックを呼ぶ口は {@link #runCallback} を
 * 通り、外側に利用者のコードが無くなったところで checkpoint を行う。タイマー・rAF のコールバックはここで包んでからホストへ渡す。</p>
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
    /** ポインタの捕捉（入力の振り分けと、ホストへ渡す入力の写しが読む。BX-213J）。 */
    public final PointerLock pointerLock;
    private final TargetListeners listeners = new TargetListeners();
    private final Microtasks microtasks;
    /** 作った {@code MutationObserver} の数（知らせる順）。 */
    private int mutationObservers;
    private volatile @Nullable Host host;
    private volatile UserErrors errors = UserErrors.LOG;

    DomWindow(HtmlDocument document) {
        this.document = document;
        this.pointerLock = new PointerLock(document);
        this.microtasks = new Microtasks(this::errors);
    }

    Microtasks microtasks() {
        return microtasks;
    }

    /**
     * 利用者のコールバック（イベントのリスナー・タイマー・rAF・観測者・ホストが入れた仕事）を呼び、外側に利用者のコードが無くなったら
     * マイクロタスクの checkpoint を行う（HTML §8.1.4.4 clean up after running script）。例外は checkpoint の後で呼び手へ投げ直す。
     */
    public void runCallback(Runnable callback) {
        microtasks.runCallback(callback);
    }

    /** コールバックの外で入れたマイクロタスク（ホストのスレッドが直に変えた DOM の通知など）を動かす（フレームの初め。HTML §8.1.7.3）。 */
    public void performMicrotaskCheckpoint() {
        microtasks.checkpoint();
    }

    /** スクリプトの実行系とマイクロタスクの列を分け合う（{@code null} で外す。{@link Microtasks.ScriptJobs}）。 */
    public void scriptJobs(@Nullable Microtasks.ScriptJobs jobs) {
        microtasks.scriptJobs(jobs);
    }

    /** まだ動かしていないマイクロタスクがあるか（ホストの起床の条件）。 */
    public boolean hasPendingMicrotasks() {
        return microtasks.hasPending();
    }

    /** この文書の利用者のコードの例外の受け口（ビューに付くまではログ。文書を外した後も {@code pagehide} のリスナーのために残す）。 */
    public UserErrors errors() {
        return errors;
    }

    public void errors(UserErrors errors) {
        this.errors = java.util.Objects.requireNonNull(errors, "errors");
    }

    /** 内部の文書。 */
    public HtmlDocument document() {
        return document;
    }

    /** ビューがタイマーの口を差し込む（{@code null} で外す: 文書を替えた・閉じた）。 */
    public void attach(@Nullable Host host) {
        this.host = host;
    }

    /** 文書を替える・ビューを閉じるときの {@code pagehide}（HTML §7.4.2.2。泡立たない）と、続く {@code visibilitychange}。タイマーの口も外す。 */
    public void firePageHide() {
        host = null;
        fire(CoreEvent.trusted("pagehide", false, false));
        document.leave();
        microtasks.clear(); // 閉じた文書のマイクロタスクは動かさない（リスナーの分は、その終わりの checkpoint で動いた）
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
        CoreEvent.sentByPage(Objects.requireNonNull(event, "event"));
        fire(event);
        return !event.isDefaultPrevented();
    }

    /** エンジンが Window へ送る（{@code load}・{@code pagehide}）。 */
    public void fire(Event event) { EventDispatcher.propagate(this, event, false, document); }

    /** 種類 {@code type} の受け手が Window にあるか。 */
    boolean listens(String type) { return listeners.has(type); }

    @Override
    public List<EventListenerEntry> getEventListenersSnapshot() {
        return listeners.snapshot();
    }

    // ---- タイマー ----

    @Override public int setTimeout(Runnable handler, long timeout) { return host("setTimeout").setTimeout(asTask(handler), Math.max(0, timeout)); }

    @Override public void clearTimeout(int id) { host("clearTimeout").clearTimeout(id); }

    @Override public int setInterval(Runnable handler, long timeout) { return host("setInterval").setInterval(asTask(handler), Math.max(0, timeout)); }

    /** タイマーのコールバックを 1 つのタスクにする（終わりに checkpoint。HTML §8.6 のタイマーはタスクを入れる）。 */
    private Runnable asTask(Runnable handler) {
        Objects.requireNonNull(handler, "handler");
        return () -> microtasks.runCallback(handler);
    }

    @Override public void clearInterval(int id) { host("clearInterval").clearInterval(id); }

    @Override
    public int requestAnimationFrame(FrameRequestCallback callback) {
        Objects.requireNonNull(callback, "callback");
        return host("requestAnimationFrame").requestAnimationFrame(t -> microtasks.runCallback(() -> callback.call(t))); // コールバックごとに checkpoint（HTML §8.10）
    }

    @Override public void cancelAnimationFrame(int handle) { host("cancelAnimationFrame").cancelAnimationFrame(handle); }

    @Override
    public void queueMicrotask(Runnable callback) {
        microtasks.queue(Objects.requireNonNull(callback, "callback"));
    }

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
        if (document.getScrollingElement() instanceof HtmlElement root) root.scrollTo((float) x, (float) y); // ビューポートの箱の口（BX-356）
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
        return new LiveComputedStyle(document, Objects.requireNonNull(element, "element")); // 生きた宣言（CSSOM §9）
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
        return new HtmlMutationObserver(callback, mutationObservers++);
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

    @Override
    public DataTransfer newDataTransfer() {
        return new CoreDataTransfer(this::queueMicrotask);
    }

    @Override
    public DragEvent newDragEvent(String type) {
        return newDragEvent(type, new DragEventInit());
    }

    @Override
    public DragEvent newDragEvent(String type, DragEventInit init) {
        Objects.requireNonNull(type, "type");
        return new CoreDragEvent(type, init != null ? init : new DragEventInit());
    }

    @Override
    public ClipboardEvent newClipboardEvent(String type) {
        return newClipboardEvent(type, new ClipboardEventInit());
    }

    @Override
    public ClipboardEvent newClipboardEvent(String type, ClipboardEventInit init) {
        Objects.requireNonNull(type, "type");
        return new CoreClipboardEvent(type, init != null ? init : new ClipboardEventInit());
    }

    @Override
    public io.github.bulixengine.api.dom.DOMParser newDOMParser() {
        return new InertDocumentParser(document.tagMacros());
    }

    @Override
    public Blob newBlob() {
        return CoreBlob.create(List.of(), null);
    }

    @Override
    public Blob newBlob(List<Object> blobParts) {
        return CoreBlob.create(blobParts, null);
    }

    @Override
    public Blob newBlob(List<Object> blobParts, BlobPropertyBag options) {
        return CoreBlob.create(blobParts, options);
    }

    @Override
    public File newFile(List<Object> fileBits, String fileName) {
        return newFile(fileBits, fileName, null);
    }

    @Override
    public File newFile(List<Object> fileBits, String fileName, FilePropertyBag options) {
        Objects.requireNonNull(fileName, "fileName");
        return CoreBlob.createFile(fileBits, fileName, options, 0L);
    }
}
