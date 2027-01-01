package io.github.bulixengine.vulkan.page_pixels;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.ImageCoverCheck;
import io.github.bulixengine.test_support.renderer_checks.ImageCoverCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-405F を Vulkan で（手順は {@link ImageCoverCheck}）。 */
class VkImageCoverTest {
    private static GpuRenderBackend open(int w, int h, float dpr) {
        try {
            return VkTestBackends.backend(w, h, dpr);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
            return null;
        }
    }

    @Test
    void everyPageLooksTheSame() { ImageCoverCheck.everyPageLooksTheSame(VkImageCoverTest::open); }

    @Test
    void aPageThatEndsInsideAPixelIsLeftAlone() { ImageCoverCheck.aPageThatEndsInsideAPixelIsLeftAlone(VkImageCoverTest::open); }

    @Test
    void everyFrameLooksTheSame() { ImageCoverCheck.everyFrameLooksTheSame(VkImageCoverTest::open); }
}
