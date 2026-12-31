package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.gl.GlSurface;
import io.github.bulixengine.platform.gpu.ForwardingGpuSurface;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.vulkan.VkContext;
import io.github.bulixengine.vulkan.VkSurfaceHost;

/**
 * Wayland の窓の GPU の描画先（計画書 §3.8 BX-258 ③）: EGL の OpenGL か Vulkan のスワップチェーンの面をエンジンへ渡す（BX-365A: 描画器はエンジンが面の上に
 * 組む）。提示の前に窓の飾り（Vulkan は題の棒の帯。GL は {@link EglPlatform#swapBuffers}）と commit の前の求めを済ませ、見えない窓は
 * 面に絵を渡さない（渡すと窓が出る。描いた画素は描画器から読める）。窓の面は {@link WaylandWindow} が消す。
 */
final class WaylandGpuTarget implements PresentTarget {
    private final WaylandWindow window;
    private final VkSurfaceHost vulkan;
    private final EglPlatform egl;
    private final GpuSurface surface;
    private long bandDrawn = -1;
    /** 最後に出した中身（{@link #represent} が枠だけを替えて出し直す。描画器は大きさを変えると同じ流れで描いて出し直す）。 */
    private GpuTexture lastTarget;
    private int lastW, lastH;

    private WaylandGpuTarget(WaylandWindow window, GpuSurface inner, VkSurfaceHost vulkan, EglPlatform egl) {
        this.window = window;
        this.vulkan = vulkan;
        this.egl = egl;
        this.surface = new ForwardingGpuSurface(inner) {
            @Override
            public void present(GpuTexture colorTarget, int width, int height) {
                lastTarget = colorTarget;
                lastW = width;
                lastH = height;
                if (!WaylandGpuTarget.this.window.shown()) return;
                if (WaylandGpuTarget.this.vulkan != null) beforeVulkanPresent();
                super.present(colorTarget, width, height);
            }

            @Override
            public void close() {
                lastTarget = null; // 描画器が閉じた後は出し直さない
                super.close();
            }
        };
    }

    static WaylandGpuTarget gl(WaylandWindow window, Egl egl) {
        OwnedResources undo = new OwnedResources();
        undo.own(egl.backToCurrent());
        try {
            EglPlatform platform = new EglPlatform(window, egl);
            return new WaylandGpuTarget(window, new GlSurface(platform), null, platform); // 面が platform の持ち主（作れなければ消す）
        } catch (RuntimeException | Error e) {
            undo.closeAfter(e);
            throw e;
        }
    }

    static WaylandGpuTarget vulkan(WaylandWindow window, long wlDisplay, int widthPx, int heightPx) {
        VkContext ctx = VkContext.createForSurface(false, VkContext.waylandSurfaceExtensions());
        long vkSurface;
        try {
            vkSurface = ctx.createWaylandSurface(wlDisplay, window.surface()); // 面はコンテキストが持ち、閉じるときに消す
        } catch (RuntimeException | Error e) {
            OwnedResources made = new OwnedResources();
            made.own(ctx);
            made.closeAfter(e);
            throw e;
        }
        VkSurfaceHost host = new VkSurfaceHost(ctx, true, vkSurface, widthPx, heightPx, VkSurfaceHost.WindowCallbacks.NONE); // ctx の持ち主になる
        return new WaylandGpuTarget(window, host, host, null);
    }

    /** 題の棒の帯をスワップチェーンへ渡し、commit の前の求めを済ませる。 */
    private void beforeVulkanPresent() {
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
    }

    /** 中身を描き替えずに、最後の中身と今の枠を出し直す（まだ出していなければ何もしない）。 */
    void represent() {
        if (lastTarget != null) surface.present(lastTarget, lastW, lastH);
    }

    VkSurfaceHost vulkan() {
        return vulkan;
    }

    EglPlatform egl() {
        return egl;
    }

    @Override
    public Kind kind() {
        return Kind.GPU;
    }

    @Override
    public GpuSurface surface() {
        return surface;
    }

    @Override
    public void close() {
        surface.close(); // GL の物・コンテキスト・EGL の窓の面か、スワップチェーン・デバイス・面・インスタンスを消す（2 度目は何もしない）
    }
}
