package io.github.bulixengine.core.paint.vulkan;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gpu.GpuApiKind;
import io.github.bulixengine.core.paint.gpu.GpuBackendProvider;
import io.github.bulixengine.core.paint.gpu.GpuDevice;
import io.github.bulixengine.core.paint.gpu.HostDevice;

/** Vulkan 1.1 の {@link GpuBackendProvider}（{@code META-INF/services} に登録。Vulkan は FFM で呼ぶ。計画書 §3.8 M6c ⑤）。 */
public final class VkBackendProvider implements GpuBackendProvider {
    @Override public String id() { return "vulkan"; }
    @Override public GpuApiKind api() { return GpuApiKind.VULKAN; }
    @Override public int priority() { return 20; }

    @Override
    public boolean available() {
        return VkContext.loaderAvailable(); // Vulkan のローダ（OS・ドライバが入れる）を FFM で開けるか
    }

    /** エンジンの装置: 窓の無い Vulkan 1.1 のコンテキスト（{@link VkContext} がそのまま装置。ビューの描画器はキューの鍵で送出を直列にする）。 */
    @Override
    public GpuDevice openDevice() {
        return VkContext.createHeadless(false);
    }

    @Override
    public RenderBackend create(Request r) {
        VkRenderBackend b;
        if (r.host() == null && r.shared() != null) {
            if (!(r.shared() instanceof VkContext ctx)) throw new IllegalArgumentException("Vulkan 実装へ " + r.shared().api() + " の装置は渡せない");
            b = VkRenderBackend.forSurface(ctx, false, 0L, r.widthCss(), r.heightCss(), r.devicePixelRatio(), null);
        } else if (r.host() == null) {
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
