package com.nishiyu.enderframelib.core.paint.gl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;
import com.nishiyu.enderframelib.core.paint.gpu.PartialRepaintCheck;
import com.nishiyu.enderframelib.core.paint.gpu.ViewportScrollScenes;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * M8-23 の番人を GL で: 文書全体（ビューポート）のスクロールの場面（{@link ViewportScrollScenes}）で、範囲の鋏で描いた画素が毎フレーム全面で
 * 描いた画素と一致し、スクロールした位置の絵が CPU と同じ（固定の帯は留まり、sticky の見出しは貼り付き、絶対配置の箱は動く）。CPU は
 * {@code ViewportScrollTest}、Vulkan は {@code :core-vulkan} の {@code VkViewportScrollTest}。
 */
class GlViewportScrollTest {
    private static final int W = ViewportScrollScenes.W, H = ViewportScrollScenes.H;

    private static void requireGl() {
        try (GlRenderBackend g = LwjglGl.backend(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @Test
    void partialRepaintMatchesAFullRepaintWhileTheViewportScrolls() {
        requireGl();
        for (float dpr : new float[]{1f, 1.5f}) {
            PartialRepaintCheck.script(ViewportScrollScenes.html(), W, H, dpr, ViewportScrollScenes.steps(), LwjglGl::backend);
            // 中身をビューポートの中身の層にできる文書（M8-23 ④）: スクロールしても全面にしない
            java.util.List<String> full = PartialRepaintCheck.script(ViewportScrollScenes.retainedHtml(), W, H, dpr, ViewportScrollScenes.steps(),
                    LwjglGl::backend);
            assertEquals(java.util.List.of(), full, "dpr " + dpr + ": 中身の層を保つ文書のスクロールは全面にしない");
        }
    }

    private static Pixmap render(String html, float scrollY, Supplier<RenderBackend> make) {
        try (RenderBackend be = make.get(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            v.document().scrollTo(0, scrollY);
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
                Pixmap gl = render(html, y, () -> LwjglGl.backend(W, H, 1f));
                assertEquals(0, over(cpu, gl), "scrollY=" + y + ": CPU と GL の差（1 チャンネル 8 超の画素）");
                assertTrue(cpu.get(5, H - 5) == gl.get(5, H - 5) && (cpu.get(5, H - 5) & 0xFFFFFF) == 0x222222, "固定の帯は下に留まる: " + y);
            }
        }
    }
}
