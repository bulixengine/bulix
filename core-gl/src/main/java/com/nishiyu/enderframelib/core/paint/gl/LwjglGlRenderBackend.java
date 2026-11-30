package com.nishiyu.enderframelib.core.paint.gl;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.GpuRenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.RectStream;
import com.nishiyu.enderframelib.core.paint.gpu.Scene3DRenderer;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.resource.HostTextures;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.List;
import java.util.function.LongFunction;

/**
 * {@link RenderBackend} の LWJGL (GLFW + OpenGL 3.2 core) 向けファサード。
 * GL/GLFW コンテキストと {@link GlDevice} は {@link GlContext}、API 非依存の GPU 描画組み立ては {@link GpuRenderBackend}、
 * GPU が受け取らなかった図形の CPU の画素は {@link GpuRenderBackend} が自分で回す部品が描く（M3b-4.28）。このクラス自身は GL/GLFW の API を直接呼ばない。
 */
public final class LwjglGlRenderBackend implements RenderBackend {
    /** GPU の層の深さの上限（構築のときに {@link GpuRenderBackend#maxLayerDepth} へ写す）。比較の基準用の切り替えは描画器ごと（{@link #rectTrees} ほか）。 */
    public static volatile int maxLayerDepth = GpuRenderBackend.maxLayerDepth;

    private final GlContext context;
    private final GpuRenderBackend gpu;

    public LwjglGlRenderBackend(int cssW, int cssH) {
        this(cssW, cssH, 1f, false, "EnderFrame");
    }

    public LwjglGlRenderBackend(int cssW, int cssH, float devicePixelRatio) {
        this(cssW, cssH, devicePixelRatio, false, "EnderFrame");
    }

    public LwjglGlRenderBackend(int cssW, int cssH, float devicePixelRatio, boolean visible, String title) {
        this(cssW, cssH, devicePixelRatio, visible, title, 0L, false);
    }

    public LwjglGlRenderBackend(int cssW, int cssH, float devicePixelRatio, boolean visible, String title, boolean resizable) {
        this(cssW, cssH, devicePixelRatio, visible, title, 0L, resizable);
    }

    public static LwjglGlRenderBackend sharedWith(long hostWindow, int cssW, int cssH, float devicePixelRatio) {
        if (hostWindow == 0L) throw new IllegalArgumentException("hostWindow is null");
        return new LwjglGlRenderBackend(cssW, cssH, devicePixelRatio, false, "EnderFrame", hostWindow, false);
    }

