package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.core.l4_paint.gpu_renderer.RetainRefusalCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * BX-313E の番人（GL）: 保つ層の置き場が層割りを拒んだ後の再評価（{@link RetainRefusalCheck}）。Vulkan は {@code VkRetainRefusalTest}、CPU の
 * 背景の不透明性は {@code TranslucentBackdropRefusalTest}。
 */
class GlRetainRefusalTest {
    private static final RetainRefusalCheck.Gpu GPU = b -> ((GpuRenderBackend) b);

    @BeforeEach
    void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @Test
    void aFadeToZeroKeepsRetaining() {
        RetainRefusalCheck.aFadeToZeroKeepsRetaining(GpuBackends::gl, GPU);
    }

    @Test
    void anotherAncestorTransformIsTriedAgain() {
        RetainRefusalCheck.anotherAncestorTransformIsTriedAgain(GpuBackends::gl, GPU);
    }

    @Test
    void anotherScaleIsTriedOnce() {
        RetainRefusalCheck.anotherScaleIsTriedOnce(GpuBackends::gl, GPU);
    }

    @Test
    void anotherDocumentIsTriedAgain() {
        RetainRefusalCheck.anotherDocumentIsTriedAgain(GpuBackends::gl, GPU);
    }
}
