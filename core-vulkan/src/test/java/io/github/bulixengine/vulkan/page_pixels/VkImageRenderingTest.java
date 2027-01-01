package io.github.bulixengine.vulkan.page_pixels;

import io.github.bulixengine.test_support.page_samples.ImageRenderingSamples;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.test_support.page_samples.ImageRenderingSamples;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** BX-397: {@code image-rendering} の画素の取り方は、Vulkan でも CPU と同じ（CPU と Chrome の照合は {@code ImageRenderingChromeParityTest}）。 */
class VkImageRenderingTest {
    private static final int W = ImageRenderingSamples.CELL * ImageRenderingSamples.COLUMNS;

    @Test
    void takesTheSamePixelsAsTheCpu() {
        for (float dpr : new float[] {1f, 1.5f}) compare(dpr, ImageRenderingSamples.cases(dpr));
    }

    /** 拡げた画像の置き場の端（{@code object-fit: contain} の外へはみ出さない）は、混ぜて拡げる既定の画像でも同じ。 */
    @Test
    void smoothImagesEndWhereTheCpuEndsThem() {
        for (float dpr : new float[] {1f, 1.5f}) compare(dpr, ImageRenderingSamples.smooth(ImageRenderingSamples.cases(dpr)));
    }

    /** 大きく拡げた画像の画素の境と端（境に載った点を寄せる量と、標本の歩みの丸めが、画面の 1 画素に届かない）。 */
    @Test
    void stretchedImagesKeepTheirBorders() {
        for (float dpr : new float[] {1f, 1.5f}) compare(dpr, ImageRenderingSamples.stretched());
    }

    private static void compare(float dpr, List<ImageRenderingSamples.Case> cases) {
        int h = ImageRenderingSamples.height(cases.size());
        RenderBackend backend;
        try {
            backend = VkTestBackends.backend(W, h, dpr).clearColor(0xFF000000);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
            return;
        }
        Pixmap gpu = ImageRenderingSamples.render(cases, backend);
        Pixmap cpu = ImageRenderingSamples.render(cases, new SoftwareRenderBackend(W, h, dpr).clearColor(0xFF000000));
        int over = 0, max = 0;
        StringBuilder where = new StringBuilder();
        for (int y = 0; y < cpu.height(); y++) {
            for (int x = 0; x < cpu.width(); x++) {
                int p = gpu.get(x, y), q = cpu.get(x, y), m = 0;
                for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs((p >>> s & 0xFF) - (q >>> s & 0xFF)));
                max = Math.max(max, m);
                if (m > 2 && over++ < 12) {
                    int cell = Math.round(ImageRenderingSamples.CELL * dpr);
                    where.append("\n").append(cases.get(y / cell * ImageRenderingSamples.COLUMNS + x / cell).name()).append(" (").append(x % cell).append(", ")
                            .append(y % cell).append(") ").append(Integer.toHexString(p)).append(" / ").append(Integer.toHexString(q));
                }
            }
        }
        assertEquals(0, over, "Vulkan と CPU の差が 2 を超える画素（最大 " + max + "）" + where);
    }
}
