package io.github.bulixengine.test_support.renderer_checks.retained_layers;

import static io.github.bulixengine.test_support.renderer_checks.retained_layers.RetainedLayerScenes.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;

/**
 * BX-296（計画書 §3.5d）: 層割りの層をテクスチャで保って描いた画素が、①同じフレームを新しい描画器で全面に描いた画素と毎フレーム全画素で一致し
 * （範囲で描き直した段・層と、重ね直した範囲の外に残した前のフレームの画素が正しい）、② CPU の描画器が同じ層を保って描いた画素と GPU の許容
 * （{@code GpuBaselineTest} と同じ 1 チャンネル 8）で一致する。どの場面でも、実際に層を保って重ねたことも見る。命令の形（保つ層だけが動くフレームは
 * 中身を描かない）は {@code GpuRetainedLayersRecordingTest}。場面は {@link RetainedLayerScenes}。
 */
public final class RetainedLayersCheck {
    private RetainedLayersCheck() { }

    /** 変形・不透明度・ぼかし（層自身のフィルター）・混合（{@code mix-blend-mode}）の層。 */
    public static void effectsOnTheLayer(GpuUnderTest gpu) {
        check(gpu, STAGE, 1.5f, 24, 37);
        check(gpu, SPIN_BLEND, 1f, 24, 41);
        check(gpu, TINT, 1f, 24, 31);
    }

    /** グループの効果（ぼかし・不透明度）の内側で動く層。 */
    public static void insideGroupEffects(GpuUnderTest gpu) {
        check(gpu, NESTED, 1f, 24, 43);
    }

    /** 重ねる形を受け取れない（斜めの変形の）層割りは層を保たずに描き、絵は全面に描いた絵と一致する。 */
    public static void aShapeThatCannotBeRetained(GpuUnderTest gpu) {
        PartialRepaintCheck.check(SKEWED, W, H, 1f, 16, 41, gpu::open);
    }

    /** CPU の描画器が保つ層と同じ絵。 */
    public static void sameAsTheCpu(GpuUnderTest gpu) {
        for (String html : new String[]{STAGE, SPIN_BLEND, NESTED, TINT}) {
            try (GpuRenderBackend b = gpu.open(W, H, 1f);
                 SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f);
                 StandaloneHost onGpu = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
                 StandaloneHost onCpu = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
                long t = 10_000L;
                for (int i = 0; i < 20; i++) {
                    t += 29;
                    onGpu.frame(t, b, true);
                    onCpu.frame(t, sw, true);
                    PixelDifference.assertClose(b.pixmap(), sw.pixmap(), 8, 0, "フレーム " + i + " の保つ層（" + html.substring(0, 60) + "）");
                }
            }
        }
    }

    /**
     * 補間の間だけ保つ層ができる頁（BX-313K）: 保つ層が 0 から入るフレームと 0 へ抜けるフレームも全面で描かず（以前は入るフレームが根の段の全部、
     * 抜けるフレームが根の全面）、毎フレームの画素が全面に描いた画素と一致する。
     */
    public static void enteringAndLeavingWithAnAnimation(GpuUnderTest gpu) {
        GpuRenderBackend[] first = new GpuRenderBackend[1];
        PartialRepaintCheck.script(ENTER_LEAVE, W, H, 1f, enterLeaveSteps(), (w, h, d) -> {
            GpuRenderBackend b = gpu.open(w, h, d);
            if (first[0] == null) first[0] = b;
            return b;
        });
        assertTrue(first[0].retainedComposites() >= 20, "補間の間に層を保っていない: " + first[0].retainedComposites());
        assertEquals(1, first[0].fullFrames(), "保つ層の出入りのフレームを全面で描いた（最初のフレームだけが全面のはず）");
    }

    /** {@code frames} フレームを範囲で描いた画素が全面に描いた画素と一致し、GPU が層を保って重ねたこと。 */
    private static void check(GpuUnderTest gpu, String html, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, W, H, dpr, frames, step, gpu::open);
        try (GpuRenderBackend b = gpu.open(W, H, dpr);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, b, true);
            long composites = b.retainedComposites();
            assertTrue(composites >= frames - 2, gpu.name() + " が層を保って重ねていない: " + composites + " / " + frames);
            assertTrue(b.retainedLayerBytes() > 0, "保つ層のテクスチャが無い");
        }
    }
}
