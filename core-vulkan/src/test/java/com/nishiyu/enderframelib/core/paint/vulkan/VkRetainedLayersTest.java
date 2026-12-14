package com.nishiyu.enderframelib.core.paint.vulkan;

import static com.nishiyu.enderframelib.core.paint.gpu.RetainedLayerScenes.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.gpu.PartialRepaintCheck;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * M3g-10 の番人を Vulkan で（層のテクスチャの行の向きが GL と逆）: GPU の描画器が層割りの層をテクスチャで保って描いた画素が、同じフレームを
 * 新しい描画器で全面に描いた画素と毎フレーム全画素で一致し、実際に層を保って写したこと。場面は GL の {@code GpuRetainedLayersTest} と同じ
 * （{@code RetainedLayerScenes}）。
 */
class VkRetainedLayersTest {
    private static void requireVk() {
        try (VkRenderBackend v = new VkRenderBackend(8, 8, 1f)) {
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
        PartialRepaintCheck.check(SKEWED, W, H, 1f, 12, 41, VkRenderBackend::new);
    }

    /** 補間の間だけ保つ層が 0 から入り 0 へ抜けるフレームも全面で描かない（M9-2K。GL の {@code GpuRetainedLayersTest} と同じ）。 */
    @Test
    void layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea() {
        requireVk();
        VkRenderBackend[] first = new VkRenderBackend[1];
        PartialRepaintCheck.script(ENTER_LEAVE, W, H, 1f, enterLeaveSteps(), (w, h, d) -> {
            VkRenderBackend b = new VkRenderBackend(w, h, d);
            if (first[0] == null) first[0] = b;
            return b;
        });
        assertTrue(first[0].gpuBackend().retainedComposites() >= 20, "補間の間に層を保っていない: " + first[0].gpuBackend().retainedComposites());
        assertEquals(1, first[0].gpuBackend().fullFrames(), "保つ層の出入りのフレームを全面で描いた（最初のフレームだけが全面のはず）");
    }

    private static void check(String html, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, W, H, dpr, frames, step, VkRenderBackend::new);
        try (VkRenderBackend vk = new VkRenderBackend(W, H, dpr);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, vk, true);
            long composites = vk.gpuBackend().retainedComposites();
            assertTrue(composites >= frames - 2, "Vulkan が層を保って写していない: " + composites + " / " + frames);
        }
    }
}
