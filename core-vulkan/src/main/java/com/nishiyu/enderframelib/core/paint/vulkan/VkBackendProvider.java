package com.nishiyu.enderframelib.core.paint.vulkan;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.GpuApiKind;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackendProvider;
import com.nishiyu.enderframelib.core.paint.gpu.HostDevice;

/** Vulkan 1.1 の {@link GpuBackendProvider}（{@code META-INF/services} に登録。Vulkan は FFM で呼ぶ。計画書 §3.8 M6c ⑤）。 */
public final class VkBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "vulkan"; }
    @Override public GpuApiKind api() { return GpuApiKind.VULKAN; }
    @Override public int priority() { return 20; }

    @Override
    public boolean available() {
        return VkContext.loaderAvailable(); // Vulkan のローダ（OS・ドライバが入れる）を FFM で開けるか
    }

    @Override
    public RenderBackend create(Request r) {
        VkRenderBackend b;
        if (r.host() == null) {
            b = new VkRenderBackend(r.widthCss(), r.heightCss(), r.devicePixelRatio());
        } else {
            HostDevice h = r.host();
            if (h.api() != GpuApiKind.VULKAN) {
                throw new IllegalArgumentException("Vulkan 実装へ " + h.api() + " のホストデバイスは渡せない");
            }
            VkContext ctx = VkContext.adopt(h.instance(), h.physicalDevice(), h.device(), h.queueFamily(), h.queue());
            b = VkRenderBackend.forSurface(ctx, true, 0L, r.widthCss(), r.heightCss(), r.devicePixelRatio(), null);
        }
        b.fonts(r.fonts());
        b.images(r.images());
        return b;
    }

    @Override
    public long colorTexture(RenderBackend backend) {
        return ((VkRenderBackend) backend).colorTexture();
    }
}
