package io.github.bulixengine.vulkan.scenes_3d;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.ScenePanelCheck;
import io.github.bulixengine.test_support.renderer_checks.ScenePanelCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213J: 3D の板の中のフォームの操作を Vulkan で描く（{@link ScenePanelCheck}）。 */
class VkScenePanelTest {
    @Test
    void aFormInAPanelLooksLikeTheSoftwarePictureOnEveryFrame() {
        GpuRenderBackend b;
        try {
            b = VkTestBackends.backend(ScenePanelCheck.W, ScenePanelCheck.H, 1f);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan unavailable: " + t);
            return;
        }
        try (b) {
            ScenePanelCheck.run(b);
        }
    }
}
