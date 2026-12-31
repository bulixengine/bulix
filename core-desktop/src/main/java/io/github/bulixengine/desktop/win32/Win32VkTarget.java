package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.vulkan.VkContext;
import io.github.bulixengine.vulkan.VkSurfaceHost;

/**
 * Win32 の窓の Vulkan の面（BX-259 ⑤）: 窓の HWND に VkSurfaceKHR とスワップチェーンを作り、その面をエンジンへ渡す（BX-365A）。
 * 窓は {@link Win32Window} が消す。
 */
final class Win32VkTarget implements PresentTarget {
    private final VkSurfaceHost surface;

    private Win32VkTarget(VkSurfaceHost surface) {
        this.surface = surface;
    }

    static PresentTarget open(Win32Window window, int widthPx, int heightPx) {
        VkContext ctx = VkContext.createForSurface(false, VkContext.win32SurfaceExtensions());
        long vkSurface;
        try {
            vkSurface = ctx.createWin32Surface(window.moduleHandle(), window.handle()); // 面はコンテキストが持ち、閉じるときに消す
        } catch (RuntimeException | Error e) {
            OwnedResources made = new OwnedResources();
            made.own(ctx);
            made.closeAfter(e);
            throw e;
        }
        return new Win32VkTarget(new VkSurfaceHost(ctx, true, vkSurface, widthPx, heightPx, VkSurfaceHost.WindowCallbacks.NONE)); // ctx の持ち主になる
    }

    VkSurfaceHost vulkan() {
        return surface;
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
        surface.close(); // スワップチェーン・デバイス・面・インスタンスを消す（描画器が先に閉じていれば何もしない）
    }
}
