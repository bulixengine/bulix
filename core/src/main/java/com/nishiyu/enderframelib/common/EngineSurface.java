package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.EnginePlatform;
import com.nishiyu.enderframelib.api.GpuApi;
import com.nishiyu.enderframelib.api.HostGpu;
import com.nishiyu.enderframelib.api.TextureHandle;
import com.nishiyu.enderframelib.api.TextureKind;
import com.nishiyu.enderframelib.api.MouseButton;
import com.nishiyu.enderframelib.api.PixelSink;
import com.nishiyu.enderframelib.api.SurfaceClipboard;
import com.nishiyu.enderframelib.api.SurfaceLifecycleListener;
import com.nishiyu.enderframelib.api.SurfaceState;
import com.nishiyu.enderframelib.api.WebDocument;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.ImageSource;
import com.nishiyu.enderframelib.api.SurfaceFont;
import com.nishiyu.enderframelib.api.SurfaceImage;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.paint.budget.ResourcePool;
import com.nishiyu.enderframelib.core.paint.software.OverrideImages;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.font.WebFonts;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.ArrayList;
import com.nishiyu.enderframelib.core.paint.gpu.GpuApiKind;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackendProvider;
import com.nishiyu.enderframelib.core.paint.gpu.HostDevice;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackends;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link WebViewSurface} の実装: {@link StandaloneHost}（文書・入力・フレーム）と {@link RenderBackend}（描画先）の組。
 * 利用者は {@link EnderEngine} から作る（{@link Platform} が ServiceLoader で api へつながる）。
 */
@ApiStatus.Internal
public final class EngineSurface implements WebViewSurface {

    /** {@link EnginePlatform} の実装（META-INF/services に登録）。 */
    @ApiStatus.Internal
    public static final class Platform implements EnginePlatform {
        @Override
        public WebViewSurface create(Spec spec) {
            return EngineSurface.create(spec);
        }

        @Override
        public com.nishiyu.enderframelib.api.event.Event createEvent(String type, boolean bubbles, boolean cancelable) {
            return new com.nishiyu.enderframelib.core.dom.node.CoreEvent(type, bubbles, cancelable);
        }

        @Override
        public com.nishiyu.enderframelib.api.event.AbortSignal.Controller createAbortController() {
            return new com.nishiyu.enderframelib.core.dom.node.EventDispatcher.DomAbortController();
        }

        @Override
        public void openWindow(String html, int width, int height) {
            StandaloneViewer.show(html, width, height, view -> {});
        }

        @Override
        public com.nishiyu.enderframelib.api.ResourceBudget createResourceBudget(long cpuBytes, long gpuBytes) {
            return new EngineBudget(new ResourcePool(cpuBytes, gpuBytes));
        }

        @Override
        public void workerThreads(int threads) {
            com.nishiyu.enderframelib.core.layout.LayoutTaskPool.setWorkerThreads(threads);
        }

    }

    private interface BackendFactory {
        RenderBackend create(int widthCss, int heightCss, float devicePixelRatio);
    }

    private final StandaloneHost view;
    /**
     * この面の文脈（M6a-0）: 作ったときの global の差し込み口に、この面の翻訳・資源・{@code @font-face} の登録簿を足したもの。
     * 論理のスレッド（{@link LogicLoop} が作ったときの文脈を持つ）・描画・入力・資源の非同期の取得（頼んだスレッドの文脈を持つ）が同じ文脈を使い、
     * global は書き換えない（以前は Builder の翻訳・資源で JVM 全体を書き換え、後の面が前の面の設定を上書きした）。
     */
    private final com.nishiyu.enderframelib.core.EngineContext context;
    /** この面の {@code @font-face} の登録簿（閉じるときに捨てる。開いた書体のファイルはプロセスで共有する資源）。 */
    private final WebFonts webFonts;
    private final BackendFactory factory;
    /** GPU 描画のときだけ。最初に作れた実装（リサイズで作り直すときも同じものを使う）。 */
    private final GpuBackendProvider[] gpuProvider;
    private final PixelSink sink;
    private final ImageProvider images;
    /** 描画器の資源を数える予算（M9-2J。Builder の予算か、この面だけの上限の無い予算）。大きさを変えて作り直した描画器も同じ予算で数える。 */
    private final ResourcePool budget;
    private final UiStateStore store;
    private final SurfaceState state;
    private final List<SurfaceLifecycleListener> listeners = new CopyOnWriteArrayList<>();
    private RenderBackend backend;
    private int w;
    private int h;
    private boolean closed;
    /** Builder で翻訳を差し込んだ面。読み込みのたびに data-i18n を解決する。 */
    private boolean translate;
    /** {@code manualTime()} の面の時計（{@link #frame} の時刻へ進める）。実時計の面は null。 */
    private com.nishiyu.enderframelib.core.kernel.Clock.Manual frameClock;

