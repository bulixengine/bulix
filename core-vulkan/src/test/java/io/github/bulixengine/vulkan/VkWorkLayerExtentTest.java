package io.github.bulixengine.vulkan;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;

import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.gpu.WorkLayerExtentCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** M9-2H を Vulkan で（手順は {@link WorkLayerExtentCheck}。使う範囲は上の縁に置く。OpenGL は {@code GlWorkLayerExtentTest}）。 */
class VkWorkLayerExtentTest {
    private static final WorkLayerExtentCheck.Maker VK = new WorkLayerExtentCheck.Maker() {
        @Override
        public RenderBackend make(int grain, long budget) {
            requireGpu();
            return VkTestBackends.backend(WorkLayerExtentCheck.W, WorkLayerExtentCheck.H, 1f).clearColor(WorkLayerExtentCheck.WHITE)
                    .workLayerGrain(grain).workLayerBudget(budget);
        }

        @Override
        public long[] stats(RenderBackend backend) { return ((GpuRenderBackend) backend).workLayerStats(); }
    };

    private static void requireGpu() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。M6a-8）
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
}
