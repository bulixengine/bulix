package com.nishiyu.enderframelib.core.paint.gl;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;
import com.nishiyu.enderframelib.core.paint.gpu.WorkLayerExtentCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** M9-2H を OpenGL で（手順は {@link WorkLayerExtentCheck}。使う範囲は下の縁に置く。Vulkan は {@code VkWorkLayerExtentTest}）。 */
class GlWorkLayerExtentTest {
    private static final WorkLayerExtentCheck.Maker GL = new WorkLayerExtentCheck.Maker() {
        @Override
        public RenderBackend make(int grain, long budget) {
            GlRenderBackend g;
            try {
                g = LwjglGl.backend(WorkLayerExtentCheck.W, WorkLayerExtentCheck.H, 1f);
            } catch (Throwable t) {
                Assumptions.abort("OpenGL を使えない: " + t);
                return null;
            }
            return g.clearColor(WorkLayerExtentCheck.WHITE).workLayerGrain(grain).workLayerBudget(budget);
        }

        @Override
        public long[] stats(RenderBackend backend) { return ((GlRenderBackend) backend).workLayerStats(); }
    };

    @Test
    void roundedUpLayersMatchExactLayersForEveryEffect() { WorkLayerExtentCheck.roundedUpLayersMatchExactLayers(GL); }

    @Test
    void aWidthSweepMatchesExactLayersEveryFrame() { WorkLayerExtentCheck.aWidthSweepMatchesExactLayers(GL); }

    @Test
    void aBlurNearTheScreenEdgesFollowsTheGaussian() { WorkLayerExtentCheck.aBlurNearTheScreenEdgesFollowsTheGaussian(GL); }

    @Test
    void aRefusedGroupFallsBackToTheCpuWithTheSamePicture() { WorkLayerExtentCheck.aRefusedGroupFallsBackToTheCpu(GL); }
}
