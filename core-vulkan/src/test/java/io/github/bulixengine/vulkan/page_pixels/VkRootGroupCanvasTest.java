package io.github.bulixengine.vulkan.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ② を Vulkan で: 主の描画先は透明で消し、根のグループを描いた後に UA の塗りの色を下へ敷く（fx の段 mode 9）。mix-blend-mode は塗りの色と
 * 混ざらず、根へ直に重ねる backdrop-filter の背景には塗りの色が入り、差分の描き直しも初めから描いた絵と同じ（CPU の画素は {@code RootGroupCanvasTest}、GL は {@code GlRootGroupCanvasTest}）。
 */
class VkRootGroupCanvasTest {
    private static final int W = 320, H = 300, WHITE = 0xFFFFFFFF;
    private static final String BLEND = "<style>div{width:200px;height:200px}.green{background:rgba(0,160,0,0.5);mix-blend-mode:soft-light}"
            + ".blue{position:absolute;top:75px;left:75px;background:rgba(0,0,160,0.5)}</style><div class=blue></div><div class=green></div>";
    private static final String MOVER = "<p id=t style='position:absolute;left:230px;top:%dpx;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)'></p>";

    private static void requireGpu() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    @Test
    void rootGroupBlendMatchesCpu() {
        requireGpu();
        assertMatches(BLEND);
    }

    @Test
    void rootBackdropFilterReadsTheCanvasColorLikeCpu() {
        requireGpu();
        assertMatches("<div style='position:absolute;left:50px;top:50px;width:100px;height:100px;backdrop-filter:invert(1)'></div>"
                + "<div style='position:absolute;left:180px;top:20px;width:60px;height:60px;background:rgba(0,0,255,0.5)'></div>");
    }

    /** 差分の描き直し（主の描画先は範囲の中だけ透明で消し、範囲の中へ塗りの色を敷く）の絵は、CPU で初めから描いた絵と同じ。 */
    @Test
    void partialRepaintMatchesCpu() {
        requireGpu();
        String before = page(BLEND + String.format(MOVER, 10)), after = page(BLEND + String.format(MOVER, 120));
        try (RenderBackend gpu = VkTestBackends.backend(W, H, 1f).clearColor(WHITE); StandaloneHost v = new StandaloneHost(before, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, gpu, true);
            ((HtmlElement) v.root().getNodeById("t")).setAttribute("style",
                    "position:absolute;left:230px;top:120px;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)");
            v.frame(10_016L, gpu, true);
            compare(copy(gpu.pixmap()), render(after, new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)), after);
        } catch (Exception e) {
            if (e instanceof RuntimeException r) throw r;
            throw new IllegalStateException(e);
        }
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

    private static Pixmap copy(Pixmap src) {
        Pixmap c = new Pixmap(W, H);
        System.arraycopy(src.pixels(), 0, c.pixels(), 0, W * H);
        return c;
    }

    private static Pixmap render(String html, RenderBackend backend) {
        try (backend; StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, backend, true);
            return copy(backend.pixmap());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
