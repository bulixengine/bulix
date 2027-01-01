package io.github.bulixengine.vulkan.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.WorkLayerExtentCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-313H を Vulkan で（手順は {@link WorkLayerExtentCheck}。使う範囲は上の縁に置く。OpenGL は {@code GlWorkLayerExtentTest}）。 */
class VkWorkLayerExtentTest {
    private static final WorkLayerExtentCheck.Maker VK = new WorkLayerExtentCheck.Maker() {
        @Override
        public GpuRenderBackend make(int grain, long budget) {
            requireGpu();
            return VkTestBackends.backend(WorkLayerExtentCheck.W, WorkLayerExtentCheck.H, 1f).clearColor(WorkLayerExtentCheck.WHITE)
                    .workLayerGrain(grain).workLayerBudget(budget);
        }
    };

    private static void requireGpu() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void roundedUpLayersMatchExactLayersForEveryEffect() { WorkLayerExtentCheck.roundedUpLayersMatchExactLayers(VK); }

    @Test
    void aWidthSweepMatchesExactLayersEveryFrame() { WorkLayerExtentCheck.aWidthSweepMatchesExactLayers(VK); }

    @Test
    void aBlurNearTheScreenEdgesFollowsTheGaussian() { WorkLayerExtentCheck.aBlurNearTheScreenEdgesFollowsTheGaussian(VK); }

    @Test
    void aRefusedGroupFallsBackToTheCpuWithTheSamePicture() { WorkLayerExtentCheck.aRefusedGroupFallsBackToTheCpu(VK); }

    @Test
    void theBudgetNeverChangesThePicture() { WorkLayerExtentCheck.theBudgetNeverChangesThePicture(VK); }
}