    private EngineSurface(com.nishiyu.enderframelib.core.EngineContext context, WebFonts webFonts, StandaloneHost view, BackendFactory factory,
                          GpuBackendProvider[] gpuProvider, PixelSink sink, RenderBackend backend, int w, int h, ImageProvider images,
                          ResourcePool budget) {
        this.context = context;
        this.budget = budget;
        this.webFonts = webFonts;
        this.images = images;
        this.gpuProvider = gpuProvider;
        this.view = view;
        this.factory = factory;
        this.sink = sink;
        this.backend = backend;
        this.w = w;
        this.h = h;
        this.store = new UiStateStore("surface", () -> view.ui());
        this.state = new State(store);
    }

    /** {@link UiStateStore} を api の {@link SurfaceState} に見せるだけの薄い皮。 */
    private record State(UiStateStore store) implements SurfaceState {
        @Override public SurfaceState set(String key, Object value) { store.set(key, value); return this; }
        @Override public String get(String key) { return store.get(key); }
        @Override public SurfaceState setList(String key, List<Map<String, String>> rows) { store.setList(key, rows); return this; }
        @Override public SurfaceState watch(String key, Consumer<String> listener) { store.watch(key, listener); return this; }
        @Override public SurfaceState bind(String key, Supplier<?> supplier) { store.bind(key, supplier); return this; }
        @Override public void forceSync() { store.forceSync(); }
    }

    /**
     * 面ごとの書体の目録。持ち込みが無く OS の書体を使うなら共有の目録の面のまま（{@code @font-face} の登録簿だけ面のものにする）。
     * 読めない書体は例外。
     */
    static SystemFonts fontsFor(EnginePlatform.Spec s, WebFonts registry) {
        return fontsFor(s).withWebFonts(registry);
    }

    private static SystemFonts fontsFor(EnginePlatform.Spec s) {
        SystemFonts base = s.systemFonts() ? SystemFonts.system() : new SystemFonts(List.of(), java.util.Locale.getDefault());
        if (s.fonts().isEmpty()) return base;
        List<SystemFonts.Face> extra = new ArrayList<>();
        for (SurfaceFont f : s.fonts()) {
            String name = f.family().trim().toLowerCase(java.util.Locale.ROOT);
            String display = f.family().trim() + " (surface)";
            if (f.data() != null) {
                if (!WebFonts.isUsable(f.data())) throw new IllegalArgumentException("書体として開けません: " + f.family());
                extra.add(new SystemFonts.Face(null, 0, java.util.Set.of(name), display, f.weight(), f.italic(), 5,
                        new SystemFonts.MemoryFont(f.data())));
            } else {
                if (!WebFonts.isUsableFile(f.file())) throw new IllegalArgumentException("書体として開けません: " + f.file());
                extra.add(new SystemFonts.Face(f.file().toAbsolutePath(), 0, java.util.Set.of(name), display, f.weight(), f.italic(), 5));
            }
        }
        return base.withFaces(extra);
    }

