package com.nishiyu.enderframelib.core.paint.vulkan;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
 * M8-23 の番人を Vulkan で: 文書全体（ビューポート）のスクロールの場面（{@link ViewportScrollScenes}）で、範囲の鋏で描いた画素が毎フレーム全面で
 * 描いた画素と一致し、スクロールした位置の絵が CPU・GL・Vulkan の 3 者で同じ。CPU は {@code :core} の {@code ViewportScrollTest}、GL は
 * {@code GlViewportScrollTest}。
 */
class VkViewportScrollTest {
    private static final int W = ViewportScrollScenes.W, H = ViewportScrollScenes.H;

    private static void requireVk() {
        try (VkRenderBackend v = new VkRenderBackend(8, 8, 1f)) {
            Assumptions.assumeFalse(v.device().context().isCpuDevice(), "Vulkan のデバイスが CPU 上のソフトウェア実装");
        } catch (Throwable t) {
            if (t instanceof org.opentest4j.TestAbortedException a) throw a;
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void partialRepaintMatchesAFullRepaintWhileTheViewportScrolls() {
        requireVk();
        for (float dpr : new float[]{1f, 1.5f}) {
            PartialRepaintCheck.script(ViewportScrollScenes.html(), W, H, dpr, ViewportScrollScenes.steps(), VkRenderBackend::new);
        }
    }

    private static Pixmap render(float scrollY, Supplier<RenderBackend> make) {
        try (RenderBackend be = make.get(); StandaloneHost v = new StandaloneHost(ViewportScrollScenes.html(), W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            v.document().scrollTo(0, scrollY);
            v.frame(10_016L, be, true);
            return be.pixmap().copy();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 1 チャンネルの差が 8 を超える画素の数。 */
    private static int over(Pixmap a, Pixmap b) {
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
    void cpuGlAndVulkanAgreeOnScrolledFrames() {
        requireVk();
        for (float y : new float[]{0f, 333f, 1234f, 99_999f}) {
            Pixmap cpu = render(y, () -> new SoftwareRenderBackend(W, H, 1f));
            Pixmap gl = render(y, () -> LwjglGl.backend(W, H, 1f));
            Pixmap vk = render(y, () -> new VkRenderBackend(W, H, 1f));
            assertEquals(0, over(cpu, vk), "scrollY=" + y + ": CPU と Vulkan の差（1 チャンネル 8 超の画素）");
            assertEquals(0, over(gl, vk), "scrollY=" + y + ": GL と Vulkan の差");
        }
    }
}
