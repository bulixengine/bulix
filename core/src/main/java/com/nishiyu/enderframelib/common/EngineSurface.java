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
        public void workerThreads(int threads) {
            com.nishiyu.enderframelib.core.layout.LayoutTaskPool.setWorkerThreads(threads);
        }

    }

    private interface BackendFactory {
        RenderBackend create(int widthCss, int heightCss, float devicePixelRatio);
    }

    private final StandaloneHost view;
    private final BackendFactory factory;
    /** GPU 描画のときだけ。最初に作れた実装（リサイズで作り直すときも同じものを使う）。 */
    private final GpuBackendProvider[] gpuProvider;
    private final PixelSink sink;
    private final float dpr;
    private final ImageProvider images;
    private int seenImages = -1;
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

    private EngineSurface(StandaloneHost view, BackendFactory factory, GpuBackendProvider[] gpuProvider, PixelSink sink, RenderBackend backend,
                          int w, int h, float dpr, ImageProvider images) {
        this.images = images;
        this.gpuProvider = gpuProvider;
        this.view = view;
        this.factory = factory;
        this.sink = sink;
        this.backend = backend;
        this.w = w;
        this.h = h;
        this.dpr = dpr;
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

    /** 面ごとの書体の目録。持ち込みが無く OS の書体を使うなら共有の目録のまま。読めない書体は例外。 */
    static FontResolver fontsFor(EnginePlatform.Spec s) {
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
        applyHostServices(s);
        int clear = s.clearColor();
        FontResolver fonts = fontsFor(s);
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
        RenderBackend backend = f.create(s.width(), s.height(), s.devicePixelRatio());
        try {
            StandaloneHost view = new StandaloneHost(s.html(), s.width(), s.height(), fonts).images(images);
            if (s.i18n() != null) applyI18n(view);
            EngineSurface surface = new EngineSurface(view, f, gpuProvider, s.sink(), backend, s.width(), s.height(), s.devicePixelRatio(), images);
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

    /** Builder の翻訳・リソースの差し込みを文脈へ反映する（現状は JVM 全体の文脈。面ごとにするのは A13）。 */
    private static void applyHostServices(EnginePlatform.Spec s) {
        if (s.i18n() == null && s.resources() == null) return;
        com.nishiyu.enderframelib.core.EngineContext.global().updateHost(h -> {
            if (s.i18n() != null) h = h.withI18nResolver(s.i18n());
            if (s.resources() != null) {
                var fromHost = s.resources();
                // 差し込みが null を返した名前は既定の解決（組み込みテーマ → データパック → クラスパス）へ回す。
                // 以前の差し込みは積まず置き換える（面を作るたびに包みが増えないように）
                h = h.withResourceTextResolver(name -> {
                    String text = fromHost.apply(name);
                    return text != null ? text : DocumentLoader.DEFAULT_RESOURCE_TEXT_RESOLVER.apply(name);
                });
            }
            return h;
        });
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
                Math.max(1, Math.round(w * dpr)), Math.max(1, Math.round(h * dpr))));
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
        RenderBackend next = factory.create(width, height, dpr);
        RenderBackend old = backend;
        backend = next;
        w = width;
        h = height;
        view.resize(width, height);
        old.close();
        for (SurfaceLifecycleListener l : listeners) l.onResized(width, height);
    }

    @Override
    public boolean frame(long nowMs, boolean force) {
        if (frameClock != null && nowMs > frameClock.millis()) frameClock.advanceMillis(nowMs - frameClock.millis()); // 時計は戻さない
        // 取得中の画像が取れた・アニメーションが動いている間は描き直す（StandaloneViewer と同じ合図）
        ImageProvider.Web web = images instanceof ImageProvider.Web x ? x
                : images instanceof OverrideImages o ? o.web() : null;
        if (web != null) {
            int done = web.fetcher().completedCount();
            if (done != seenImages || web.hasAnimation()) {
                seenImages = done;
                view.invalidate();
            }
        }
        boolean drew = view.frame(nowMs, backend, force);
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
        view.load(html);
        if (translate) applyI18n(view);
        store.markAllDirty();
        store.syncToDom();
        for (SurfaceLifecycleListener l : listeners) l.onLoaded();
    }

    @Override public void invalidate() { view.invalidate(); }
    @Override public boolean needsFrame() { return view.needsFrame(); }
    @Override public boolean scrollToAnchor(String id) { return view.scrollToAnchor(id); }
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

    @Override public void mouseMove(double x, double y) { view.mouseMove(x, y); }
    @Override public void mouseLeave() { view.mouseLeave(); }
    @Override
    public void mouseButton(MouseButton button, boolean down) {
        if (button == null) throw new NullPointerException("button");
        view.mouseButton(down, button.glfwButton());
    }

    @Override
    public void setClipboard(SurfaceClipboard clipboard) {
        view.setClipboard(clipboard == null ? null : new com.nishiyu.enderframelib.common.TextEditing.Clipboard() {
            @Override public String get() { String t = clipboard.get(); return t == null ? "" : t; }
            @Override public void set(String text) { clipboard.set(text); }
        });
    }
    @Override public boolean scroll(double nx, double ny) { return view.scroll(nx, ny); }
    @Override public void keyDown(int key, int mods) { view.keyDown(key, mods); }
    @Override public void keyUp(int key, int mods) { view.keyUp(key, mods); }
    @Override public boolean charTyped(int codePoint) { return view.charTyped(codePoint); }
    @Override public void compositionStart() { view.compositionStart(); }
    @Override public void compositionUpdate(String data, int cursor) { view.compositionUpdate(data, cursor); }
    @Override public void compositionEnd(String data) { view.compositionEnd(data); }
    @Override public float[] imeCursorRect() { return view.imeCursorRect(); }
    @Override public boolean isPointerOverUi(double x, double y) { return view.isPointerOverUi(x, y); }
    @Override public String focusedId() { String id = view.focusedId(); return id == null || id.isEmpty() ? null : id; }
    @Override public void onNavigate(Consumer<String> handler) { view.onNavigate(handler); }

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
            view.close();
        } finally {
            try {
                backend.close();
            } finally {
                closeImages(images);
            }
        }
    }
}