    /** 画像の読み方。差し込みがあれば先に引き、無ければ既定（HTTP を許すなら取得つき）。 */
    private static ImageProvider imagesFor(EnginePlatform.Spec s) {
        java.nio.file.Path local = s.localImages();
        ImageProvider base = s.webImages() ? (local == null ? ImageProvider.web() : ImageProvider.web(local)).videoSource(VideoDecoderBridge.adapt(s.videoDecoder()))
                : (local == null ? ImageProvider.standard() : ImageProvider.standard(local));
        if (s.images() == null) return base;
        ImageSource src = s.images();
        return new OverrideImages(base, path -> {
            SurfaceImage img = src.load(path);
            return img == null ? null : new OverrideImages.Raw(img.width(), img.height(), img.argb(), img.cssWidth(), img.cssHeight());
        });
    }

    static WebViewSurface create(EnginePlatform.Spec s) {
        WebFonts registry = new WebFonts();
        var context = new com.nishiyu.enderframelib.core.EngineContext(servicesFor(s, com.nishiyu.enderframelib.core.EngineContext.global().host(), registry));
        try {
            return in(context, () -> create(s, context, registry));
        } catch (RuntimeException e) {
            registry.close();
            throw e;
        }
    }

    private static WebViewSurface create(EnginePlatform.Spec s, com.nishiyu.enderframelib.core.EngineContext context, WebFonts registry) {
        int clear = s.clearColor();
        FontResolver fonts = fontsFor(s, registry);
        ImageProvider images = imagesFor(s);
        GpuBackendProvider[] gpuProvider = new GpuBackendProvider[1];
        BackendFactory f = switch (s.target()) {
            case SOFTWARE -> (cw, ch, r) -> new SoftwareRenderBackend(cw, ch, r).clearColor(clear).fonts(fonts).images(images);
            case GPU, GPU_OFFSCREEN -> {
                HostDevice host = hostDevice(s.hostGpu());
                GpuApiKind api = s.target() == EnderEngine.Target.GPU_OFFSCREEN ? GpuApiKind.GL : kind(s.gpuApi());
                if (host != null) {
                    // ホストのデバイスは API が決まっている。AUTO ならそれに合わせ、食い違う指定は黙って別 API へ逃がさず断る
                    if (api == null) api = host.api();
                    else if (api != host.api()) {
                        throw new IllegalStateException("hostDevice(" + host.api() + ") と gpu(" + api + ") が食い違っている");
                    }
                }
                final GpuApiKind chosen = api;
                yield (cw, ch, r) -> {
                    var req = new GpuBackendProvider.Request(cw, ch, r, fonts, images, host);
                    if (gpuProvider[0] != null) return gpuProvider[0].create(req); // 最初に決めた実装を使い続ける
                    GpuBackends.Created c = GpuBackends.create(chosen, req);
                    gpuProvider[0] = c.provider();
                    return c.backend();
                };
            }
        };
        ResourcePool budget = budgetFor(s);
        RenderBackend backend = f.create(s.width(), s.height(), s.devicePixelRatio());
        try {
            backend.account(budget.open("surface"));
            // 面の DPR はビューが持ち（M6a-6。@media (resolution)・srcset）、描画器の大きさもビューの値から決める
            StandaloneHost view = new StandaloneHost(s.html(), s.width(), s.height(), s.devicePixelRatio(), fonts,
                    new LogicLoop(LogicLoop.CALLER)).images(images);
            if (s.i18n() != null) applyI18n(view);
            EngineSurface surface = new EngineSurface(context, registry, view, f, gpuProvider, s.sink(), backend, s.width(), s.height(), images, budget);
            ImageProvider.Web web = images instanceof ImageProvider.Web x ? x : images instanceof OverrideImages o ? o.web() : null;
            if (web != null) web.mediaControls(view.ui().interactionState().media()); // 要素の再生の操作（M6i ⑤）
            surface.translate = s.i18n() != null;
            if (s.manualTime()) {
                surface.frameClock = new com.nishiyu.enderframelib.core.kernel.Clock.Manual(); // 時刻 0 から。読み込み中に積んだタイマーも 0 からの待ちになる
                view.clock(surface.frameClock);
            }
            return surface;
        } catch (RuntimeException e) {
            backend.close();
            closeImages(images);
            throw e;
        }
    }

