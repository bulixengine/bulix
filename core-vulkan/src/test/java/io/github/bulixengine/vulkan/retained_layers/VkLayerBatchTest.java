package io.github.bulixengine.vulkan.retained_layers;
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
 * BX-322 ⑦ を Vulkan で（まとめた兄弟の層は 1 つのパスで uniform を替えながら重ねる。Vulkan は結ぶときに uniform を写す）: 重ならない兄弟の
 * 不透明度の層を 1 枚にまとめても、CPU の描画器と同じ絵になる。重なる兄弟・兄弟の中の層と混ぜる子孫が前の兄弟へはみ出す・間に親の項目が
 * ある場面を含む（GL は {@code :core} の {@code GpuLayerBatchTest}）。
 */
class VkLayerBatchTest {
    private static final int W = 320, H = 160;
    private static final String CARD = "<style>.c{position:absolute;width:40px;height:28px;background:#4a8;opacity:.75}"
            + ".c i{position:absolute;left:4px;top:4px;width:14px;height:8px;background:#fd4}</style>";

    private static void requireVk() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    private static String card(int x, int y, String extra, String inner) {
        return "<div class=c style='left:" + x + "px;top:" + y + "px;" + extra + "'><i></i>" + inner + "</div>";
    }

    @Test
    void disjointSiblingLayersMatchCpu() {
        requireVk();
        StringBuilder b = new StringBuilder(CARD);
        for (int i = 0; i < 18; i++) b.append(card(6 + (i % 6) * 50, 6 + (i / 6) * 34, "opacity:" + (0.3 + 0.04 * i), ""));
        assertMatches(b.toString());
    }

    @Test
    void overlappingSiblingLayersMatchCpu() {
        requireVk();
        StringBuilder b = new StringBuilder(CARD);
        for (int i = 0; i < 10; i++) b.append(card(6 + i * 28, 20 + (i % 3) * 9, "opacity:" + (0.4 + 0.05 * i), ""));
        assertMatches(b.toString());
    }

    @Test
    void layersInsideSiblingsReachingThePreviousSiblingMatchCpu() {
        requireVk();
        StringBuilder b = new StringBuilder(CARD + "<style>.o{position:absolute;left:-30px;top:6px;width:40px;height:14px;opacity:.6}"
                + ".o s{display:block;width:40px;height:7px;background:#f0f}"
                + ".x{position:absolute;left:-26px;top:4px;width:34px;height:18px;background:#f80;mix-blend-mode:difference}</style>");
        for (int i = 0; i < 5; i++) b.append(card(10 + i * 50, 20, "", "<div class=o><s></s><s style='background:#0ff'></s></div>"));
        for (int i = 0; i < 5; i++) b.append(card(10 + i * 50, 90, "", "<div class=x></div>"));
        assertMatches(b.toString());
    }

    @Test
    void parentItemsBetweenSiblingLayersMatchCpu() {
        requireVk();
        StringBuilder b = new StringBuilder(CARD);
        for (int i = 0; i < 6; i++) {
            b.append(card(6 + i * 50, 20, "", ""));
            b.append("<div style='position:absolute;left:").append(20 + i * 50).append("px;top:30px;width:30px;height:30px;background:#c33'></div>");
        }
        assertMatches(b.toString());
    }

    /** 不透明度の丸めを除いて CPU と一致する（差が 3 を超える画素が無い）。 */
    private static void assertMatches(String body) {
        String html = "<html><body style='margin:0;background:#2a3b4c'>" + body + "</body></html>";
        Pixmap vk = render(html, VkTestBackends.backend(W, H, 1f));
        Pixmap cpu = render(html, new SoftwareRenderBackend(W, H, 1f));
        int over = 0, max = 0, ax = -1, ay = -1;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int p = vk.get(x, y), q = cpu.get(x, y), m = 0;
                for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs(((p >>> s) & 0xFF) - ((q >>> s) & 0xFF)));
                if (m > max) {
                    max = m;
                    ax = x;
                    ay = y;
                }
                if (m > 3) over++;
            }
        }
        assertTrue(over == 0, "Vulkan と CPU の差 " + max + "（3 を超える画素 " + over + "。位置 " + ax + "," + ay + " Vulkan="
                + (ax < 0 ? "-" : Integer.toHexString(vk.get(ax, ay))) + " CPU=" + (ax < 0 ? "-" : Integer.toHexString(cpu.get(ax, ay))) + "）");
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
