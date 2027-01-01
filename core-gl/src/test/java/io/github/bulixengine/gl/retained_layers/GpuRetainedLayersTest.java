package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import static io.github.bulixengine.test_support.renderer_checks.RetainedLayerScenes.*;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-296 の番人（計画書 §3.5d。GL）: GPU の描画器が層割りの層をテクスチャで保って描いた画素が、①同じフレームを新しい描画器で全面に描いた画素と
 * 毎フレーム全画素で一致し（範囲で描き直した段・層と、重ね直した範囲の外に残した前のフレームの画素が正しい）、② CPU の描画器が同じ層を保って
 * 描いた画素と GPU の許容（{@code GpuBaselineTest} と同じ 1 チャンネル 8）で一致すること。場面は、変形・不透明度・ぼかし（層自身のフィルター）・
 * 混合（{@code mix-blend-mode}）の層と、グループの効果（ぼかし・不透明度）の内側で動く層。どの場面でも GPU が実際に層を保って重ねたことも見る。
 * 命令の形（保つ層だけが動くフレームは中身を描かない）は {@code GpuRetainedLayersRecordingTest}、Vulkan は {@code VkRetainedLayersTest}。場面は {@link io.github.bulixengine.test_support.renderer_checks.RetainedLayerScenes}。
 */
class GpuRetainedLayersTest {
    private static void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @Test
    void transformOpacityFilterAndBlendLayersMatchAFullRepaint() {
        requireGl();
        check(STAGE, 1.5f, 24, 37);
        check(SPIN_BLEND, 1f, 24, 41);
        check(TINT, 1f, 24, 31);
    }

    /** 重ねる形を受け取れない（斜めの変形の）層割りは層を保たずに描き、絵は全面に描いた絵と一致する。 */
    @Test
    void anUnacceptableLayerFallsBackWithTheSamePixels() {
        requireGl();
        PartialRepaintCheck.check(SKEWED, W, H, 1f, 16, 41, GpuBackends::gl);
    }

    @Test
    void layersInsideGroupEffectsMatchAFullRepaint() {
        requireGl();
        check(NESTED, 1f, 24, 43);
    }

    @Test
    void retainedLayersMatchTheCpuRetainedLayers() {
        requireGl();
        for (String html : new String[]{STAGE, SPIN_BLEND, NESTED, TINT}) {
            try (GpuRenderBackend gl = GpuBackends.gl(W, H);
                 SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f);
                 StandaloneHost a = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
                 StandaloneHost b = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
                long t = 10_000L;
                for (int i = 0; i < 20; i++) {
                    t += 29;
                    a.frame(t, gl, true);
                    b.frame(t, sw, true);
                    int d = maxDiff(sw.pixmap(), gl.pixmap());
                    if (d > 8) fail("フレーム " + i + " で GPU と CPU の保つ層の絵が違う（最大差 " + d + "）: " + html.substring(0, 60));
                }
            }
        }
    }

    /**
     * 補間の間だけ保つ層ができる頁（BX-313K）: 保つ層が 0 から入るフレームと 0 へ抜けるフレームも全面で描かず（以前は入るフレームが根の段の全部、
     * 抜けるフレームが根の全面）、毎フレームの画素が全面に描いた画素と一致する。
     */
    @Test
    void layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea() {
        requireGl();
        GpuRenderBackend[] first = new GpuRenderBackend[1];
        PartialRepaintCheck.script(ENTER_LEAVE, W, H, 1f, enterLeaveSteps(), (w, h, d) -> {
            GpuRenderBackend b = GpuBackends.gl(w, h, d);
            if (first[0] == null) first[0] = b;
            return b;
        });
        assertTrue(first[0].retainedComposites() >= 20, "補間の間に層を保っていない: " + first[0].retainedComposites());
        assertEquals(1, first[0].fullFrames(), "保つ層の出入りのフレームを全面で描いた（最初のフレームだけが全面のはず）");
    }

    /** {@code frames} フレームを範囲で描いた画素が全面に描いた画素と一致し、GPU が層を保って重ねたこと。 */
    private static void check(String html, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, W, H, dpr, frames, step, GpuBackends::gl);
        try (GpuRenderBackend gl = GpuBackends.gl(W, H, dpr);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, gl, true);
            long composites = gl.retainedComposites();
            assertTrue(composites >= frames - 2, "GPU が層を保って重ねていない: " + composites + " / " + frames);
            assertTrue(gl.retainedLayerBytes() > 0, "保つ層のテクスチャが無い");
        }
    }

    private static int maxDiff(Pixmap a, Pixmap b) {
        int max = 0;
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                int p = a.get(x, y), q = b.get(x, y);
                if (p == q) continue;
                for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF)));
            }
        }
        return max;
    }
}
