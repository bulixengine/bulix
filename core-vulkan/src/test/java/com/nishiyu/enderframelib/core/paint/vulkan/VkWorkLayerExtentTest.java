package com.nishiyu.enderframelib.core.paint.vulkan;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.WorkLayerExtentCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** M9-2H を Vulkan で（手順は {@link WorkLayerExtentCheck}。使う範囲は上の縁に置く。OpenGL は {@code GlWorkLayerExtentTest}）。 */
class VkWorkLayerExtentTest {
    private static final WorkLayerExtentCheck.Maker VK = new WorkLayerExtentCheck.Maker() {
        @Override
        public RenderBackend make(int grain, long budget) {
            requireGpu();
            return new VkRenderBackend(WorkLayerExtentCheck.W, WorkLayerExtentCheck.H, 1f).clearColor(WorkLayerExtentCheck.WHITE)
                    .workLayerGrain(grain).workLayerBudget(budget);
        }

        @Override
        public long[] stats(RenderBackend backend) { return ((VkRenderBackend) backend).workLayerStats(); }
    };

    private static void requireGpu() {
        try (VkRenderBackend v = new VkRenderBackend(8, 8, 1f)) {
            Assumptions.assumeFalse(v.device().context().isCpuDevice(), "Vulkan のデバイスが CPU 上のソフトウェア実装");
        } catch (Throwable t) {
            if (t instanceof org.opentest4j.TestAbortedException a) throw a;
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
