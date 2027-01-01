package io.github.bulixengine.vulkan.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ① を Vulkan で（層のテクスチャの行の向きが GL と逆）: 祖先の切り抜きの中のぼかしと {@code backdrop-filter} の出力が、CPU と同じく
 * 切り抜きの中にだけ重なる（GL は {@code LwjglGlRenderBackendTest}、CPU の画素は {@code AncestorClipEffectsTest}）。
 */
class VkAncestorClipEffectsTest {
    private static final int W = 120, H = 80;

    private static void requireVk() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void backdropInsideAncestorRoundedClipsMatchesCpu() {
        requireVk();
        assertMatches("<div style='position:relative;width:100px;height:50px;padding:5px;border-radius:50px;overflow:hidden;background:#66ccff'>"
                + "<div style='position:relative;width:100%;height:100%;border-radius:6px;overflow:hidden'>"
                + "<div style='width:100%;height:100%;background:rgb(255,127,255)'></div>"
                + "<div style='position:absolute;top:0;right:0;width:100%;height:100%;backdrop-filter:invert(1)'></div></div></div>");
    }

    @Test
    void blurInsideRoundedOverflowClipMatchesCpu() {
        requireVk();
        assertMatches("<div style='position:absolute;left:10px;top:10px;width:60px;height:60px;border-radius:30px;overflow:hidden'>"
                + "<div style='width:60px;height:60px;background:#003366;filter:blur(4px)'></div></div>");
    }

    /** 切り抜きの中のぼかした混合の層を GPU で混ぜる（BX-313G。以前は CPU の層が透明と混ぜて黒い枠になった）。 */
    @Test
    void blendedBlurInsideRoundedOverflowClipMatchesCpu() {
        requireVk();
        assertMatches("<div style='position:absolute;left:10px;top:10px;width:100px;height:60px;border-radius:20px;overflow:hidden;background:#214'>"
                + "<div style='position:absolute;left:20px;top:-4px;width:50px;height:50px;border-radius:50%;"
                + "background:radial-gradient(circle,#f39,rgba(255,51,153,0) 70%);filter:blur(6px);mix-blend-mode:screen'></div></div>");
    }

    /** 透明なページの上で、縁の丸めを除いて CPU と一致する（差が 8 を超える画素は 24 まで）。 */
    private static void assertMatches(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        Pixmap vk = render(html, VkTestBackends.backend(W, H, 1f));
        Pixmap cpu = render(html, new SoftwareRenderBackend(W, H, 1f));
        int over = 0, max = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int p = vk.get(x, y), q = cpu.get(x, y), m = 0;
                for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs(((p >>> s) & 0xFF) - ((q >>> s) & 0xFF)));
                max = Math.max(max, m);
                if (m > 8) over++;
            }
        }
        assertTrue(over <= 24, "Vulkan と CPU の差 " + max + "（8 を超える画素 " + over + "）: " + body);
    }

    private static Pixmap render(String html, RenderBackend backend) {
        try (backend; StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, backend, true);
            Pixmap src = backend.pixmap(), copy = new Pixmap(W, H);
            System.arraycopy(src.pixels(), 0, copy.pixels(), 0, W * H);
            return copy;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
