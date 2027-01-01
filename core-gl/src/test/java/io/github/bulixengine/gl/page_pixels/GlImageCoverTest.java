package io.github.bulixengine.gl.page_pixels;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.ImageCoverCheck;
import io.github.bulixengine.test_support.renderer_checks.ImageCoverCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-405F を OpenGL で（手順は {@link ImageCoverCheck}）。 */
class GlImageCoverTest {
    private static GpuRenderBackend open(int w, int h, float dpr) {
        try {
            return GpuBackends.gl(w, h, dpr);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return null;
        }
    }

    @Test
    void everyPageLooksTheSame() { ImageCoverCheck.everyPageLooksTheSame(GlImageCoverTest::open); }

    @Test
    void aPageThatEndsInsideAPixelIsLeftAlone() { ImageCoverCheck.aPageThatEndsInsideAPixelIsLeftAlone(GlImageCoverTest::open); }

    @Test
    void everyFrameLooksTheSame() { ImageCoverCheck.everyFrameLooksTheSame(GlImageCoverTest::open); }
}
