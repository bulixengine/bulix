package io.github.bulixengine.core.paint.gl;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.gpu.RectStream;
import io.github.bulixengine.core.paint.gpu.Scene3DRenderer;
import io.github.bulixengine.core.paint.model.PaintOffsets;
import io.github.bulixengine.core.paint.resource.HostTextures;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.text.model.FontResolver;

/**
 * {@link RenderBackend} の OpenGL（3.2 core）向けファサード。コンテキストと窓は {@link GlPlatform}（LWJGL のモジュールの GLFW 版ほか）、
 * その上の表示・同期・{@link GlDevice} は {@link GlSurface}、API 非依存の GPU 描画組み立ては {@link GpuRenderBackend}、
 * GPU が受け取らなかった図形の CPU の画素は {@link GpuRenderBackend} が自分で回す部品が描く（M3b-4.28）。このクラス自身は GL を直接呼ばない。
 * LWJGL にも FFM にも依らない（計画書 §3.8 M6c ③。作るのは各モジュールの工場）。
 */
public final class GlRenderBackend implements RenderBackend {
    private final GlSurface context;
    private final GpuRenderBackend gpu;

    /**
     * 作った直後（そのコンテキストが現在）の {@code platform} の上に描画器を作る。{@code platform} の描画先は
     * {@code cssW × devicePixelRatio} × {@code cssH × devicePixelRatio} の画素で作ってあること。
     */
    public GlRenderBackend(GlPlatform platform, int cssW, int cssH, float devicePixelRatio) {
        if (!(devicePixelRatio > 0f)) {
            platform.close();
            throw new IllegalArgumentException("devicePixelRatio must be > 0");
        }
        this.context = new GlSurface(platform);
        this.gpu = new GpuRenderBackend(context, cssW, cssH, devicePixelRatio);
    }

    public boolean enableGpuTiming() { return gpu.enableGpuTiming(); }

    @Override
    public void profiler(io.github.bulixengine.core.diag.StageProfiler profiler) { context.profiler(profiler); }
    public double lastGpuMillis() { return gpu.lastGpuMillis(); }
    /** 結果の色テクスチャ（事前乗算。行は上から: v = 0 が面の上の辺。M9-2G で GL も上からにした）。 */
    public int colorTexture() { return (int) gpu.colorTexture(); }
    public int textureWidth() { return gpu.textureWidth(); }
    public int textureHeight() { return gpu.textureHeight(); }
    public void resize(int cssW, int cssH) { gpu.resize(cssW, cssH, gpu.devicePixelRatio()); }
    /** {@link GpuRenderBackend#resize(int, int, float)}（倍率も変える）。 */
    public void resize(int cssW, int cssH, float devicePixelRatio) { gpu.resize(cssW, cssH, devicePixelRatio); }
    public void finish() { gpu.finish(); }
    public void waitForRender() { gpu.waitForRender(); }
    /** ホストの GL コンテキストが置いた {@code GLsync} を、以後のこのバックエンドの描画に待たせる（ホストのテクスチャを読む前）。 */
    public void waitForHost(long glSync) { context.waitForHost(glSync); }
    public void present() { gpu.present(); }
    public boolean shouldClose() { return gpu.shouldClose(); }
    public void pollEvents() { gpu.pollEvents(); }
    public long windowHandle() { return gpu.windowHandle(); }

    public GlRenderBackend fonts(FontResolver resolver) { gpu.fonts(resolver); return this; }
    public GlRenderBackend images(ImageProvider provider) { gpu.resources().images(provider); return this; }
    public GlRenderBackend hostTextures(HostTextures provider) { gpu.resources().hostTextures(provider); return this; }
    public GlRenderBackend clearColor(int argb) { gpu.clearColor(argb); return this; }

    public Scene3DRenderer scene3dRenderer() { return gpu.scene3dRenderer(); }
    /** {@link GpuRenderBackend#maxLayerDepth(int)}・{@link GpuRenderBackend#rectOps(int)}。最初のフレームの前に呼ぶ。 */
    public GlRenderBackend maxLayerDepth(int depth) { gpu.maxLayerDepth(depth); return this; }
    public GlRenderBackend rectOps(int mask) { gpu.rectOps(mask); return this; }
    /** 3D の場面を GPU で描き、事前乗算 ARGB の画素へ読み戻す（照合・書き出し用）。 */
    public Pixmap renderScene3DPixmap(Scene3DSnapshot world, int fboW, int fboH) { return gpu.renderScene3DPixmap(world, fboW, fboH); }
    /** 作業用の層の物理寸法の刻み（{@link GpuRenderBackend#workLayerGrain}。比較の基準）・予算（{@link GpuRenderBackend#workLayerBudget}）・会計（M9-2H）。 */
    public GlRenderBackend workLayerGrain(int px) { gpu.workLayerGrain(px); return this; }
    public GlRenderBackend workLayerBudget(long bytes) { gpu.workLayerBudget(bytes); return this; }
    public long[] workLayerStats() { return gpu.workLayerStats(); }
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
    /** {@link GpuRenderBackend#retainLayers}（M3g-10。比較の基準）。 */
    public GlRenderBackend retainLayers(boolean on) { gpu.retainLayers(on); return this; }
    /** {@link GpuRenderBackend#rectTrees}。最初のフレームの前に呼ぶ。 */
    public GlRenderBackend rectTrees(boolean on) { gpu.rectTrees(on); return this; }
    /** {@link GpuRenderBackend#boundedLayers}。 */
    public GlRenderBackend boundedLayers(boolean on) { gpu.boundedLayers(on); return this; }
    /** {@link GpuRenderBackend#downsampledBlur}。 */
    public GlRenderBackend downsampledBlur(boolean on) { gpu.downsampledBlur(on); return this; }
    int atlasSize() { return gpu.atlasSize(); }
    boolean cpuPixelsAllocated() { return gpu.cpuPixelsAllocated(); }
    boolean overlayTextureAllocated() { return gpu.overlayTextureAllocated(); }
    public GpuRenderBackend gpuBackend() { return gpu; }

    @Override public float devicePixelRatio() { return gpu.devicePixelRatio(); }

    @Override
    public io.github.bulixengine.core.paint.PreparedFrame prepare(io.github.bulixengine.core.paint.RenderFrame frame) {
        return gpu.prepare(frame);
    }

    @Override
    public void render(io.github.bulixengine.core.paint.PreparedFrame frame) {
        gpu.render(frame);
    }

    /** 次の準備で描き直しを要るにする（{@link GpuRenderBackend#invalidate}）。 */
    public void invalidate() { gpu.invalidate(); }

    @Override public Pixmap pixmap() { return gpu.pixmap(); }
    @Override public io.github.bulixengine.core.paint.budget.ResourceAccount account() { return gpu.account(); }
    @Override public void account(io.github.bulixengine.core.paint.budget.ResourceAccount account) { gpu.account(account); }
    @Override public void reclaim() { gpu.reclaim(); }
    @Override public void close() { gpu.close(); }
}
