package io.github.bulixengine.vulkan.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ScatteredMotion;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ScatteredMotion;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-276 の番人を Vulkan で（装置が描く命令を鋏の矩形ごとに繰り返す）: 範囲が離れた塊の鋏になる場面（{@link ScatteredMotion}）で、
 * 範囲の鋏で描いた画素と全面に描いた画素が毎フレーム一致する。GL は {@code :core} の {@code GpuPartialRepaintTest}（計画書 §3.8 BX-259 ⑤
 * で {@code :core} から移した）。
 */
class VkPartialRepaintTest {
    @Test
    void scatteredMotionMatchesAFullRepaint() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        PartialRepaintCheck.check(ScatteredMotion.HTML, ScatteredMotion.W, ScatteredMotion.H, 1.5f, 14, 29, VkTestBackends::backend);
    }
}
