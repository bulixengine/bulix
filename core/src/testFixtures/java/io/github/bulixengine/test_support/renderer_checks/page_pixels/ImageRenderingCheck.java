package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;
import io.github.bulixengine.test_support.page_samples.ImageRenderingSamples;

import java.util.List;

/** BX-397: {@code image-rendering} の画素の取り方が、CPU と同じ（CPU と Chrome の照合は {@code ImageRenderingChromeParityTest}）。 */
public final class ImageRenderingCheck {
    private static final int W = ImageRenderingSamples.CELL * ImageRenderingSamples.COLUMNS;

    private ImageRenderingCheck() { }

    /** 値ごとの画素の取り方。 */
    public static void everyValue(GpuUnderTest gpu) {
        for (float dpr : new float[] {1f, 1.5f}) compare(gpu, dpr, ImageRenderingSamples.cases(dpr));
    }

    /** 拡げた画像の置き場の端（{@code object-fit: contain} の外へはみ出さない）は、混ぜて拡げる既定の画像でも同じ。 */
    public static void smoothImagesAtTheirEdges(GpuUnderTest gpu) {
        for (float dpr : new float[] {1f, 1.5f}) compare(gpu, dpr, ImageRenderingSamples.smooth(ImageRenderingSamples.cases(dpr)));
    }

    /** 大きく拡げた画像の画素の境と端（境に載った点を寄せる量と、標本の歩みの丸めが、画面の 1 画素に届かない）。 */
    public static void stretchedImages(GpuUnderTest gpu) {
        for (float dpr : new float[] {1f, 1.5f}) compare(gpu, dpr, ImageRenderingSamples.stretched());
    }

    private static void compare(GpuUnderTest gpu, float dpr, List<ImageRenderingSamples.Case> cases) {
        int h = ImageRenderingSamples.height(cases.size());
        Pixmap got = ImageRenderingSamples.render(cases, gpu.open(W, h, dpr).clearColor(0xFF000000));
        Pixmap cpu = ImageRenderingSamples.render(cases, new SoftwareRenderBackend(W, h, dpr).clearColor(0xFF000000));
        int over = 0, max = 0;
        StringBuilder where = new StringBuilder();
        for (int y = 0; y < cpu.height(); y++) {
            for (int x = 0; x < cpu.width(); x++) {
                int p = got.get(x, y), q = cpu.get(x, y), m = PixelDifference.channel(p, q);
                max = Math.max(max, m);
                if (m > 2 && over++ < 12) {
                    int cell = Math.round(ImageRenderingSamples.CELL * dpr);
                    where.append("\n").append(cases.get(y / cell * ImageRenderingSamples.COLUMNS + x / cell).name()).append(" (").append(x % cell).append(", ")
                            .append(y % cell).append(") ").append(Integer.toHexString(p)).append(" / ").append(Integer.toHexString(q));
                }
            }
        }
        assertEquals(0, over, gpu.name() + " と CPU の差が 2 を超える画素（最大 " + max + "）" + where);
    }
}
