package io.github.bulixengine.vulkan.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ③ を Vulkan で: ぼかした影は形を 2 次元でガウスぼかしした絵（シェーダーの {@code blurredRR} は CPU の
 * {@link SoftShapes#blurredRoundRect} と同じ式）。直角の角の頂点は 1/4 の濃さで、角丸・楕円の角・内側の影も CPU と同じ（OpenGL は {@code GlShadowBlurTest}。
 * 式そのものは {@code BlurredRoundRectTest}）。
 */
class VkShadowBlurTest {
    private static final int W = 360, H = 260, WHITE = 0xFFFFFFFF;

    private static void requireGpu() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    /** 箱から横へ離した黒い影（σ = 10）の、影の形の左上の角の頂点の画素は 1/4 の濃さ（以前の式は 1/2 で、角が濃かった）。 */
    @Test
    void aSharpShadowCornerIsAQuarter() {
        requireGpu();
        String html = page("<div style='position:absolute;left:30px;top:60px;width:100px;height:80px;background:#000;box-shadow:160px 0 20px #000'></div>");
        Pixmap gpu = render(html, VkTestBackends.backend(W, H, 1f).clearColor(WHITE));
        float a = SoftShapes.blurredRoundRect(190.5f, 60.5f, 190, 60, 290, 140, new float[4], new float[4], 10f);
        int want = Math.round(255 * (1 - a)), got = gpu.get(190, 60) & 0xFF;
        assertTrue(Math.abs(got - want) <= 2, "角の頂点の画素 " + got + "（期待 " + want + "）");
        compare(gpu, render(html, new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)), html);
    }

    @Test
    void roundedAndEllipticalShadowsMatchCpu() {
        requireGpu();
        assertMatches("<div style='position:absolute;left:30px;top:40px;width:120px;height:70px;background:#fff;border-radius:24px;"
                + "box-shadow:0 6px 24px rgba(0,0,40,.8)'></div>"
                + "<div style='position:absolute;left:200px;top:40px;width:120px;height:70px;background:#fff;border-radius:10px 36px / 30px 8px;"
                + "box-shadow:4px 4px 18px 3px #036'></div>"
                + "<div style='position:absolute;left:60px;top:160px;width:70px;height:70px;border-radius:50%;background:#f39;"
                + "box-shadow:0 0 40px rgba(255,61,154,.9)'></div>");
    }

    @Test
    void insetShadowsMatchCpu() {
        requireGpu();
        assertMatches("<div style='position:absolute;left:30px;top:30px;width:140px;height:90px;background:#fff;border-radius:40px 10px;"
                + "box-shadow:inset 0 4px 16px rgba(0,0,0,.7)'></div>"
                + "<div style='position:absolute;left:200px;top:30px;width:120px;height:90px;background:#fff;"
                + "box-shadow:inset 10px 10px 20px #036'></div>");
    }

    private static String page(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    private static void assertMatches(String body) {
        String html = page(body);
        compare(render(html, VkTestBackends.backend(W, H, 1f).clearColor(WHITE)), render(html, new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)), body);
    }

    /** 縁の丸めを除いて CPU と一致する（差が 2 を超える画素は 24 まで）。 */
    private static void compare(Pixmap gpu, Pixmap cpu, String what) {
        int over = 0, max = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int p = gpu.get(x, y), q = cpu.get(x, y), m = 0;
                for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs(((p >>> s) & 0xFF) - ((q >>> s) & 0xFF)));
                max = Math.max(max, m);
                if (m > 2) over++;
            }
        }
        assertTrue(over <= 24, "Vulkan と CPU の差 " + max + "（2 を超える画素 " + over + "）: " + what);
    }

    private static Pixmap render(String html, RenderBackend backend) {
        try (backend; StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, backend, true);
            Pixmap c = new Pixmap(W, H);
            System.arraycopy(backend.pixmap().pixels(), 0, c.pixels(), 0, W * H);
            return c;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
