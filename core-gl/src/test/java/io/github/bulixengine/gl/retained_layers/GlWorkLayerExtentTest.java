package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.WorkLayerExtentCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-313H を OpenGL で（手順は {@link WorkLayerExtentCheck}。使う範囲は下の縁に置く。Vulkan は {@code VkWorkLayerExtentTest}）。 */
class GlWorkLayerExtentTest {
    private static final WorkLayerExtentCheck.Maker GL = new WorkLayerExtentCheck.Maker() {
        @Override
        public GpuRenderBackend make(int grain, long budget) {
            GpuRenderBackend g;
            try {
                g = GpuBackends.gl(WorkLayerExtentCheck.W, WorkLayerExtentCheck.H, 1f);
            } catch (Throwable t) {
                Assumptions.abort("OpenGL を使えない: " + t);
                return null;
            }
            return g.clearColor(WorkLayerExtentCheck.WHITE).workLayerGrain(grain).workLayerBudget(budget);
        }
    };

    @Test
    void roundedUpLayersMatchExactLayersForEveryEffect() { WorkLayerExtentCheck.roundedUpLayersMatchExactLayers(GL); }

    @Test
    void aWidthSweepMatchesExactLayersEveryFrame() { WorkLayerExtentCheck.aWidthSweepMatchesExactLayers(GL); }

    @Test
    void aBlurNearTheScreenEdgesFollowsTheGaussian() { WorkLayerExtentCheck.aBlurNearTheScreenEdgesFollowsTheGaussian(GL); }

    @Test
    void aRefusedGroupFallsBackToTheCpuWithTheSamePicture() { WorkLayerExtentCheck.aRefusedGroupFallsBackToTheCpu(GL); }

    @Test
    void theBudgetNeverChangesThePicture() { WorkLayerExtentCheck.theBudgetNeverChangesThePicture(GL); }
}