    /**
     * {@code data-i18n} / {@code data-i18n-placeholder} / {@code data-i18n-title} を、差し込まれた翻訳で DOM へ反映する。
     * 翻訳を差し込んだ面だけが呼ぶ（既定の翻訳はキーを返すだけで、文書の本文をキーで潰してしまうため）。
     */
    private static void applyI18n(StandaloneHost view) {
        if (applyI18nTo(view.root())) view.invalidate();
    }

    private static boolean applyI18nTo(com.nishiyu.enderframelib.core.dom.node.HtmlNode node) {
        boolean changed = com.nishiyu.enderframelib.core.dom.Bindings.applyI18nAttributes(node);
        for (var child : new java.util.ArrayList<>(node.children())) changed |= applyI18nTo(child);
        return changed;
    }

    /**
     * この面の差し込み口（M6a-0）: ホストの既定 {@code base}（global）に、Builder の翻訳・資源と、この面の {@code @font-face} の登録簿・
     * 規則の受け手・読み手を足す。global は書き換えない。読み手はホストのものが無ければ {@code data:} の URL だけ（ファイルと HTTP は読まない）。
     */
    static com.nishiyu.enderframelib.core.HostServices servicesFor(EnginePlatform.Spec s, com.nishiyu.enderframelib.core.HostServices base, WebFonts registry) {
        var h = base.withWebFonts(registry);
        if (h.fontFaceRules() == null) h = h.withFontFaceRules(css -> com.nishiyu.enderframelib.core.text.font.FontFaceRules.extractAndRegister(css, null));
        if (h.fontReader() == null) h = h.withFontReader(com.nishiyu.enderframelib.core.text.font.FontSources.dataUrls());
        if (s.i18n() != null) h = h.withI18nResolver(s.i18n());
        if (s.resources() != null) {
            var fromHost = s.resources();
            var fallback = base.resourceTextResolver() != null ? base.resourceTextResolver() : DocumentLoader.DEFAULT_RESOURCE_TEXT_RESOLVER;
            // 差し込みが null を返した名前はホストの既定の解決（無ければ組み込みテーマ → データパック → クラスパス）へ回す
            h = h.withResourceTextResolver(name -> {
                String text = fromHost.apply(name);
                return text != null ? text : fallback.apply(name);
            });
        }
        return h;
    }