    private LwjglGlRenderBackend(int cssW, int cssH, float devicePixelRatio, boolean visible, String title, long shareWith, boolean resizable) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        syncFlags();
        int widthPx = Math.max(1, Math.round(cssW * devicePixelRatio));
        int heightPx = Math.max(1, Math.round(cssH * devicePixelRatio));
        this.context = new GlContext(widthPx, heightPx, devicePixelRatio, visible, title, shareWith, resizable);
        this.gpu = new GpuRenderBackend(context, cssW, cssH, devicePixelRatio);
    }

    private static void syncFlags() {
        GpuRenderBackend.maxLayerDepth = maxLayerDepth;
    }

    public boolean enableGpuTiming() { return gpu.enableGpuTiming(); }
    public double lastGpuMillis() { return gpu.lastGpuMillis(); }
    public int colorTexture() { return (int) gpu.colorTexture(); }
    public int textureWidth() { return gpu.textureWidth(); }
    public int textureHeight() { return gpu.textureHeight(); }
    public void resize(int cssW, int cssH) { gpu.resize(cssW, cssH); }
    public void finish() { gpu.finish(); }
    public void waitForRender() { gpu.waitForRender(); }
    /** ホストの GL コンテキストが置いた {@code GLsync} を、以後のこのバックエンドの描画に待たせる（ホストのテクスチャを読む前）。 */
    public void waitForHost(long glSync) { context.waitForHost(glSync); }
    public void present() { gpu.present(); }
    public boolean shouldClose() { return gpu.shouldClose(); }
    public void pollEvents() { gpu.pollEvents(); }
    public long windowHandle() { return gpu.windowHandle(); }

    public LwjglGlRenderBackend fonts(FontResolver resolver) { gpu.fonts(resolver); return this; }
    public LwjglGlRenderBackend images(ImageProvider provider) { gpu.resources().images(provider); return this; }
    public LwjglGlRenderBackend hostTextures(HostTextures provider) { gpu.resources().hostTextures(provider); return this; }
    public LwjglGlRenderBackend scene3dWorlds(LongFunction<Scene3DWorld> provider) { gpu.resources().scene3dWorlds(provider); return this; }
    public LwjglGlRenderBackend clearColor(int argb) { gpu.clearColor(argb); return this; }

    public Scene3DRenderer scene3dRenderer() { return gpu.scene3dRenderer(); }
    /** 3D の場面を GPU で描き、事前乗算 ARGB の画素へ読み戻す（照合・書き出し用）。 */
    public Pixmap renderScene3DPixmap(Scene3DWorld world, int fboW, int fboH) { return gpu.renderScene3DPixmap(world, fboW, fboH); }
    public boolean hasActiveAnimation(long nowMs) { return com.nishiyu.enderframelib.core.paint.SceneWalker.anyActiveAt(gpu.sessionId(), nowMs); }
    public long gpuShapeCount() { return gpu.gpuShapeCount(); }
    public long rectTreeDrawCalls() { return gpu.rectTreeDrawCalls(); }
    public long rectTreeChangedWrites() { return gpu.rectTreeChangedWrites(); }
    public long rectTreeShapes() { return gpu.rectTreeShapes(); }
    public long[] rectTreeRejects() { return gpu.rectTreeRejects(); }
    public long gpuGlyphCount() { return gpu.gpuGlyphCount(); }
    public long gpuImageCount() { return gpu.gpuImageCount(); }
    public long drawCallCount() { return gpu.drawCallCount(); }
    public long cpuOverlayFlushCount() { return gpu.cpuOverlayFlushCount(); }
    public long readbackCount() { return gpu.readbackCount(); }
    public LwjglGlRenderBackend retainScrollLayers(boolean on) { gpu.retainScrollLayers(on); return this; }
    /** {@link GpuRenderBackend#rectTrees}。最初のフレームの前に呼ぶ。 */
    public LwjglGlRenderBackend rectTrees(boolean on) { gpu.rectTrees(on); return this; }
    /** {@link GpuRenderBackend#boundedLayers}。 */
    public LwjglGlRenderBackend boundedLayers(boolean on) { gpu.boundedLayers(on); return this; }
    /** {@link GpuRenderBackend#downsampledBlur}。 */
    public LwjglGlRenderBackend downsampledBlur(boolean on) { gpu.downsampledBlur(on); return this; }
    public long scrollLayersSkipped() { return gpu.scrollLayersSkipped(); }
    public long scrollLayersRecorded() { return gpu.scrollLayersRecorded(); }
    int atlasSize() { return gpu.atlasSize(); }
    boolean cpuPixelsAllocated() { return gpu.cpuPixelsAllocated(); }
    boolean overlayTextureAllocated() { return gpu.overlayTextureAllocated(); }
    public GpuRenderBackend gpuBackend() { return gpu; }

    @Override public String sessionId() { return gpu.sessionId(); }
    @Override public float devicePixelRatio() { return gpu.devicePixelRatio(); }

    @Override
    public com.nishiyu.enderframelib.core.paint.PreparedFrame prepare(com.nishiyu.enderframelib.core.paint.RenderFrame frame) {
        return gpu.prepare(frame);
    }

    @Override
    public void render(com.nishiyu.enderframelib.core.paint.PreparedFrame frame) {
        syncFlags();
        gpu.render(frame);
    }

    /** 次の準備で描き直しを要るにする（{@link GpuRenderBackend#invalidate}）。 */
    public void invalidate() { gpu.invalidate(); }

    @Override public Pixmap pixmap() { return gpu.pixmap(); }
    @Override public void close() { gpu.close(); }
}
