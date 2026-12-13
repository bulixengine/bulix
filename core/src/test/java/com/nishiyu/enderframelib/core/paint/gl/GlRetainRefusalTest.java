package com.nishiyu.enderframelib.core.paint.gl;

import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;
import com.nishiyu.enderframelib.core.paint.gpu.RetainRefusalCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * M9-2E の番人（GL）: 保つ層の置き場が層割りを拒んだ後の再評価（{@link RetainRefusalCheck}）。Vulkan は {@code VkRetainRefusalTest}、CPU の
 * 背景の不透明性は {@code TranslucentBackdropRefusalTest}。
 */
class GlRetainRefusalTest {
    private static final RetainRefusalCheck.Gpu GPU = b -> ((GlRenderBackend) b).gpuBackend();

    @BeforeEach
    void requireGl() {
        try (GlRenderBackend g = LwjglGl.backend(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @Test
    void aFadeToZeroKeepsRetaining() {
        RetainRefusalCheck.aFadeToZeroKeepsRetaining(LwjglGl::backend, GPU);
    }

    @Test
    void anotherAncestorTransformIsTriedAgain() {
        RetainRefusalCheck.anotherAncestorTransformIsTriedAgain(LwjglGl::backend, GPU);
    }

    @Test
    void anotherScaleIsTriedOnce() {
        RetainRefusalCheck.anotherScaleIsTriedOnce(LwjglGl::backend, GPU);
    }

    @Test
    void anotherDocumentIsTriedAgain() {
        RetainRefusalCheck.anotherDocumentIsTriedAgain(LwjglGl::backend, GPU);
    }
}
