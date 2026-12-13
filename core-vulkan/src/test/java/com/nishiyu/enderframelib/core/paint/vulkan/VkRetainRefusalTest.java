package com.nishiyu.enderframelib.core.paint.vulkan;

import com.nishiyu.enderframelib.core.paint.gpu.RetainRefusalCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * M9-2E の番人（Vulkan）: 保つ層の置き場が層割りを拒んだ後の再評価（{@link RetainRefusalCheck}）。GL は {@code GlRetainRefusalTest}、CPU の
 * 背景の不透明性は {@code TranslucentBackdropRefusalTest}。
 */
class VkRetainRefusalTest {
    private static final RetainRefusalCheck.Gpu GPU = b -> ((VkRenderBackend) b).gpuBackend();

    @BeforeEach
    void requireVulkan() {
        try (VkRenderBackend g = new VkRenderBackend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void aFadeToZeroKeepsRetaining() {
        RetainRefusalCheck.aFadeToZeroKeepsRetaining(VkRenderBackend::new, GPU);
    }

    @Test
    void anotherAncestorTransformIsTriedAgain() {
        RetainRefusalCheck.anotherAncestorTransformIsTriedAgain(VkRenderBackend::new, GPU);
    }

    @Test
    void anotherScaleIsTriedOnce() {
        RetainRefusalCheck.anotherScaleIsTriedOnce(VkRenderBackend::new, GPU);
    }

    @Test
    void anotherDocumentIsTriedAgain() {
        RetainRefusalCheck.anotherDocumentIsTriedAgain(VkRenderBackend::new, GPU);
    }
}
