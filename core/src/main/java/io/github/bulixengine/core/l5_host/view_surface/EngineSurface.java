package io.github.bulixengine.core.l5_host.view_surface;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.frame_handoff.DrawTarget;
import io.github.bulixengine.core.l5_host.frame_handoff.ViewFrameReader;
import io.github.bulixengine.core.l5_host.frame_handoff.ViewFrameSnapshot;
import io.github.bulixengine.core.l5_host.frame_handoff.ViewOutputs;
import io.github.bulixengine.core.l5_host.host_media.NodeHandle;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.CloseFailures;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineBudget;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineResources;
import io.github.bulixengine.core.l5_host.view_surface.extension_install.Scene3DExtension;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.AccessibilityPort;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewClock;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewInputPort;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewInspector;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewResources;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewSetup;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.live_view.UiStateStore;
import io.github.bulixengine.api.frame.TextureHandle;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.api.ViewState;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.core.l2_document.dom.document_object.DomWindow;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link View} の実装: {@link StandaloneHost}（文書・入力・フレーム・論理の実行列）と {@link RenderBackend}（描画先）の組。エンジン
 * （{@code EngineRuntime}）が作り、閉じるとエンジンの一覧から抜ける。
 *
 * <p><b>文書の世代（BX-360・BX-361A）</b>: 文書を替えるたびに、新しい文書の {@link Window}（{@link DomWindow}。文書が 1 つ持つ）へこのビューの
 * タイマーの口を差し込んで公開する。前の文書の Window は {@code pagehide} を受けて口を外す。
 * 前の文書のタイマー・{@code requestAnimationFrame}・購読・補間はビューの核が捨て（{@code EngineView#close}）、文書の {@code @font-face}
 * はここで捨てる。閉じた後は寿命の通知・{@link #post} の仕事・フレームを動かさない。</p>
 */
@ApiStatus.Internal
public final class EngineSurface implements View, io.github.bulixengine.api_bridge.InspectableView {

    /** 文書の Window へ差し込むタイマーの口（論理の側だけ。ビューの時計で動く）。 */
    private final DomWindow.Host timerHost = new DomWindow.Host() {
        @Override public int setTimeout(Runnable handler, long timeout) { requireLogic("setTimeout()"); return view.timers().setTimeout(handler, timeout); }

        @Override public void clearTimeout(int id) { requireLogic("clearTimeout()"); view.timers().clearTimeout(id); }

        @Override public int setInterval(Runnable handler, long timeout) { requireLogic("setInterval()"); return view.timers().setInterval(handler, timeout); }

        @Override public void clearInterval(int id) { requireLogic("clearInterval()"); view.timers().clearInterval(id); }

        @Override
        public int requestAnimationFrame(FrameRequestCallback callback) {
            requireLogic("requestAnimationFrame()");
            return view.timers().requestAnimationFrame(callback::call);
        }

        @Override public void cancelAnimationFrame(int handle) { requireLogic("cancelAnimationFrame()"); view.timers().cancelAnimationFrame(handle); }
    };

    private final EngineResources engine;
    /** 閉じ終えたことをエンジンへ知らせる（1 度だけ。{@link BulixEngine#html} で作ったビューならエンジンも閉じる）。 */
    private final Consumer<EngineSurface> onClosed;
    private final StandaloneHost view;
    private final LogicLoop loop;
    /** このビューの文脈（{@link ViewResources#context}。閉じると差し込み口は既定に戻る）。 */
    private final EngineContext context;
    /** 開いた物（描画器・画像・書体・拡張ほか。{@link #renderLock} の中で手放し、閉じ終えると null）。 */
    private volatile ViewResources open;
    private final UiStateStore store;
    private final ViewState state;
    /** 寿命の購読と終了の手順（BX-367A）。 */
    private final ViewLifecycle life;
    /** 渡された時刻の扱いと、{@code manualTime()} のビューの時計（{@link #frame} の時刻へ進める）。 */
    private final ViewClock time;
    /**
     * 窓に出したビュー（{@code View.Builder#openWindow}。BX-365I）か: 窓の描画器が描くので、自分の描画器は作らず（1 画素の置き場だけ）、
     * 描く口（{@link #frame}・{@link #render}・{@link #pixels} ほか）は断る。大きさと倍率は窓が決める（{@link #windowResized}）。
     */
    private final boolean windowed;
    /** 閉じ始めた（{@link #close} の要求。以後は仕事・入力・フレームを受けない）。 */
    private final AtomicBoolean closed;
    /** 描画の側の仕事（描く・大きさを替える・出力を開く）と解放を重ねない錠（BX-367A。描く間に描画器・画像・音の出口を閉じない）。 */
    private final Object renderLock = new Object();
    /** このビューのハンドルとフレームの写しの印（BX-362。ハンドルが指すのはこの印で、ビューそのものは指さない）。 */
    private final Object handles;
    /** 確定した・描き終えたフレームの写し。 */
    private final ViewFrameReader frameReader;
    private volatile int w;
    private volatile int h;
    /** 今の文書の Window（論理の側が書く）。 */
    private volatile DomWindow window;
    /** 寿命の知らせに結んだと伝えた文書（論理の側だけが読み書きする。外したと 1 度だけ伝えて null に戻す。BX-366D）。 */
    private io.github.bulixengine.api.dom.Document attached;
    /** 入力と外の入力の変化の口（BX-362B）。 */
    private final ViewInputPort input;
    /** 入れた拡張とホストの値の読み口（BX-363A。作るときに確定する）。 */
    private final io.github.bulixengine.api.ViewExtensions extensions;

    private EngineSurface(EngineResources engine, Consumer<EngineSurface> onClosed, ViewSpec s, Object handles, ViewResources r, boolean windowed) {
        this.engine = engine;
        this.onClosed = onClosed;
        this.handles = handles;
        this.windowed = windowed;
        this.w = s.width();
        this.h = s.height();
        this.open = r;
        this.context = r.context;
        this.extensions = r.extensions.view();
        this.view = r.host;
        this.closed = view.closing;
        this.life = new ViewLifecycle(closed);
        this.loop = view.loop();
        // 最初の文書は時計・スクリプトの口・Window の口を結んでから入れる（スクリプトは解析の途中で Window のタイマーを使う。BX-361C）
        this.time = new ViewClock(s.manualTime() ? new Clock.Manual() : null); // 時刻 0 から。読み込み中に積んだタイマーも 0 からの待ちになる
        if (time.manual() != null) view.clock(time.manual());
        this.frameReader = new ViewFrameReader(handles, closed::get, view.ui()::committed);
        this.input = new ViewInputPort(view, handles, context, closed);
        Scene3DExtension.bind(extensions, new io.github.bulixengine.core.l5_host.scene3d_api.SceneService(view.ui(), what -> {
            requireLogic(what);
            open();
        })); // 公式の 3D 拡張のサービスをこのビューへ結ぶ（入れていなければ何もしない）
        this.store = new UiStateStore("view", view::ui, view::post); // 値はどのスレッドから変えてもよく、DOM へ写すのは論理の側
        this.state = new State(store);
        view.beforeTick(time.beforeTick(store::refresh));
        view.onDocumentAttached(this::documentAttached);
        view.onDocumentClosed(this::documentDetached);
        life.listeners.addAll(s.lifecycle()); // 最初の文書より前に登録した寿命の知らせ（View.Builder#lifecycleListener。BX-366D）
    }

    /** {@link UiStateStore} を公開の {@link ViewState} に見せるだけの薄い皮。 */
    private record State(UiStateStore store) implements ViewState {
        @Override public ViewState set(String key, Object value) { store.set(key, value); return this; }
        @Override public String get(String key) { return store.get(key); }
        @Override public ViewState setList(String key, List<Map<String, String>> rows) { store.setList(key, rows); return this; }
        @Override public io.github.bulixengine.api.event.Subscription watch(String key, Consumer<String> listener) { return store.watch(key, listener)::run; }
        @Override public io.github.bulixengine.api.event.Subscription bind(String key, Supplier<?> supplier) { return store.bind(key, supplier)::run; }
        @Override public void forceSync() { store.forceSync(); }
    }

    /** 窓に出すビュー（{@link #windowed}）か、自分の描画器へ描くビューを作る。作れなければ、開いた物を全て閉じて投げる。 */
    public static EngineSurface create(ViewSpec s, EngineResources engine, Consumer<EngineSurface> onClosed, boolean windowed) {
        Object handles = new Object();
        ViewResources opened = ViewResources.open(s, engine, handles, windowed);
        EngineSurface made;
        try {
            made = new EngineSurface(engine, onClosed, s, handles, opened, windowed);
        } catch (RuntimeException | Error e) {
            opened.closeAfter(e);
            throw e;
        }
        String html = s.html();
        try {
            made.run(() -> made.loop.post(() -> {
                made.view.replaceDocument(html);
                made.life.rethrowNotifyFailure();
            }));
        } catch (RuntimeException | Error e) { // 呼び手方式で最初の文書の通知先が投げた: 結んだ文書を外してビューを閉じてから投げる（BX-367A）
            try {
                made.close();
            } catch (RuntimeException | Error c) {
                if (c != e) e.addSuppressed(c);
            }
            throw e;
        }
        return made;
    }

    /** 文書を入れた直後の論理の側（最初のスクリプトの前）: 新しい文書の Window にタイマーの口を差し込んで公開する。 */
    private void documentAttached(Document document) {
        if (!(document.root instanceof HtmlDocument doc)) throw new IllegalStateException("ビューの文書が DOM を持たない");
        io.github.bulixengine.core.l2_document.dom.document_object.ElementReactions.install(doc, open.extensions.vocabulary().behaviors()); // 拡張の要素の振る舞い（BX-363A）
        DomWindow w = doc.window();
        w.attach(timerHost);
        window = w;
        attached = doc;
        life.notifyLogic(l -> l.onDocumentAttached(doc)); // 最初のスクリプトの前（BX-366D）
    }

    /** 文書の状態を全て捨てた後の論理の側（次の文書の前と閉じるとき）: 結んだと伝えた文書を外したと 1 度だけ伝える（BX-366D）。 */
    private void documentDetached() {
        io.github.bulixengine.api.dom.Document doc = attached;
        if (doc == null) return; // 最初の文書の前・同じ文書を 2 度は外さない
        attached = null;
        if (accessibility != null) accessibility.detached(closed.get());
        life.notifyLogic(l -> l.onDocumentDetached(doc)); // 1 つが投げても後続へ。失敗は外し終えた後に投げる（BX-367A）
    }

    /** {@code body} をこのビューの文脈の中で動かす（描画・入力・読み込みは呼び手のスレッドで動く部分があるので、入口ごとに包む）。 */
    private <T> T in(Supplier<T> body) {
        if (EngineContext.current() == context) return body.get();
        Object[] out = new Object[1];
        EngineContext.runWith(context, () -> out[0] = body.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private void run(Runnable body) {
        if (EngineContext.current() == context) body.run();
        else EngineContext.runWith(context, body);
    }

    /**
     * どのスレッドからでもよい入口（入力・読み込み・無効化）: 閉じたビューでは何もしない。閉じるのと競って止まった実行列が断った仕事は捨てる
     * （閉じた後に動かさない。閉じていないのに断られたら投げ直す）。
     */
    private void offer(Runnable body) {
        if (closed.get()) return;
        try {
            run(body);
        } catch (RejectedExecutionException e) {
            if (!closed.get()) throw e;
        }
    }

    /** 診断の口（作るのは最初に求めたとき。BX-362C）。 */
    private volatile ViewInspector inspector;

    @Override
    public io.github.bulixengine.api.devtools.Inspector inspector() {
        ViewInspector i = inspector;
        if (i == null) {
            synchronized (this) {
                if (inspector == null) inspector = new ViewInspector(this::requireLogic, this::handleOf, frames(), view, input, this::resourceUsage);
                i = inspector;
            }
        }
        return i;
    }

    /** 読み上げの口（作るのは最初に求めたとき。BX-222A）。 */
    private volatile AccessibilityPort accessibility;

    @Override
    public io.github.bulixengine.api.accessibility.ViewAccessibility accessibility() {
        AccessibilityPort a = accessibility;
        if (a == null) {
            synchronized (this) {
                ViewResources r = open;
                if (accessibility == null) {
                    accessibility = new AccessibilityPort(view, input, this::requireLogic, task -> offer(() -> view.post(task)), this::handleOf,
                            r != null ? r.errors : io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
                }
                a = accessibility;
            }
        }
        return a;
    }

    /** このビューが使うエンジンの資源（試験が装置の共有を見る）。 */
    public EngineResources engineResources() {
        return engine;
    }

    /** 今の文書の節のハンドル（論理の側。{@code Inspector}）。 */
    io.github.bulixengine.api.frame.ElementHandle handleOf(io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode n) {
        return new NodeHandle(handles, view.ui().documentGeneration(), n.nodeId(), n);
    }

    /** 論理の側だけの入口の条件（BX-360）。 */
    void requireLogic(String what) {
        if (!loop.mayTouchLogic()) {
            throw new IllegalStateException(what + " は論理の側から呼ぶ（ワーカー方式では view.post(window -> …) の中）");
        }
    }

    /** 描画の側だけの入口の条件（BX-360。装置を論理の側から触らない）。窓に出したビューでは窓が描くので断る（BX-365I）。 */
    private void requireRender(String what) {
        requireOffLogic(what);
        refuseInWindow(what);
    }

    private void refuseInWindow(String what) {
        if (windowed) throw new IllegalStateException(what + " は使えない: openWindow のビューは窓が描き、フレームと大きさは窓が決める");
    }

    /** 今のスレッドがこのビューの論理の側の仕事を動かしている最中か（エンジンの終了が子の論理の側からの呼び出しを断る。BX-367A）。 */
    public boolean onLogicThread() {
        return loop.onLogicThread();
    }

    private void requireOffLogic(String what) {
        if (loop.onLogicThread()) throw new IllegalStateException(what + " は描画の側から呼ぶ（論理の側の仕事の中からは呼ばない）");
    }

    // ---- 窓に出したビュー（BX-365I。ViewWindow が使う） ----

    /** 窓に出したビューの中身（窓が入力を渡し、確定したフレームを窓の描画器で描く）。 */
    public StandaloneHost windowHost() {
        if (!windowed) throw new IllegalStateException("窓に出したビューではない");
        return view;
    }

    /** {@code body} をこのビューの文脈で動かす（窓の回しはビューの書体・画像・作業スレッドの池で描く）。 */
    public void inContext(Runnable body) {
        run(body);
    }

    /**
     * 窓がこのビューを 1 回描こうとした（{@code drew} は描いたか。窓のスレッドから）。寿命の購読へ {@link ViewLifecycleListener#onFrame} を
     * 知らせる（窓のビューには {@link #frame} が無いので、これが窓のフレームの知らせ。BX-367F）。閉じた後は知らせない。
     */
    public void windowFrame(double nowMs, boolean drew) {
        if (closed.get()) return;
        life.notifyRender(l -> l.onFrame(nowMs, drew));
    }

    /** 窓が中身の大きさを {@code width × height} CSS px に替えた（中身の大きさと倍率は窓が先に替えてある）。変われば寿命の通知を出す。 */
    public void windowResized(int width, int height) {
        if (closed.get() || width == w && height == h) return;
        w = width;
        h = height;
        life.notifyRender(l -> l.onResized(width, height));
    }

    // ---- エンジン・Window・実行列 ----

    @Override
    public BulixEngine engine() {
        return engine.owner();
    }

    @Override
    public Window window() {
        if (closed.get()) throw new IllegalStateException("閉じたビュー");
        requireLogic("window()");
        return window;
    }

    @Override
    public CompletableFuture<Void> post(Consumer<? super Window> task) {
        Objects.requireNonNull(task, "task");
        CompletableFuture<Void> done = new CompletableFuture<>();
        if (closed.get()) {
            done.cancel(false);
            return done;
        }
        try {
            loop.post(() -> {
                if (closed.get()) { // 閉じた後に残った仕事は動かさない
                    done.cancel(false);
                    return;
                }
                Throwable failed = null;
                try {
                    DomWindow w = window;
                    w.runCallback(() -> task.accept(w)); // 1 つのタスク: 終わりにマイクロタスクの checkpoint（BX-361B）
                } catch (java.util.concurrent.CancellationException e) { // 仕事が投げた取り消しは失敗（閉じて取り消したのと分ける。BX-367A）
                    failed = new java.util.concurrent.CompletionException(e);
                } catch (Throwable e) { // 検査例外をすり抜けて投げる仕事（Kotlin・@SneakyThrows）でも結果を残す（BX-365I）
                    failed = e;
                }
                view.publishAnswers(); // 結果を受け取ったスレッドに、この仕事が変えた状態が見える（BX-374）
                if (failed == null) done.complete(null);
                else done.completeExceptionally(failed);
            });
        } catch (RejectedExecutionException e) { // 閉じている最中に止まった実行列
            done.cancel(false);
        }
        if (closed.get()) done.cancel(false); // 入れる間に閉じた（止まった実行列は仕事を捨てる。動いた仕事の結果は変えない）
        return done;
    }

    // ---- 寸法・フレーム・描画の側 ----

    /** 開いている間の物（閉じたビューなら投げる）。 */
    private ViewResources open() {
        ViewResources r = open;
        if (r == null) throw new IllegalStateException("閉じたビュー");
        return r;
    }

    @Override
    public Optional<TextureHandle> texture() {
        requireRender("texture()");
        ViewResources r = open;
        return r == null ? Optional.empty() : r.texture(r.backend(), pixelWidth(), pixelHeight());
    }

    @Override
    public io.github.bulixengine.api.ViewOutput openOutput(float devicePixelRatio) {
        requireRender("openOutput()");
        synchronized (renderLock) { // 閉じるのと競って開いた出力を残さない
            if (closed.get()) throw new IllegalStateException("閉じたビュー");
            return in(() -> open.outputs.open(devicePixelRatio, w, h, new ViewOutputs.Draw() {
                @Override
                public boolean on(RenderBackend b, DrawTarget target, io.github.bulixengine.api.frame.FrameSnapshot frame, double drawTimeMs,
                                  java.util.Collection<? extends io.github.bulixengine.api.frame.ElementHandle> hidden) {
                    return drawOn(b, target, frame, drawTimeMs, hidden);
                }

                @Override
                public int[] pixels(RenderBackend b, DrawTarget target) {
                    return outputPixels(b, target);
                }
            }));
        }
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }

    public RenderBackend backend() {
        return open().backend();
    }

    public StandaloneHost view() {
        return view;
    }

    @Override
    public void resize(int width, int height) {
        resize(width, height, view.devicePixelRatio());
    }

    @Override
    public void resize(int width, int height, float devicePixelRatio) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size must be positive");
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        requireRender("resize()");
        synchronized (renderLock) {
            if (closed.get() || width == w && height == h && devicePixelRatio == view.devicePixelRatio()) return;
            run(() -> {
                ViewResources r = open;
                r.backend().resize(width, height, devicePixelRatio); // 変えられなければ、今の大きさのまま投げる
                view.targetReplaced(); // 新しい描画先にはまだ何も描いていない（BX-374）
                w = width;
                h = height;
                view.resize(width, height, devicePixelRatio);
                r.outputs.resize(width, height);
            });
        }
        life.notifyRender(l -> l.onResized(width, height));
    }

    @Override
    public double now() {
        return time.now(view);
    }

    @Override
    public boolean frame(double nowMs, boolean force) {
        ViewClock.finite(nowMs);
        requireRender("frame()");
        if (closed.get()) return false;
        run(view::noticeImages); // 取れた画像を論理の側へ知らせてから組む（描画の側の値。render と同じ）
        step(nowMs, force);
        return present(null, nowMs, force, null);
    }

    /** 画像を待つ描き直しの回数の上限（引くたびに違う中身を返すホストの画像で終わらなくならない）。 */
    private static final int SETTLE_ROUNDS = 16;

    /**
     * 描いた絵が引いた画像のうち、取得を待たないもの（ローカル・ホスト）が済むのを待って {@code redraw} で描き直すのを、届くものが無くなるまで
     * 繰り返す（BX-396）。{@code manualTime()} のビューの描画（同じ入力なら同じ画素）と、画素を読む口（{@link #pixels} ほか）だけが使う。
     */
    private void settle(Runnable redraw) {
        for (int i = 0; i < SETTLE_ROUNDS && !closed.get() && in(view::settleImages); i++) redraw.run();
    }

    /** ビューの描画器が最後に描いた絵を、画像が揃ったものにする（描いた時刻・除いた要素のまま。{@link #settle}）。 */
    private void settleDrawn() {
        DrawTarget last = view.drawn();
        RenderFrame f = last.frame();
        if (f == null || closed.get()) return;
        double at = last.at();
        ExcludedNodes without = last.exclude();
        boolean latest = f == view.latestFrame();
        Runnable again = () -> paint(latest ? null : f, at, true, without);
        if (!backend().holdsPicture()) again.run(); // 見えない間に描画先を返した（BX-403）
        settle(again); // 見えないビューでも、求められた絵は揃える
    }

    @Override
    public void stepLogic(double nowMs) {
        ViewClock.finite(nowMs);
        refuseInWindow("stepLogic()");
        if (closed.get()) return;
        offer(() -> step(nowMs, false));
    }

    /**
     * 論理の側の 1 フレームを頼む（{@link #frame} と {@link #stepLogic} の 1 つの経路）。手動の時計は、頼みが論理の側で動くときにそのフレームの
     * 時刻へ進む（{@link StandaloneHost#beforeTick}）: 先に入れた入力は前のフレームの時刻に起き、ワーカー方式で頼みが 1 回にまとまっても、
     * 時計・{@code requestAnimationFrame}・確定したフレームの時刻は同じ（BX-374）。
     */
    private void step(double nowMs, boolean force) {
        run(() -> {
            view.requestFrame(nowMs, force);
            view.awaitFrame();
        });
    }

    @Override
    public boolean render(io.github.bulixengine.api.frame.FrameSnapshot frame, double drawTimeMs,
                          java.util.Collection<? extends io.github.bulixengine.api.frame.ElementHandle> hidden) {
        ViewFrameSnapshot s = ViewFrameSnapshot.owned(handles, frame);
        ViewClock.finite(drawTimeMs);
        requireRender("render()");
        ExcludedNodes exclude = s.excluded(hidden);
        if (closed.get()) return false;
        run(view::noticeImages);
        return present(s.frame(), drawTimeMs, false, exclude);
    }

    @Override
    public void stepMedia() {
        requireRender("stepMedia()");
        synchronized (renderLock) {
            if (!closed.get()) run(view::stepMedia);
        }
    }

    /** 追加の出力の描画器 {@code b} へ、出力が前に描いたもの {@code target} と比べて描く（{@link ViewOutputs}。BX-365B）。 */
    boolean drawOn(RenderBackend b, DrawTarget target, io.github.bulixengine.api.frame.FrameSnapshot frame, double drawTimeMs,
                   java.util.Collection<? extends io.github.bulixengine.api.frame.ElementHandle> hidden) {
        ViewFrameSnapshot s = ViewFrameSnapshot.owned(handles, frame);
        ViewClock.finite(drawTimeMs);
        requireRender("render()");
        ExcludedNodes exclude = s.excluded(hidden);
        if (closed.get()) return false;
        run(view::noticeImages);
        boolean drew = paintOutput(b, target, s.frame(), exclude, drawTimeMs);
        if (drew && time.manual() != null) settle(() -> paintOutput(b, target, s.frame(), exclude, drawTimeMs));
        return drew;
    }

    private boolean paintOutput(RenderBackend b, DrawTarget target, RenderFrame f, ExcludedNodes exclude, double at) {
        return life.draw(renderLock, this::close, () -> in(() -> {
            b.reclaim(true);
            return view.drawFrame(b, target, f, exclude, at, false) != null;
        }));
    }

    /** 追加の出力の画素（引いた画像が揃うのを待つ。{@link #pixels} と同じ）。 */
    int[] outputPixels(RenderBackend b, DrawTarget target) {
        requireRender("pixels()");
        RenderFrame f = target.frame();
        if (f != null) {
            double at = target.at();
            ExcludedNodes without = target.exclude();
            settle(() -> paintOutput(b, target, f, without, at));
        }
        return b.pixmap().pixels();
    }

    /**
     * 描画の側: フレーム {@code f}（null なら最後に確定したもの）を時刻 {@code nowMs} で描き、描き終えたら画素の受け手・寿命の購読へ知らせる
     * （{@link #frame}・{@link #render} の 1 つの経路）。画像を待たない: まだ復号していない画像は、届いた次のフレームで描く。{@code manualTime()} の
     * ビューだけは、同じ入力から同じ画素を出すために、取得を待たない画像が揃うまで描き直してから知らせる（BX-396）。
     */
    private boolean present(RenderFrame f, double nowMs, boolean force, ExcludedNodes exclude) {
        boolean drew = paint(f, nowMs, force, exclude);
        if (drew && time.manual() != null) settle(() -> paint(f, nowMs, force, exclude));
        synchronized (renderLock) {
            if (closed.get()) return false; // フレームの間に別のスレッドが閉じた: 知らせない
            ViewResources r = open;
            if (drew && r.sink != null) {
                var pm = r.backend().pixmap();
                r.sink.accept(pm.pixels(), pm.width(), pm.height());
            }
        }
        life.notifyRender(l -> l.onFrame(nowMs, drew));
        return drew;
    }

    /** ビューの描画器へ描き、描いたフレームの写しを公開する。描いたか。 */
    private boolean paint(RenderFrame f, double nowMs, boolean force, ExcludedNodes exclude) {
        return life.draw(renderLock, this::close, () -> in(() -> {
            RenderBackend backend = open.backend();
            boolean rests = f == null && !force && view.hidden(); // 見えないビューは、フレームを指されたときだけ描く（BX-376）
            backend.reclaim(!rests); // 予算の求めがあれば、描く前に返す（描かないフレームでも。BX-313J）
            if (rests) return false;
            var p = view.drawFrame(backend, f, exclude, nowMs, force);
            if (p == null) return false;
            if (p.frame().number() > 0) frameReader.drawn(ViewFrameSnapshot.drawn(handles, p)); // 地の色だけのフレームは写さない（まだ確定していない）
            return true;
        }));
    }

    @Override
    public io.github.bulixengine.api.ViewExtensions extensions() {
        return extensions;
    }

    @Override
    public io.github.bulixengine.api.frame.ViewFrames frames() {
        return frameReader;
    }

    @Override
    public io.github.bulixengine.api.ViewElements elements() {
        if (closed.get()) throw new IllegalStateException("閉じたビュー");
        requireLogic("elements()");
        return elementReader;
    }

    /** 要素とハンドルの行き来（論理の側だけ）。 */
    private final io.github.bulixengine.api.ViewElements elementReader = new io.github.bulixengine.api.ViewElements() {
        @Override
        public io.github.bulixengine.api.frame.ElementHandle handle(io.github.bulixengine.api.dom.Element element) {
            Window w = window();
            Objects.requireNonNull(element, "element");
            if (!(element instanceof io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode n) || !element.isConnected() || element.getOwnerDocument() != w.getDocument()) {
                throw new IllegalArgumentException("このビューの今の文書に繋がっていない要素");
            }
            return new NodeHandle(handles, view.ui().documentGeneration(), n.nodeId(), n);
        }

        @Override
        public Optional<io.github.bulixengine.api.dom.Element> resolve(io.github.bulixengine.api.frame.ElementHandle handle) {
            window();
            Objects.requireNonNull(handle, "handle");
            return input.live(handle) instanceof io.github.bulixengine.api.dom.Element e ? Optional.of(e) : Optional.empty();
        }
    };

    @Override
    public int[] pixels() {
        requireRender("pixels()");
        settleDrawn();
        return backend().pixmap().pixels();
    }

    @Override public int pixelWidth() { return ViewOutputs.pixels(w, view.devicePixelRatio()); }
    @Override public int pixelHeight() { return ViewOutputs.pixels(h, view.devicePixelRatio()); }

    @Override
    public void writePng(Path file) throws IOException {
        requireRender("writePng()");
        settleDrawn();
        backend().writePng(file);
    }

    // ---- 文書の寿命 ----

    @Override
    public void load(String html) {
        Objects.requireNonNull(html, "html");
        offer(() -> view.post(() -> replace(html)));
    }

    @Override
    public void load(String source, io.github.bulixengine.api.DocumentTransform transform) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(transform, "transform");
        offer(() -> view.post(() -> {
            String html = closed.get() ? null : ViewSetup.transform(source, transform, life.listeners); // 失敗なら今の文書を保つ（BX-363B）
            if (html != null) replace(html);
        }));
    }

    /** 文書を替える（論理の側）。 */
    private void replace(String html) {
        if (closed.get()) return;
        open.webFonts.close(); // 前の文書の @font-face を終える（読み直す出所も。登録簿は次の文書が使う）
        view.replaceDocument(html); // 前の文書のタイマー・rAF・購読・補間・要素の状態はビューの核が捨てる
        store.syncToDom();
        life.notifyLogic(ViewLifecycleListener::onLoaded);
        life.rethrowNotifyFailure(); // 寿命の知らせの失敗（全ての購読へ出した後に。BX-367A）
    }

    @Override public void requestFrame() { offer(view::invalidate); }
    @Override public void setVisible(boolean visible) { offer(() -> view.setVisible(visible)); }
    @Override public io.github.bulixengine.api.Invalidation invalidate() { return input; }

    @Override
    public double untilNextFrameMs() {
        if (closed.get()) return Double.POSITIVE_INFINITY;
        return reclaimPending() ? 0 : in(view::untilWakeMs);
    }

    /** 描画器の資源の勘定（閉じたビューと、数えない描画器は null）。 */
    private io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount account() {
        ViewResources r = open;
        return r == null ? null : r.backend().account();
    }

    /** 予算が返すよう求めている（次の {@link #frame} で返す。BX-313J）。 */
    private boolean reclaimPending() {
        var a = account();
        return a != null && a.pending();
    }

    @Override
    public io.github.bulixengine.api.frame.ResourceUsage resourceUsage() {
        var a = account();
        return a != null ? EngineBudget.api(a.usage()) : new io.github.bulixengine.api.frame.ResourceUsage(0, 0, 0, 0, 0, 0, 0, Map.of());
    }

    @Override public ViewState state() { return state; }
    @Override public void addLifecycleListener(ViewLifecycleListener l) { life.add(Objects.requireNonNull(l, "listener")); }
    @Override public void removeLifecycleListener(ViewLifecycleListener l) { life.listeners.remove(l); }
    @Override public boolean isClosed() { return closed.get(); }

    // ---- 入力（どのスレッドからでもよい。論理の側へ入れる） ----

    @Override public io.github.bulixengine.api.input.ViewInput input() { return input; }
    @Override public void onNavigate(Consumer<String> handler) { offer(() -> view.onNavigate(handler)); }

    // ---- 終了 ----

    /**
     * 閉じる（BX-367A。手順は {@link ViewLifecycle}）。どのスレッドからでもよいが、このビューの論理の側の仕事の中からは呼ばない。解放は描画の
     * 側の仕事が終わるのを待ってから、追加の出力・描画器・画像と動画と音の出口・{@code @font-face}・論理の実行列を個別に閉じ、エンジンの一覧から
     * 抜ける（専用のエンジンなら一緒に閉じる）。借りた装置は閉じない。
     */
    @Override
    public void close() {
        if (life.released()) return;
        requireOffLogic("close()"); // 論理の側から閉じると、自分の仕事が終わるのを待てない
        life.close(Thread.holdsLock(renderLock), new ViewLifecycle.Steps() {
            @Override
            public CompletableFuture<Void> begin(Consumer<Throwable> failures) {
                return in(() -> view.beginClose(failures)); // 論理の側が文書を外す（onDocumentDetached はここで 1 度。BX-366D）
            }

            @Override
            public void await(CompletableFuture<Void> done, Consumer<Throwable> failures) throws InterruptedException {
                loop.await(done, failures, true);
            }

            @Override
            public void release(CloseFailures failures) {
                ViewResources r = open;
                synchronized (renderLock) { // 描画の側の仕事と重ねない（音の出口を 2 本のスレッドから同時に呼ばない）
                    open = null;
                    frameReader.drawn(null);
                    failures.attempt(r::closeDrawing);
                }
                failures.attempt(r::close);
                store.close();
                window = null;
            }

            @Override
            public void unregister() {
                onClosed.accept(EngineSurface.this);
            }
        });
    }
}
