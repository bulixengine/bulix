package io.github.bulixengine.vulkan.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static io.github.bulixengine.test_support.renderer_checks.RetainedLayerScenes.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-296 の番人を Vulkan で（層のテクスチャの行の向きが GL と逆）: GPU の描画器が層割りの層をテクスチャで保って描いた画素が、同じフレームを
 * 新しい描画器で全面に描いた画素と毎フレーム全画素で一致し、実際に層を保って写したこと。場面は GL の {@code GpuRetainedLayersTest} と同じ
 * （{@code RetainedLayerScenes}）。
 */
class VkRetainedLayersTest {
    private static void requireVk() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void retainedLayersMatchAFullRepaint() {
        requireVk();
        check(STAGE, 1.5f, 20, 37);
        check(SPIN_BLEND, 1f, 20, 41);
        check(NESTED, 1f, 20, 43);
        check(TINT, 1f, 20, 31);
        PartialRepaintCheck.check(SKEWED, W, H, 1f, 12, 41, VkTestBackends::backend);
    }

    /** 補間の間だけ保つ層が 0 から入り 0 へ抜けるフレームも全面で描かない（BX-313K。GL の {@code GpuRetainedLayersTest} と同じ）。 */
    @Test
    void layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea() {
        requireVk();
        GpuRenderBackend[] first = new GpuRenderBackend[1];
        PartialRepaintCheck.script(ENTER_LEAVE, W, H, 1f, enterLeaveSteps(), (w, h, d) -> {
            GpuRenderBackend b = VkTestBackends.backend(w, h, d);
            if (first[0] == null) first[0] = b;
            return b;
        });
        assertTrue(first[0].retainedComposites() >= 20, "補間の間に層を保っていない: " + first[0].retainedComposites());
        assertEquals(1, first[0].fullFrames(), "保つ層の出入りのフレームを全面で描いた（最初のフレームだけが全面のはず）");
    }

    private static void check(String html, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, W, H, dpr, frames, step, VkTestBackends::backend);
        try (GpuRenderBackend vk = VkTestBackends.backend(W, H, dpr);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, vk, true);
            long composites = vk.retainedComposites();
            assertTrue(composites >= frames - 2, "Vulkan が層を保って写していない: " + composites + " / " + frames);
        }
    }
}
