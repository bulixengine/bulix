package com.nishiyu.enderframelib.desktop.wayland;

import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;
import com.nishiyu.enderframelib.core.paint.vulkan.VkContext;
import com.nishiyu.enderframelib.core.paint.vulkan.VkRenderBackend;
import com.nishiyu.enderframelib.core.paint.vulkan.VkSurfaceHost;

/**
 * Wayland の窓の GPU の描画先（計画書 §3.8 M6j ③）: GL（{@link EglPlatform} の上の {@link GlRenderBackend}）か Vulkan（窓の面の
 * {@code VK_KHR_wayland_surface} のスワップチェーンへ出す {@link VkRenderBackend}）で窓の面へ直に描く。LWJGL を使わない。どちらも窓の面の
 * 大きさは中身＋自前の枠の題の棒で、題の棒の画素は表へ出す前に上の帯へ写す（GL は {@link EglPlatform}、Vulkan はスワップチェーンの
 * {@code topBand}）。表へ出す commit には窓の倍率と描く拍の求めを載せる（{@link WaylandWindow#beforeCommit()}）。窓と一緒に閉じる。
 */
final class WaylandGpuTarget implements PresentTarget {
    private final WaylandWindow window;
    private final RenderBackend backend;
    private final VkRenderBackend vulkan;
    private final EglPlatform egl;
    /** Vulkan の帯へ最後に送った題の棒の描いた回。 */
    private long bandDrawn = -1;

    private WaylandGpuTarget(WaylandWindow window, RenderBackend backend, VkRenderBackend vulkan, EglPlatform egl) {
        this.window = window;
        this.backend = backend;
        this.vulkan = vulkan;
        this.egl = egl;
    }

    /** {@code window}（中は {@code cssW × cssH} CSS px・倍率 {@code scale}）に GL の描画先を作る。作れなければ投げる（作りかけの物は消す）。 */
    static WaylandGpuTarget gl(WaylandWindow window, Egl egl, WindowSpec spec, int cssW, int cssH, float scale) {
        EglPlatform platform = new EglPlatform(window, egl);
        GlRenderBackend gl;
        try {
            gl = new GlRenderBackend(platform, cssW, cssH, scale);
        } catch (RuntimeException | Error e) {
            platform.close();
            throw e;
        }
        gl.clearColor(spec.clearColor());
        if (spec.images() != null) gl.images(spec.images());
        return new WaylandGpuTarget(window, gl, null, platform);
    }

    /** {@code window} に Vulkan の描画先を作る。作れなければ投げる（作りかけの物は消す）。 */
    static WaylandGpuTarget vulkan(WaylandWindow window, long wlDisplay, WindowSpec spec, int cssW, int cssH, float scale) {
        VkContext ctx = VkContext.createForSurface(false, VkContext.waylandSurfaceExtensions());
        try {
            long surface = ctx.createWaylandSurface(wlDisplay, window.surface()); // 面はコンテキストが持ち、閉じるときに消す
            VkRenderBackend vk = VkRenderBackend.forSurface(ctx, true, surface, cssW, cssH, scale, VkSurfaceHost.WindowCallbacks.NONE);
            vk.clearColor(spec.clearColor());
            if (spec.images() != null) vk.images(spec.images());
            return new WaylandGpuTarget(window, vk, vk, null);
        } catch (RuntimeException | Error e) {
            ctx.close();
            throw e;
        }
    }

    /** Vulkan の描画器（Vulkan の描画先でなければ null。試験と診断用）。 */
    VkRenderBackend vulkan() {
        return vulkan;
    }

    /** GL の窓の口（GL の描画先でなければ null。試験と診断用）。 */
    EglPlatform egl() {
        return egl;
    }

    @Override
    public Kind kind() {
        return Kind.GPU;
    }

    @Override
    public RenderBackend backend() {
        return backend;
    }

    @Override
    public void resize(int cssW, int cssH, float scale) {
        if (backend instanceof GlRenderBackend gl) gl.resize(cssW, cssH, scale);
        else vulkan.resize(cssW, cssH, scale);
    }

    @Override
    public void present() {
        if (!window.shown()) return; // 見えない窓は面に絵を渡さない（渡すと窓が出る。描いた画素は描画器から読める）
        if (backend instanceof GlRenderBackend gl) {
            gl.present(); // 帯と commit の前の求めは EglPlatform#swapBuffers
            return;
        }
        WaylandFrame frame = window.frame();
        WaylandTitleBar title = frame != null ? frame.title() : null;
        if (title == null || title.pixels() == null) {
            if (bandDrawn != -1) vulkan.swapchain().topBand(null, 0, 0);
            bandDrawn = -1;
        } else if (title.drawn() != bandDrawn) {
            vulkan.swapchain().topBand(title.pixels(), title.pixelWidth(), title.pixelHeight());
            bandDrawn = title.drawn();
        }
        window.beforeCommit();
        vulkan.present();
    }

    @Override
    public void close() {
        if (backend instanceof GlRenderBackend gl) gl.close(); // GL の物・コンテキスト・EGL の窓の面を消す
        else vulkan.close(); // スワップチェーン・デバイス・面・インスタンスを消す（窓の面は WaylandWindow が消す）
    }
}
