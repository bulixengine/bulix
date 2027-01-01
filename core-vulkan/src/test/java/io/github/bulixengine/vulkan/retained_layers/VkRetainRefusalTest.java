package io.github.bulixengine.vulkan.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import io.github.bulixengine.core.l4_paint.gpu_renderer.RetainRefusalCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * BX-313E の番人（Vulkan）: 保つ層の置き場が層割りを拒んだ後の再評価（{@link RetainRefusalCheck}）。GL は {@code GlRetainRefusalTest}、CPU の
 * 背景の不透明性は {@code TranslucentBackdropRefusalTest}。
 */
class VkRetainRefusalTest {
    private static final RetainRefusalCheck.Gpu GPU = b -> (GpuRenderBackend) b;

    @BeforeEach
    void requireVulkan() {
        try (GpuRenderBackend g = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void aFadeToZeroKeepsRetaining() {
        RetainRefusalCheck.aFadeToZeroKeepsRetaining(VkTestBackends::backend, GPU);
    }

    @Test
    void anotherAncestorTransformIsTriedAgain() {
        RetainRefusalCheck.anotherAncestorTransformIsTriedAgain(VkTestBackends::backend, GPU);
    }

    @Test
    void anotherScaleIsTriedOnce() {
        RetainRefusalCheck.anotherScaleIsTriedOnce(VkTestBackends::backend, GPU);
    }

    @Test
    void anotherDocumentIsTriedAgain() {
        RetainRefusalCheck.anotherDocumentIsTriedAgain(VkTestBackends::backend, GPU);
    }
}
