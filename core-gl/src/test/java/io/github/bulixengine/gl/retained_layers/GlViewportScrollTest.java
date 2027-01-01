package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ViewportScrollScenes;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ViewportScrollScenes;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-356 の番人を GL で: 文書全体（ビューポート）のスクロールの場面（{@link ViewportScrollScenes}）で、範囲の鋏で描いた画素が毎フレーム全面で
 * 描いた画素と一致し、スクロールした位置の絵が CPU と同じ（固定の帯は留まり、sticky の見出しは貼り付き、絶対配置の箱は動く）。CPU は
 * {@code ViewportScrollTest}、Vulkan は {@code :core-vulkan} の {@code VkViewportScrollTest}。
 */
class GlViewportScrollTest {
    private static final int W = ViewportScrollScenes.W, H = ViewportScrollScenes.H;

    /** GL が使えなければ中断する。返すのは 1 チャンネルに許す丸めの差（CPU で動く Mesa の GL は 1、GPU は 0）。 */
    private static int requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            String renderer = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
            return renderer != null && (renderer.contains("llvmpipe") || renderer.contains("softpipe")) ? 1 : 0;
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return 0;
        }
    }

    @Test
    void partialRepaintMatchesAFullRepaintWhileTheViewportScrolls() {
        int rounding = requireGl();
        for (float dpr : new float[]{1f, 1.5f}) {
            PartialRepaintCheck.script(ViewportScrollScenes.html(), W, H, dpr, ViewportScrollScenes.steps(), GpuBackends::gl, rounding);
            // 中身をビューポートの中身の層にできる文書（BX-356 ④）: スクロールしても全面にしない
            java.util.List<String> full = PartialRepaintCheck.script(ViewportScrollScenes.retainedHtml(), W, H, dpr, ViewportScrollScenes.steps(),
                    GpuBackends::gl, rounding);
            assertEquals(java.util.List.of(), full, "dpr " + dpr + ": 中身の層を保つ文書のスクロールは全面にしない");
        }
    }

    private static Pixmap render(String html, float scrollY, Supplier<RenderBackend> make) {
        try (RenderBackend be = make.get(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            v.document().getDefaultView().scrollTo(0, scrollY);
            v.frame(10_016L, be, true);
            return be.pixmap().copy();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 1 チャンネルの差が 8 を超える画素の数。 */
    static int over(Pixmap a, Pixmap b) {
        int over = 0;
        int[] pa = a.pixels(), pb = b.pixels();
        for (int i = 0; i < pa.length; i++) {
            int m = 0;
            for (int s = 0; s < 32; s += 8) m = Math.max(m, Math.abs(((pa[i] >>> s) & 0xFF) - ((pb[i] >>> s) & 0xFF)));
            if (m > 8) over++;
        }
        return over;
    }

    @Test
    void scrolledFramesAgreeWithTheCpu() {
        requireGl();
        for (String html : new String[]{ViewportScrollScenes.html(), ViewportScrollScenes.retainedHtml()}) {
            for (float y : new float[]{0f, 333f, 1234f, 99_999f}) {
                Pixmap cpu = render(html, y, () -> new SoftwareRenderBackend(W, H, 1f));
                Pixmap gl = render(html, y, () -> GpuBackends.gl(W, H, 1f));
                assertEquals(0, over(cpu, gl), "scrollY=" + y + ": CPU と GL の差（1 チャンネル 8 超の画素）");
                assertTrue(cpu.get(5, H - 5) == gl.get(5, H - 5) && (cpu.get(5, H - 5) & 0xFFFFFF) == 0x222222, "固定の帯は下に留まる: " + y);
            }
        }
    }
}
