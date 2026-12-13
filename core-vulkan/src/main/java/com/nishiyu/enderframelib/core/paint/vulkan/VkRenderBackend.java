package com.nishiyu.enderframelib.core.paint.vulkan;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.GpuRenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.Scene3DRenderer;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.scene3d.Scene3DSnapshot;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.List;

/**
 * {@link RenderBackend} の Vulkan 1.1 向けファサード（G3）。
 * {@link VkSurfaceHost} と {@link GpuRenderBackend} を接続し、GL 版の {@code GlRenderBackend} と
 * 同等の API（フレーム描画・ピクセル読み戻し・Retained 統計・GPU タイミング・検証レイヤエラー集計）を提供する。
 */
public final class VkRenderBackend implements RenderBackend {

    private final VkSurfaceHost host;
    private final GpuRenderBackend gpu;

    public VkRenderBackend(int cssW, int cssH) {
        this(cssW, cssH, 1f, false);
    }

    public VkRenderBackend(int cssW, int cssH, boolean validation) {
        this(cssW, cssH, 1f, validation);
    }

    public VkRenderBackend(int cssW, int cssH, float devicePixelRatio) {
        this(cssW, cssH, devicePixelRatio, false);
    }

    public VkRenderBackend(int cssW, int cssH, float devicePixelRatio, boolean validation) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        this.host = new VkSurfaceHost(validation);
        this.gpu = new GpuRenderBackend(host, cssW, cssH, devicePixelRatio);
    }

    private VkRenderBackend(VkSurfaceHost host, int cssW, int cssH, float devicePixelRatio) {
        this.host = host;
        this.gpu = new GpuRenderBackend(host, cssW, cssH, devicePixelRatio);
    }

    /** 既存 {@link VkContext} および任意の {@code VkSurfaceKHR} 上で Vulkan バックエンドを構築する。 */
    public static VkRenderBackend forSurface(VkContext ctx, boolean ownsContext, long surface,
                                             int cssW, int cssH, float devicePixelRatio,
                                             VkSurfaceHost.WindowCallbacks callbacks) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        int wPx = Math.max(1, Math.round(cssW * devicePixelRatio));
        int hPx = Math.max(1, Math.round(cssH * devicePixelRatio));
        VkSurfaceHost h = new VkSurfaceHost(ctx, ownsContext, surface, wPx, hPx, callbacks);
        return new VkRenderBackend(h, cssW, cssH, devicePixelRatio);
    }


    public VkDevice device() { return host.vkDevice(); }
    public VkSwapchain swapchain() { return host.swapchain(); }
    public int validationErrorCount() { return host.validationErrorCount(); }
    public List<String> validationMessages() { return host.vkDevice().context().validationMessages(); }

    public boolean enableGpuTiming() { return gpu.enableGpuTiming(); }
    public double lastGpuMillis() { return gpu.lastGpuMillis(); }
    public long colorTexture() { return gpu.colorTexture(); }
    public int textureWidth() { return gpu.textureWidth(); }
    public int textureHeight() { return gpu.textureHeight(); }
    public void resize(int cssW, int cssH) { gpu.resize(cssW, cssH, gpu.devicePixelRatio()); }
    /** 大きさと倍率を変える（窓の画面の DPI が変わったとき。スワップチェーンは次の提示で窓の面の大きさへ作り直す）。 */
    public void resize(int cssW, int cssH, float devicePixelRatio) { gpu.resize(cssW, cssH, devicePixelRatio); }
    public void finish() { gpu.finish(); }
    public void waitForRender() { gpu.waitForRender(); }
    public void present() { gpu.present(); }
    public boolean shouldClose() { return gpu.shouldClose(); }
    public void pollEvents() { gpu.pollEvents(); }
    public long windowHandle() { return gpu.windowHandle(); }

    public VkRenderBackend fonts(FontResolver resolver) { gpu.fonts(resolver); return this; }
    public VkRenderBackend images(ImageProvider provider) { gpu.resources().images(provider); return this; }
    public VkRenderBackend clearColor(int argb) { gpu.clearColor(argb); return this; }

    public Scene3DRenderer scene3dRenderer() { return gpu.scene3dRenderer(); }
    public VkRenderBackend maxLayerDepth(int depth) { gpu.maxLayerDepth(depth); return this; } // {@link GpuRenderBackend#maxLayerDepth(int)}
    /** 3D の場面を GPU で描き、事前乗算 ARGB の画素へ読み戻す（照合・書き出し用）。 */
    public Pixmap renderScene3DPixmap(Scene3DSnapshot world, int fboW, int fboH) { return gpu.renderScene3DPixmap(world, fboW, fboH); }
    /** 作業用の層の物理寸法の刻み（{@link GpuRenderBackend#workLayerGrain}。比較の基準）・予算（{@link GpuRenderBackend#workLayerBudget}）・会計（M9-2H）。 */
    public VkRenderBackend workLayerGrain(int px) { gpu.workLayerGrain(px); return this; }
    public VkRenderBackend workLayerBudget(long bytes) { gpu.workLayerBudget(bytes); return this; }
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
    public VkRenderBackend retainLayers(boolean on) { gpu.retainLayers(on); return this; }
    public GpuRenderBackend gpuBackend() { return gpu; }

    @Override public float devicePixelRatio() { return gpu.devicePixelRatio(); }

    @Override
    public com.nishiyu.enderframelib.core.paint.PreparedFrame prepare(com.nishiyu.enderframelib.core.paint.RenderFrame frame) {
        return gpu.prepare(frame);
    }

    @Override
    public void render(com.nishiyu.enderframelib.core.paint.PreparedFrame frame) {
        gpu.render(frame);
    }

    /** 次の準備で描き直しを要るにする（{@link GpuRenderBackend#invalidate}）。 */
    public void invalidate() { gpu.invalidate(); }

    @Override public Pixmap pixmap() { return gpu.pixmap(); }
    @Override public com.nishiyu.enderframelib.core.paint.budget.ResourceAccount account() { return gpu.account(); }
    @Override public void account(com.nishiyu.enderframelib.core.paint.budget.ResourceAccount account) { gpu.account(account); }
    @Override public void reclaim() { gpu.reclaim(); }
    @Override public void close() { gpu.close(); }
}
