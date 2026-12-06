package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.vulkan.VkContext;
import com.nishiyu.enderframelib.core.paint.vulkan.VkRenderBackend;
import com.nishiyu.enderframelib.core.paint.vulkan.VkSurfaceHost;

/**
 * Win32 の窓の Vulkan の描画先（計画書 §3.8 M6c ⑤）: 窓の {@code VkSurfaceKHR}（{@code VK_KHR_win32_surface}）のスワップチェーンへ、
 * Vulkan の描画器 {@link VkRenderBackend} で描いた絵を出す。Vulkan のローダは FFM で呼び、LWJGL を使わない。コンテキストと面は
 * この描画先が持ち、窓と一緒に閉じる。
 */
final class Win32VkTarget implements PresentTarget {
    private final VkRenderBackend vk;

    private Win32VkTarget(VkRenderBackend vk) {
        this.vk = vk;
    }

    /** {@code window}（中は {@code cssW × cssH} CSS px・倍率 {@code scale}）に Vulkan の描画先を作る。作れなければ投げる（作りかけの物は消す）。 */
    static PresentTarget open(Win32Window window, WindowSpec spec, int cssW, int cssH, float scale) {
        VkContext ctx = VkContext.createForSurface(false, VkContext.win32SurfaceExtensions());
        try {
            long surface = ctx.createWin32Surface(window.moduleHandle(), window.handle()); // 面はコンテキストが持ち、閉じるときに消す
            VkRenderBackend vk = VkRenderBackend.forSurface(ctx, true, surface, cssW, cssH, scale, VkSurfaceHost.WindowCallbacks.NONE);
            vk.clearColor(spec.clearColor());
            if (spec.images() != null) vk.images(spec.images());
            return new Win32VkTarget(vk);
        } catch (RuntimeException | Error e) {
            ctx.close();
            throw e;
        }
    }

    /** Vulkan の描画器（試験と診断用: スワップチェーン・検証の数）。 */
    VkRenderBackend vulkan() {
        return vk;
    }

    @Override
    public Kind kind() {
        return Kind.GPU;
    }

    @Override
    public RenderBackend backend() {
        return vk;
    }

    @Override
    public void resize(int cssW, int cssH, float scale) {
        vk.resize(cssW, cssH, scale);
    }

    @Override
    public void present() {
        vk.present();
    }

    @Override
    public void close() {
        vk.close(); // スワップチェーン・デバイス・面・インスタンスを消す（窓は Win32Window が消す）
    }
}