    /** {@code body} をこの面の文脈の中で動かす（描画・入力・読み込みは呼び手のスレッドで動く部分があるので、入口ごとに包む）。 */
    private static <T> T in(com.nishiyu.enderframelib.core.EngineContext context, Supplier<T> body) {
        if (com.nishiyu.enderframelib.core.EngineContext.current() == context) return body.get();
        Object[] out = new Object[1];
        com.nishiyu.enderframelib.core.EngineContext.runWith(context, () -> out[0] = body.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private <T> T in(Supplier<T> body) {
        return in(context, body);
    }

    private void run(Runnable body) {
        if (com.nishiyu.enderframelib.core.EngineContext.current() == context) body.run();
        else com.nishiyu.enderframelib.core.EngineContext.runWith(context, body);
    }

    /** Builder の予算（エンジンの作った {@link ResourcePool} だけを受け取る）か、この面だけの上限の無い予算。 */
    private static ResourcePool budgetFor(EnginePlatform.Spec s) {
        if (s.resourceBudget() == null) return ResourcePool.unlimited();
        if (s.resourceBudget() instanceof EngineBudget b) return b.pool();
        throw new IllegalArgumentException("resourceBudget は EnderEngine.resourceBudget で作ったものを渡す");
    }

    /** 公開 API の {@link HostGpu} を、core の中立な {@link HostDevice} へ。 */
    private static HostDevice hostDevice(HostGpu h) {
        if (h == null) return null;
        return switch (h) {
            case HostGpu.OpenGl g -> HostDevice.openGl(g.window());
            case HostGpu.Vulkan v -> HostDevice.vulkan(v.instance(), v.physicalDevice(), v.device(), v.queueFamily(), v.queue());
        };
    }

    /** 公開 API の選択を、実装の種類へ（AUTO は絞り込まない = null）。 */
    private static GpuApiKind kind(GpuApi api) {
        return switch (api) {
            case AUTO -> null;
            case GL -> GpuApiKind.GL;
            case VULKAN -> GpuApiKind.VULKAN;
        };
    }

    @Override
    public Optional<TextureHandle> texture() {
        GpuBackendProvider p = gpuProvider[0];
        if (p == null || closed) return Optional.empty();
        TextureKind kind = p.api() == GpuApiKind.GL ? TextureKind.OPENGL_TEXTURE : TextureKind.VULKAN_IMAGE;
        return Optional.of(new TextureHandle(kind, p.colorTexture(backend),
                Math.max(1, Math.round(w * view.devicePixelRatio())), Math.max(1, Math.round(h * view.devicePixelRatio()))));
    }

    private static void closeImages(ImageProvider p) {
        if (p instanceof ImageProvider.Web w) w.close();
        else if (p instanceof OverrideImages o) o.close();
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }

    public Scene3DWorld scene3dWorld(long nodeId) {
        return view.scene3d().world(nodeId);
    }

    @Override
    public java.util.Optional<com.nishiyu.enderframelib.api.scene3d.Scene3DController> scene3d(String elementId) {
        com.nishiyu.enderframelib.core.dom.node.HtmlNode n = elementId == null ? null : view.ui().findNode(elementId);
        if (n == null || !com.nishiyu.enderframelib.core.scene3d.Scene3DTags.isScene(n.tag)) return java.util.Optional.empty();
        long id = n.nodeId();
        return java.util.Optional.of(new Scene3DControllerImpl(view.ui(), elementId, id, view.ui().scene3d().getOrCreate(id)));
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
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size must be positive");
        if (width == w && height == h) return;
        RenderBackend next = in(() -> factory.create(width, height, view.devicePixelRatio()));
        next.account(budget.open("surface"));
        RenderBackend old = backend;
        backend = next;
        w = width;
        h = height;
        run(() -> view.resize(width, height));
        old.close();
        for (SurfaceLifecycleListener l : listeners) l.onResized(width, height);
    }

    @Override
    public boolean frame(long nowMs, boolean force) {
        if (frameClock != null && nowMs > frameClock.millis()) frameClock.advanceMillis(nowMs - frameClock.millis()); // 時計は戻さない
        boolean drew = in(() -> {
            backend.reclaim(); // 予算の求めがあれば、描く前に返す（描かないフレームでも。M9-2J）
            return view.frame(nowMs, backend, force);
        });
        if (drew && sink != null) {
            var pm = backend.pixmap();
            sink.accept(pm.pixels(), pm.width(), pm.height());
        }
        for (SurfaceLifecycleListener l : listeners) l.onFrame(nowMs, drew);
        return drew;
    }

    @Override
    public void load(String html) {
        if (html == null) throw new NullPointerException("html");
        run(() -> {
            view.load(html);
            if (translate) applyI18n(view);
            store.markAllDirty();
            store.syncToDom();
        });
        for (SurfaceLifecycleListener l : listeners) l.onLoaded();
    }

    @Override public void invalidate() { run(view::invalidate); }
    @Override public boolean needsFrame() { return in(view::needsFrame) || reclaimPending(); }

    /** 予算が返すよう求めている（次の {@link #frame} で返す。M9-2J）。 */
    private boolean reclaimPending() {
        var a = backend.account();
        return a != null && a.pending();
    }

    @Override
    public com.nishiyu.enderframelib.api.ResourceUsage resourceUsage() {
        var a = backend.account();
        return a != null ? EngineBudget.api(a.usage()) : new com.nishiyu.enderframelib.api.ResourceUsage(0, 0, 0, 0, 0, 0, 0, Map.of());
    }
    @Override public boolean scrollToAnchor(String id) { return in(() -> view.scrollToAnchor(id)); }
    @Override public SurfaceState state() { return state; }
    @Override public void addLifecycleListener(SurfaceLifecycleListener l) { if (l != null) listeners.add(l); }
    @Override public void removeLifecycleListener(SurfaceLifecycleListener l) { listeners.remove(l); }
    @Override public boolean isClosed() { return closed; }

    @Override public int setTimeout(Runnable task, long delayMs) { return view.timers().setTimeout(task, delayMs); }
    @Override public boolean clearTimeout(int id) { return view.timers().clearTimeout(id); }
    @Override public int setInterval(Runnable task, long intervalMs) { return view.timers().setInterval(task, intervalMs); }
    @Override public boolean clearInterval(int id) { return view.timers().clearInterval(id); }
    @Override public int requestAnimationFrame(DoubleConsumer cb) { return cb == null ? -1 : view.timers().requestAnimationFrame(cb::accept); }
    @Override public boolean cancelAnimationFrame(int id) { return view.timers().cancelAnimationFrame(id); }

    @Override public void mouseMove(double x, double y) { run(() -> view.mouseMove(x, y)); }
    @Override public void mouseLeave() { run(view::mouseLeave); }
    @Override
    public void mouseButton(MouseButton button, boolean down) {
        if (button == null) throw new NullPointerException("button");
        run(() -> view.mouseButton(down, button.glfwButton()));
    }

    @Override
    public void setClipboard(SurfaceClipboard clipboard) {
        view.setClipboard(clipboard == null ? null : new com.nishiyu.enderframelib.common.TextEditing.Clipboard() {
            @Override public String get() { String t = clipboard.get(); return t == null ? "" : t; }
            @Override public void set(String text) { clipboard.set(text); }
        });
    }
    @Override public boolean scroll(double nx, double ny) { return in(() -> view.scroll(nx, ny)); }
    @Override public void keyDown(int key, int mods) { run(() -> view.keyDown(key, mods)); }
    @Override public void keyUp(int key, int mods) { run(() -> view.keyUp(key, mods)); }
    @Override public boolean charTyped(int codePoint) { return in(() -> view.charTyped(codePoint)); }
    @Override public void compositionStart() { run(view::compositionStart); }
    @Override public void compositionUpdate(String data, int cursor) { run(() -> view.compositionUpdate(data, cursor)); }
    @Override public void compositionEnd(String data) { run(() -> view.compositionEnd(data)); }
    @Override public float[] imeCursorRect() { return in(view::imeCursorRect); }
    @Override public boolean isPointerOverUi(double x, double y) { return in(() -> view.isPointerOverUi(x, y)); }
    @Override public String focusedId() { String id = in(view::focusedId); return id == null || id.isEmpty() ? null : id; }
    @Override public void onNavigate(Consumer<String> handler) { run(() -> view.onNavigate(handler)); }

    @Override public WebDocument document() { return view.ui().document(); }

    @Override public int[] pixels() { return backend.pixmap().pixels(); }
    @Override public int pixelWidth() { return backend.pixmap().width(); }
    @Override public int pixelHeight() { return backend.pixmap().height(); }
    @Override public void writePng(Path file) throws IOException { backend.writePng(file); }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (SurfaceLifecycleListener l : listeners) {
            try {
                l.onClosed();
            } catch (RuntimeException ignored) {
                // 通知の失敗で資源の解放を止めない
            }
        }
        try {
            run(view::close);
        } finally {
            try {
                backend.close();
            } finally {
                try {
                    closeImages(images);
                } finally {
                    webFonts.close(); // この面の @font-face（他の面とプロセスの登録簿は変えない）
                }
            }
        }
    }
}
