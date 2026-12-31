package io.github.bulixengine.vulkan;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.vulkan.gpu_device.VkContext;

/**
 * Vulkan 1.3（FFM）の {@link GpuBackendProvider}（{@code META-INF/services} に登録）。エンジンの文脈は窓なしの {@link VkContext} で、
 * 面はそれを共有するか、ホストの装置を番の中だけ借りるか（BX-398）、自前の文脈を持つ（BX-362C・BX-365A: 面だけを作り、描画器はエンジンが組む）。
 */
public final class VkBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "vulkan"; }
    @Override public GpuApi api() { return GpuApi.VULKAN; }
    @Override public int priority() { return 10; } // 大きいほど先: AUTO は GL（20）の次

    @Override
    public boolean available() {
        return VkContext.loaderAvailable(); // Vulkan のローダ（OS・ドライバが入れる）を FFM で開けるか
    }

    @Override
    public GpuContext openContext() {
        return VkContext.createHeadless(false);
    }

    @Override
    public GpuSurface openSurface(SurfaceRequest r) {
        if (r.host() != null) {
            if (!(r.host() instanceof HostGpu.Vulkan h)) {
                throw new IllegalArgumentException("Vulkan 実装へ " + r.host().api() + " のホストデバイスは渡せない");
            }
            VkContext ctx = VkContext.adopt(h.instance(), h.physicalDevice(), h.device(), h.queueFamily(), h.queue());
            return new VkSurfaceHost(ctx, true, 0L, r.pixelWidth(), r.pixelHeight()); // 借りた装置の包みは面が閉じる（装置は壊さない）
        }
        if (r.shared() != null) {
            if (!(r.shared() instanceof VkContext ctx)) throw new IllegalArgumentException("Vulkan 実装へ " + r.shared().api() + " の装置は渡せない");
            return new VkSurfaceHost(ctx, false, 0L, r.pixelWidth(), r.pixelHeight());
        }
        return new VkSurfaceHost(false);
    }
}
