package io.github.bulixengine.common.host;

import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.common.view.LogicLoop;
import io.github.bulixengine.common.view.UiStateStore;
import io.github.bulixengine.host.PixelSink;
import io.github.bulixengine.host.TextureHandle;
import io.github.bulixengine.host.TextureKind;
import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.budget.ResourcePool;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.text.font.WebFonts;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.host.ViewState;
import io.github.bulixengine.web.Window;
import io.github.bulixengine.web.FrameRequestCallback;
import io.github.bulixengine.core.dom.node.DomWindow;
import io.github.bulixengine.core.dom.node.HtmlDocument;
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
 * （{@link EngineRuntime}）が作り、閉じるとエンジンの一覧から抜ける。
 *
 * <p><b>文書の世代（M6f-2・M6f-3A）</b>: 文書を替えるたびに、新しい文書の {@link Window}（{@link DomWindow}。文書が 1 つ持つ）へこのビューの
 * タイマーの口を差し込んで公開する。前の文書の Window は {@code pagehide} を受けて口を外す。
 * 前の文書のタイマー・{@code requestAnimationFrame}・購読・補間はビューの核が捨て（{@code EngineView#close}）、文書の {@code @font-face}
 * はここで捨てる。閉じた後は寿命の通知・{@link #post} の仕事・フレームを動かさない。</p>
 */
@ApiStatus.Internal
public final class EngineSurface implements View, io.github.bulixengine.internal.InspectableView {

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
    /**
     * このビューの文脈（M6a-0）: 作ったときの global の差し込み口に、このビューの翻訳・資源・{@code @font-face} の登録簿とエンジンの作業スレッドの
     * 池を足したもの。論理の側（{@link LogicLoop} が作ったときの文脈を持つ）・描画・入力・資源の非同期の取得（頼んだスレッドの文脈を持つ）が同じ
     * 文脈を使い、global は書き換えない。
     */
    private final EngineContext context;
    /** このビューの {@code @font-face} の登録簿（文書を替える・閉じるときに捨てる。開いた書体のファイルはプロセスで共有する資源）。 */
    private final WebFonts webFonts;
    private final ViewSetup.BackendFactory factory;
    /** GPU 描画のときだけ。最初に作れた実装（リサイズで作り直すときも同じものを使う）。 */
    private final GpuBackendProvider[] gpuProvider;
    private final PixelSink sink;
    private final ImageProvider images;
    /** 描画器の資源を数える予算（M9-2J。エンジンの予算）。大きさを変えて作り直した描画器も同じ予算で数える。 */
    private final ResourcePool budget;
    private final UiStateStore store;
    private final ViewState state;
    /** 寿命の購読と終了の手順（M6f-7H-1）。 */
    private final ViewLifecycle life = new ViewLifecycle();
    private final List<ViewLifecycleListener> listeners = life.listeners;
    /** Builder で翻訳を差し込んだビュー。読み込みのたびに data-i18n を解決する。 */
    private final boolean translate;
    /** 渡された時刻の扱いと、{@code manualTime()} のビューの時計（{@link #frame} の時刻へ進める）。 */
    private final ViewClock time;
    /**
     * 窓に出したビュー（{@code View.Builder#openWindow}。M6f-7W）か: 窓の描画器が描くので、自分の描画器は作らず（1 画素の置き場だけ）、
     * 描く口（{@link #frame}・{@link #render}・{@link #pixels} ほか）は断る。大きさと倍率は窓が決める（{@link #windowResized}）。
     */
    private final boolean windowed;
    /** このビューの書体の解決（拡張の書体を含む。窓の描画器にも渡す）。 */
    private final FontResolver fonts;
    /** 閉じ始めた（{@link #close} の要求。以後は仕事・入力・フレームを受けない）。 */
    private final AtomicBoolean closed = life.closed;
    /** 描画の側の仕事（描く・大きさを替える・出力を開く）と解放を重ねない錠（M6f-7H-1。描く間に描画器・画像・音の出口を閉じない）。 */
    private final Object renderLock = new Object();
    /** このビューのハンドルとフレームの写しの印（M6f-4。ハンドルが指すのはこの印で、ビューそのものは指さない）。 */
    private final Object handles = new Object();
    /** 描画の側が最後に描き終えたフレームの写し（{@link #render}・{@link #frame}。最初に描く前・閉じた後は null）。 */
    private volatile ViewFrameSnapshot drawn;
    private volatile RenderBackend backend;
    private volatile int w;
    private volatile int h;
    /** 今の文書の Window（論理の側が書く）。 */
    private volatile DomWindow window;
    /** 寿命の知らせに結んだと伝えた文書（論理の側だけが読み書きする。外したと 1 度だけ伝えて null に戻す。M6f-7G-4）。 */
    private io.github.bulixengine.web.Document attached;
    /** 入力と外の入力の変化の口（M6f-4B）。 */
    private final ViewInputPort input;
    /** 入れた拡張とホストの値（M6f-5A。作るときに確定する）。 */
    private final ExtensionInstaller.Installed extensions;
    /** ホストの GL の文脈と共有して描くか（描き終えたら、ホストの文脈が結果を読めるよう GPU の側で待たせる。M6f-7B）。 */
    private final boolean onHostGl;
    /** 別の細かさで描く追加の出力（{@link #openOutput}。M6f-7B）。 */
    private final ViewOutputs outputs = new ViewOutputs(this::createBackend, this::textureOf, this::drawOn);

    private EngineSurface(EngineResources engine, Consumer<EngineSurface> onClosed, ViewSpec s, EngineContext context, WebFonts webFonts, StandaloneHost view,
                          ViewSetup.BackendFactory factory, GpuBackendProvider[] gpuProvider, RenderBackend backend, ImageProvider images,
                          Clock.Manual frameClock, ExtensionInstaller.Installed extensions, FontResolver fonts, boolean windowed) {
        this.engine = engine;
        this.fonts = fonts;
        this.windowed = windowed;
        this.extensions = extensions;
        this.onHostGl = s.hostGpu() instanceof io.github.bulixengine.platform.HostGpu.OpenGl;
        this.onClosed = onClosed;
        this.context = context;
        this.budget = engine.pool();
        this.webFonts = webFonts;
        this.images = images;
        this.gpuProvider = gpuProvider;
        this.view = view;
        this.input = new ViewInputPort(view, handles, context, closed, extensions.renderers());
        Scene3DExtension.bind(extensions, this::scene3dController); // 公式の 3D 拡張のサービスをこのビューへ結ぶ（入れていなければ何もしない。M6f-5C）
        this.loop = view.loop();
        this.factory = factory;
        this.sink = s.sink();
        this.backend = backend;
        this.w = s.width();
        this.h = s.height();
        this.translate = s.i18n() != null;
        this.time = new ViewClock(frameClock);
        this.store = new UiStateStore("view", view::ui, view::post); // 値はどのスレッドから変えてもよく、DOM へ写すのは論理の側
        this.state = new State(store);
        listeners.addAll(s.lifecycle()); // 最初の文書より前に登録した寿命の知らせ（View.Builder#lifecycleListener。M6f-7G-4）
    }

    /** {@link UiStateStore} を公開の {@link ViewState} に見せるだけの薄い皮。 */
    private record State(UiStateStore store) implements ViewState {
        @Override public ViewState set(String key, Object value) { store.set(key, value); return this; }
        @Override public String get(String key) { return store.get(key); }
        @Override public ViewState setList(String key, List<Map<String, String>> rows) { store.setList(key, rows); return this; }
        @Override public ViewState watch(String key, Consumer<String> listener) { store.watch(key, listener); return this; }
        @Override public ViewState bind(String key, Supplier<?> supplier) { store.bind(key, supplier); return this; }
        @Override public void forceSync() { store.forceSync(); }
    }

    /** 窓に出すビュー（{@link #windowed}）か、自分の描画器へ描くビューを作る。 */
    static EngineSurface create(ViewSpec s, EngineResources engine, Consumer<EngineSurface> onClosed, boolean windowed) {
        // 拡張は最初の文書の解析より前に、ビューを作り始める前に入れる（重なりや拡張の例外なら何も作らずに投げる。M6f-5A）。ビューの語彙は
        // 空から始め、このビューに入れた拡張だけを持つ（global の語彙〈MOD の画面の文脈〉を黙って受け継がない）
        var base = EngineContext.global().host();
        ExtensionInstaller.Installed extensions = ExtensionInstaller.install(s.extensions(), io.github.bulixengine.core.dom.node.HostVocabulary.EMPTY, ViewSetup.errors(s));
        WebFonts registry = new WebFonts();
        var context = new EngineContext(ViewSetup.services(s, base.withVocabulary(extensions.vocabulary()), registry, engine.workers()));
        try {
            return in(context, () -> create(s, engine, onClosed, context, registry, extensions, windowed));
        } catch (RuntimeException e) {
            registry.close();
            throw e;
        }
    }

    private static EngineSurface create(ViewSpec s, EngineResources engine, Consumer<EngineSurface> onClosed, EngineContext context, WebFonts registry,
                                        ExtensionInstaller.Installed extensions, boolean windowed) {
        FontResolver fonts = HostFonts.over(ViewSetup.fonts(s, registry), extensions.fonts(), ViewSetup.errors(s)); // 拡張の字形をホストが描く書体（M6f-7F）
        ImageProvider images = ViewSetup.images(s, engine.videoDecoder(), extensions);
        GpuBackendProvider[] gpuProvider = new GpuBackendProvider[1];
        ViewSetup.BackendFactory f = ViewSetup.backends(s, fonts, images, gpuProvider, engine.devices());
        RenderBackend backend = windowed ? new SoftwareRenderBackend(1, 1, 1f) : f.create(s.width(), s.height(), s.devicePixelRatio());
        LogicLoop loop = s.workerThread() ? LogicLoop.worker("bulix-view-logic", ViewSetup.errors(s)) : new LogicLoop(LogicLoop.CALLER);
        EngineSurface surface;
        StandaloneHost view;
        try {
            backend.account(engine.pool().open("view"));
            Clock.Manual clock = s.manualTime() ? new Clock.Manual() : null; // 時刻 0 から。読み込み中に積んだタイマーも 0 からの待ちになる
            // ビューの DPR はビューが持ち（M6a-6。@media (resolution)・srcset）、描画器の大きさもビューの値から決める
            // 最初の文書は時計・スクリプトの口・Window の口を結んでから入れる（スクリプトは解析の途中で Window のタイマーを使う。M6f-3C）
            view = new StandaloneHost(null, s.width(), s.height(), s.devicePixelRatio(), fonts, loop).images(images);
            if (clock != null) view.clock(clock);
            backend.profiler(view.ui().profiler());
            ViewSetup.userCode(view.ui(), s);
            surface = new EngineSurface(engine, onClosed, s, context, registry, view, f, gpuProvider, backend, images, clock,
                    extensions, fonts, windowed);
            view.onDocumentAttached(surface::documentAttached);
            view.onDocumentClosed(surface::documentDetached);
        } catch (RuntimeException e) {
            loop.close(1000);
            backend.close();
            ViewSetup.closeImages(images);
            throw e;
        }
        EngineSurface made = surface;
        StandaloneHost host = view;
        try {
            loop.post(() -> {
                host.replaceDocument(s.html());
                made.documentReady();
                made.life.rethrowNotifyFailure();
            });
        } catch (RuntimeException | Error e) { // 呼び手方式で最初の文書の通知先が投げた: 結んだ文書を外してビューを閉じてから投げる（M6f-7H-1）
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
        io.github.bulixengine.core.dom.node.ElementReactions.install(doc, extensions.vocabulary().behaviors()); // 拡張の要素の振る舞い（M6f-5A）
        DomWindow w = doc.window();
        w.attach(timerHost);
        window = w;
        attached = doc;
        life.notifyLogic(l -> l.onDocumentAttached(doc)); // 最初のスクリプトの前（M6f-7G-4）
    }

    /** 文書の状態を全て捨てた後の論理の側（次の文書の前と閉じるとき）: 結んだと伝えた文書を外したと 1 度だけ伝える（M6f-7G-4）。 */
    private void documentDetached() {
        io.github.bulixengine.web.Document doc = attached;
        if (doc == null) return; // 最初の文書の前・同じ文書を 2 度は外さない
        attached = null;
        life.notifyLogic(l -> l.onDocumentDetached(doc)); // 1 つが投げても後続へ。失敗は外し終えた後に投げる（M6f-7H-1）
    }

    /** 文書を読み終えた後の論理の側（スクリプトと {@code load} の後）: 翻訳を当てる。 */
    private void documentReady() {
        if (translate) ViewSetup.applyI18n(view);
    }

    /** {@code body} をこのビューの文脈の中で動かす（描画・入力・読み込みは呼び手のスレッドで動く部分があるので、入口ごとに包む）。 */
    private static <T> T in(EngineContext context, Supplier<T> body) {
        if (EngineContext.current() == context) return body.get();
        Object[] out = new Object[1];
        EngineContext.runWith(context, () -> out[0] = body.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private <T> T in(Supplier<T> body) {
        return in(context, body);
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

    /** 診断の口（作るのは最初に求めたとき。M6f-4C）。 */
    private volatile ViewInspector inspector;

    @Override
    public io.github.bulixengine.inspect.Inspector inspector() {
        ViewInspector i = inspector;
        if (i == null) {
            synchronized (this) {
                if (inspector == null) inspector = new ViewInspector(this::requireLogic, this::handleOf, frames(), view, input, this::resourceUsage);
                i = inspector;
            }
        }
        return i;
    }

    /** このビューが使うエンジンの資源（試験が装置の共有を見る）。 */
    EngineResources engineResources() {
        return engine;
    }

    /** 今の文書の節のハンドル（論理の側。{@code Inspector}）。 */
    io.github.bulixengine.host.ElementHandle handleOf(io.github.bulixengine.core.dom.node.HtmlNode n) {
        return new NodeHandle(handles, view.ui().documentGeneration(), n.nodeId(), n);
    }

    /** 論理の側だけの入口の条件（M6f-2）。 */
    void requireLogic(String what) {
        if (!loop.mayTouchLogic()) {
            throw new IllegalStateException(what + " は論理の側から呼ぶ（ワーカー方式では view.post(window -> …) の中）");
        }
    }

    /** 描画の側だけの入口の条件（M6f-2。装置を論理の側から触らない）。窓に出したビューでは窓が描くので断る（M6f-7W）。 */
    private void requireRender(String what) {
        requireOffLogic(what);
        refuseInWindow(what);
    }

    private void refuseInWindow(String what) {
        if (windowed) throw new IllegalStateException(what + " は使えない: openWindow のビューは窓が描き、フレームと大きさは窓が決める");
    }

    /** 今のスレッドがこのビューの論理の側の仕事を動かしている最中か（エンジンの終了が子の論理の側からの呼び出しを断る。M6f-7H-1）。 */
    boolean onLogicThread() {
        return loop.onLogicThread();
    }

    private void requireOffLogic(String what) {
        if (loop.onLogicThread()) throw new IllegalStateException(what + " は描画の側から呼ぶ（論理の側の仕事の中からは呼ばない）");
    }

    // ---- 窓に出したビュー（M6f-7W。ViewWindow が使う） ----

    /** 窓に出したビューの中身（窓が入力を渡し、確定したフレームを窓の描画器で描く）。 */
    StandaloneHost windowHost() {
        if (!windowed) throw new IllegalStateException("窓に出したビューではない");
        return view;
    }

    /** このビューの書体の解決（窓の描画器が使う）。 */
    FontResolver fonts() {
        return fonts;
    }

    /** {@code body} をこのビューの文脈で動かす（窓の回しはビューの書体・画像・作業スレッドの池で描く）。 */
    void inContext(Runnable body) {
        run(body);
    }

    /**
     * 窓がこのビューを 1 回描こうとした（{@code drew} は描いたか。窓のスレッドから）。寿命の購読へ {@link ViewLifecycleListener#onFrame} を
     * 知らせる（窓のビューには {@link #frame} が無いので、これが窓のフレームの知らせ。M6f-7H-6）。閉じた後は知らせない。
     */
    void windowFrame(double nowMs, boolean drew) {
        if (closed.get()) return;
        for (ViewLifecycleListener l : listeners) l.onFrame(nowMs, drew);
    }

    /** 窓が中身の大きさを {@code width × height} CSS px に替えた（中身の大きさと倍率は窓が先に替えてある）。変われば寿命の通知を出す。 */
    void windowResized(int width, int height) {
        if (closed.get() || width == w && height == h) return;
        w = width;
        h = height;
        for (ViewLifecycleListener l : listeners) l.onResized(width, height);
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
                try {
                    DomWindow w = window;
                    w.runCallback(() -> task.accept(w)); // 1 つのタスク: 終わりにマイクロタスクの checkpoint（M6f-3B）
                    done.complete(null);
                } catch (java.util.concurrent.CancellationException e) { // 仕事が投げた取り消しは失敗（閉じて取り消したのと分ける。M6f-7H-1）
                    done.completeExceptionally(new java.util.concurrent.CompletionException(e));
                } catch (Throwable e) { // 検査例外をすり抜けて投げる仕事（Kotlin・@SneakyThrows）でも結果を残す（M6f-7W）
                    done.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) { // 閉じている最中に止まった実行列
            done.cancel(false);
        }
        if (closed.get()) done.cancel(false); // 入れる間に閉じた（止まった実行列は仕事を捨てる。動いた仕事の結果は変えない）
        return done;
    }

    // ---- 寸法・フレーム・描画の側 ----

    @Override
    public Optional<TextureHandle> texture() {
        requireRender("texture()");
        return textureOf(backend, view.devicePixelRatio());
    }

    /** 描画器 {@code b}（細かさ {@code dpr}）の色のテクスチャ（GPU でなければ・閉じていれば空。ビューと追加の出力の 1 つの経路）。 */
    Optional<TextureHandle> textureOf(RenderBackend b, float dpr) {
        GpuBackendProvider p = gpuProvider[0];
        if (p == null || closed.get()) return Optional.empty();
        TextureKind kind = p.api() == GpuApi.GL ? TextureKind.OPENGL_TEXTURE : TextureKind.VULKAN_IMAGE;
        return Optional.of(new TextureHandle(kind, ((io.github.bulixengine.core.paint.gpu.GpuRenderBackend) b).colorTexture(),
                Math.max(1, Math.round(w * dpr)), Math.max(1, Math.round(h * dpr))));
    }

    @Override
    public io.github.bulixengine.host.ViewOutput openOutput(float devicePixelRatio) {
        requireRender("openOutput()");
        synchronized (renderLock) { // 閉じるのと競って開いた出力を残さない
            if (closed.get()) throw new IllegalStateException("閉じたビュー");
            return outputs.open(devicePixelRatio, w, h);
        }
    }

    /** このビューの大きさ {@code width × height}・細かさ {@code dpr} の描画器（ビューの資源の会計と計測器につなぐ。ビューと追加の出力が使う）。 */
    RenderBackend createBackend(int width, int height, float dpr) {
        RenderBackend next = in(() -> factory.create(width, height, dpr));
        next.account(budget.open("view"));
        next.profiler(view.ui().profiler());
        return next;
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }

    public Scene3DWorld scene3dWorld(long nodeId) {
        return view.scene3d().world(nodeId);
    }

    /** 公式の 3D 拡張のサービスの実体（{@code Scene3D#controller}。M6f-5C。拡張を入れないビューの {@code <scene-3d>} は 3D の役割を持たない）。 */
    Optional<io.github.bulixengine.extension.scene3d.Scene3DController> scene3dController(String elementId) {
        requireLogic("Scene3D#controller");
        io.github.bulixengine.core.dom.node.HtmlNode n = elementId == null ? null : view.ui().findNode(elementId);
        if (n == null || !n.is(io.github.bulixengine.core.dom.element.ElementRole.SCENE)) return Optional.empty();
        return Optional.of(new Scene3DControllerImpl(view.ui(), elementId, n.nodeId(), view.ui().scene3d().getOrCreate(n.nodeId())));
    }

    public Scene3DWorld getOrCreateScene3dWorld(String elementId) {
        return view.scene3d().byElementId(elementId);
    }

    public RenderBackend backend() {
        return backend;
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
            RenderBackend next = createBackend(width, height, devicePixelRatio);
            RenderBackend old = backend;
            backend = next;
            w = width;
            h = height;
            run(() -> view.resize(width, height, devicePixelRatio));
            old.close();
            outputs.resize(width, height);
        }
        for (ViewLifecycleListener l : listeners) l.onResized(width, height);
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

    @Override
    public void stepLogic(double nowMs) {
        ViewClock.finite(nowMs);
        refuseInWindow("stepLogic()");
        if (closed.get()) return;
        offer(() -> step(nowMs, false));
    }

    /**
     * 論理の側の 1 フレームを頼む（{@link #frame} と {@link #stepLogic} の 1 つの経路）。時計は論理の側で進める: 先に入れた入力は前のフレームの
     * 時刻に起きる（どちらの実行方式でも同じ順と時刻）。
     */
    private void step(double nowMs, boolean force) {
        if (time.manual() != null) loop.postFrame(() -> time.advanceTo(nowMs));
        run(() -> view.requestFrame(nowMs, force));
    }

    @Override
    public boolean render(io.github.bulixengine.host.FrameSnapshot frame, double drawTimeMs,
                          java.util.Collection<? extends io.github.bulixengine.host.ElementHandle> hidden) {
        ViewFrameSnapshot s = ViewFrameSnapshot.owned(handles, frame);
        ViewClock.finite(drawTimeMs);
        requireRender("render()");
        ExcludedNodes exclude = NodeHandle.nodes(handles, s.frame().document(), hidden);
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

    /** 追加の出力の描画器 {@code b} へ、出力が前に描いたもの {@code target} と比べて描く（{@link ViewOutputs}。M6f-7B）。 */
    boolean drawOn(RenderBackend b, DrawTarget target, io.github.bulixengine.host.FrameSnapshot frame, double drawTimeMs,
                   java.util.Collection<? extends io.github.bulixengine.host.ElementHandle> hidden) {
        ViewFrameSnapshot s = ViewFrameSnapshot.owned(handles, frame);
        ViewClock.finite(drawTimeMs);
        requireRender("render()");
        ExcludedNodes exclude = NodeHandle.nodes(handles, s.frame().document(), hidden);
        if (closed.get()) return false;
        run(view::noticeImages);
        synchronized (renderLock) {
            if (closed.get()) return false; // 待つ間に閉じた（出力の描画器はもう閉じた）
            return in(() -> {
                b.reclaim();
                if (view.drawFrame(b, target, s.frame(), exclude, drawTimeMs, false) == null) return false;
                waitForHostRead(b);
                return true;
            });
        }
    }

    /** ホストの GL の文脈と共有するなら、戻った後にホストの文脈が色のテクスチャを読めるよう GPU の側で描き終えるのを待たせる（M6f-7B）。 */
    private void waitForHostRead(RenderBackend b) {
        // CPU は止めない。Vulkan はホストと同じキューに出すので、ホストが後から出す命令は順に読む
        if (onHostGl && b instanceof io.github.bulixengine.core.paint.gpu.GpuRenderBackend g) g.waitForRender();
    }

    /**
     * 描画の側: フレーム {@code f}（null なら最後に確定したもの）を時刻 {@code nowMs} で描き、描き終えたら描いたフレームの写しを公開して画素の
     * 受け手・寿命の購読へ知らせる（{@link #frame}・{@link #render} の 1 つの経路）。
     */
    private boolean present(RenderFrame f, double nowMs, boolean force, ExcludedNodes exclude) {
        boolean drew;
        synchronized (renderLock) { // 描く間は閉じる側が描画器・画像・音の出口を閉じない（M6f-7H-1）
            if (closed.get()) return false;
            drew = in(() -> {
                backend.reclaim(); // 予算の求めがあれば、描く前に返す（描かないフレームでも。M9-2J）
                var p = view.drawFrame(backend, f != null ? f : view.latestFrame(), exclude, nowMs, force);
                if (p == null) return false;
                if (p.frame().number() > 0) drawn = ViewFrameSnapshot.drawn(handles, p); // 地の色だけのフレームは写さない（まだ確定していない）
                waitForHostRead(backend);
                return true;
            });
            if (closed.get()) return false; // フレームの間に別のスレッドが閉じた: 知らせない
            if (drew && sink != null) {
                var pm = backend.pixmap();
                sink.accept(pm.pixels(), pm.width(), pm.height());
            }
        }
        for (ViewLifecycleListener l : listeners) l.onFrame(nowMs, drew);
        return drew;
    }

    @Override
    public io.github.bulixengine.host.ViewExtensions extensions() {
        return extensions;
    }

    @Override
    public io.github.bulixengine.host.ViewFrames frames() {
        return frameReader;
    }

    @Override
    public io.github.bulixengine.host.ViewElements elements() {
        if (closed.get()) throw new IllegalStateException("閉じたビュー");
        requireLogic("elements()");
        return elementReader;
    }

    /** フレームの写しの読み口（どのスレッドからでもよい。閉じた後は空）。 */
    private final io.github.bulixengine.host.ViewFrames frameReader = new io.github.bulixengine.host.ViewFrames() {
        /**
         * 最後に包んだ確定したフレームの写し。確定したフレームが同じ（{@code ==}）なら同じ写しを返す（呼ぶたびに当たりの文脈を組み直さず、
         * 読み手は写しの同一性で「確定し直したか」を見られる）。
         */
        private volatile ViewFrameSnapshot lastCommitted;

        @Override
        public Optional<io.github.bulixengine.host.FrameSnapshot> committed() {
            RenderFrame f = closed.get() ? null : view.committedFrame();
            if (f == null) return Optional.empty();
            ViewFrameSnapshot last = lastCommitted;
            if (last == null || last.frame() != f) lastCommitted = last = ViewFrameSnapshot.committed(handles, f);
            return Optional.of(last);
        }

        @Override
        public Optional<io.github.bulixengine.host.FrameSnapshot> drawn() {
            return closed.get() ? Optional.empty() : Optional.ofNullable(drawn);
        }
    };

    /** 要素とハンドルの行き来（論理の側だけ）。 */
    private final io.github.bulixengine.host.ViewElements elementReader = new io.github.bulixengine.host.ViewElements() {
        @Override
        public io.github.bulixengine.host.ElementHandle handle(io.github.bulixengine.web.Element element) {
            Window w = window();
            Objects.requireNonNull(element, "element");
            if (!(element instanceof io.github.bulixengine.core.dom.node.HtmlNode n) || !element.isConnected() || element.getOwnerDocument() != w.getDocument()) {
                throw new IllegalArgumentException("このビューの今の文書に繋がっていない要素");
            }
            return new NodeHandle(handles, view.ui().documentGeneration(), n.nodeId(), n);
        }

        @Override
        public Optional<io.github.bulixengine.web.Element> resolve(io.github.bulixengine.host.ElementHandle handle) {
            window();
            Objects.requireNonNull(handle, "handle");
            return input.live(handle) instanceof io.github.bulixengine.web.Element e ? Optional.of(e) : Optional.empty();
        }
    };

    @Override public int[] pixels() { requireRender("pixels()"); return backend.pixmap().pixels(); }
    @Override public int pixelWidth() { return backend.pixmap().width(); }
    @Override public int pixelHeight() { return backend.pixmap().height(); }
    @Override public void writePng(Path file) throws IOException { requireRender("writePng()"); backend.writePng(file); }

    // ---- 文書の寿命 ----

    @Override
    public void load(String html) {
        Objects.requireNonNull(html, "html");
        offer(() -> view.post(() -> replace(html)));
    }

    @Override
    public void load(String source, io.github.bulixengine.host.DocumentTransform transform) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(transform, "transform");
        offer(() -> view.post(() -> {
            String html = closed.get() ? null : ViewSetup.transform(source, transform, listeners); // 失敗なら今の文書を保つ（M6f-5B）
            if (html != null) replace(html);
        }));
    }

    /** 文書を替える（論理の側）。 */
    private void replace(String html) {
        if (closed.get()) return;
        webFonts.close(); // 前の文書の @font-face を終える（読み直す出所も。登録簿は次の文書が使う）
        view.replaceDocument(html); // 前の文書のタイマー・rAF・購読・補間・要素の状態はビューの核が捨てる
        documentReady();
        store.markAllDirty();
        store.syncToDom();
        life.notifyLogic(ViewLifecycleListener::onLoaded);
        life.rethrowNotifyFailure(); // 寿命の知らせの失敗（全ての購読へ出した後に。M6f-7H-1）
    }

    @Override public void requestFrame() { offer(view::invalidate); }
    @Override public io.github.bulixengine.host.Invalidation invalidate() { return input; }

    @Override
    public long untilNextFrameMs() {
        if (closed.get()) return Long.MAX_VALUE;
        return reclaimPending() ? 0 : ViewClock.sleepMs(in(view::untilWakeMs));
    }

    /** 予算が返すよう求めている（次の {@link #frame} で返す。M9-2J）。 */
    private boolean reclaimPending() {
        var a = backend.account();
        return a != null && a.pending();
    }

    @Override
    public io.github.bulixengine.host.ResourceUsage resourceUsage() {
        var a = backend.account();
        return a != null ? EngineBudget.api(a.usage()) : new io.github.bulixengine.host.ResourceUsage(0, 0, 0, 0, 0, 0, 0, Map.of());
    }

    @Override public ViewState state() { return state; }
    @Override public void addLifecycleListener(ViewLifecycleListener l) { if (l != null) listeners.add(l); }
    @Override public void removeLifecycleListener(ViewLifecycleListener l) { listeners.remove(l); }
    @Override public boolean isClosed() { return closed.get(); }

    // ---- 入力（どのスレッドからでもよい。論理の側へ入れる） ----

    @Override public io.github.bulixengine.host.ViewInput input() { return input; }
    @Override public void onNavigate(Consumer<String> handler) { run(() -> view.onNavigate(handler)); }

    // ---- 終了 ----

    /**
     * 閉じる（M6f-7H-1。手順は {@link ViewLifecycle}）。どのスレッドからでもよいが、このビューの論理の側の仕事の中からは呼ばない。解放は描画の
     * 側の仕事が終わるのを待ってから、追加の出力・描画器・画像と動画と音の出口・{@code @font-face}・論理の実行列を個別に閉じ、エンジンの一覧から
     * 抜ける（専用のエンジンなら一緒に閉じる）。借りた装置は閉じない。
     */
    @Override
    public void close() {
        if (life.released()) return;
        requireOffLogic("close()"); // 論理の側から閉じると、自分の仕事が終わるのを待てない
        life.close(new ViewLifecycle.Steps() {
            @Override
            public CompletableFuture<Void> begin(Consumer<Throwable> failures) {
                drawn = null;
                return in(() -> view.beginClose(failures)); // 論理の側が文書を外す（onDocumentDetached はここで 1 度。M6f-7G-4）
            }

            @Override
            public void await(CompletableFuture<Void> done, Consumer<Throwable> failures) throws InterruptedException {
                loop.await(done, failures, true);
            }

            @Override
            public void release(CloseFailures failures) {
                synchronized (renderLock) { // 描画の側の仕事と重ねない（音の出口を 2 本のスレッドから同時に呼ばない）
                    failures.attempt(() -> outputs.closeAll(failures));
                    failures.attempt(() -> backend.close());
                    failures.attempt(() -> ViewSetup.closeImages(images));
                }
                failures.attempt(webFonts::close); // このビューの @font-face（他のビューとプロセスの登録簿は変えない）
                failures.attempt(view::finishClose);
            }

            @Override
            public void unregister() {
                onClosed.accept(EngineSurface.this);
            }
        });
    }
}
