package io.github.bulixengine.vulkan.gpu_device;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.vulkan.VkSurfaceHost;

/**
 * 試験の Vulkan の描画器（BX-365A で Vulkan の描画器の包み {@code GpuRenderBackend} を消した代わり）: 自前の文脈の窓の無い面
 * {@link VkSurfaceHost} の上に、エンジンの描画器を載せる（製品の道と同じ {@link GpuBackends#renderer}）。
 */
public final class VkTestBackends {
    private VkTestBackends() {}

    public static GpuRenderBackend backend(int cssW, int cssH) {
        return backend(cssW, cssH, 1f, false);
    }

    public static GpuRenderBackend backend(int cssW, int cssH, float devicePixelRatio) {
        return backend(cssW, cssH, devicePixelRatio, false);
    }

    /** {@code validation} なら検証レイヤを入れた文脈（{@link #device} の文脈で数を読む）。 */
    public static GpuRenderBackend backend(int cssW, int cssH, float devicePixelRatio, boolean validation) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        return GpuBackends.renderer(new VkSurfaceHost(validation), cssW, cssH, devicePixelRatio);
    }

    /** 描画器の Vulkan の装置（描画器はこの試験の工場が作ったもの）。 */
    public static VkDevice device(GpuRenderBackend backend) {
        return ((VkSurfaceHost) backend.surface()).vkDevice();
    }
}
