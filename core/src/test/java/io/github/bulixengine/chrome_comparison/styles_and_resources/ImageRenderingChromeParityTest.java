package io.github.bulixengine.chrome_comparison.styles_and_resources;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.test_support.page_samples.ImageRenderingSamples;
import io.github.bulixengine.api.html.HTMLElement;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code image-rendering}: 画面の画素が画像のどの画素を取るかと、受け付ける値を、実機の Chrome で測った表（{@link ImageRenderingSamples}）と照合する（BX-397）。 */
class ImageRenderingChromeParityTest {

    @Test
    void everyPixelTakesTheSameSourcePixelAsChrome() {
        for (float dpr : new float[] {1f, 1.5f}) compare(dpr);
    }

    private static void compare(float dpr) {
        List<ImageRenderingSamples.Case> cases = ImageRenderingSamples.cases(dpr);
        assertTrue(cases.size() >= 60, "表の組が少ない: " + cases.size());
        Pixmap p = ImageRenderingSamples.render(cases, new SoftwareRenderBackend(ImageRenderingSamples.CELL * ImageRenderingSamples.COLUMNS,
                ImageRenderingSamples.height(cases.size()), dpr).clearColor(0xFF000000));
        List<String> failures = new ArrayList<>();
        for (int i = 0; i < cases.size(); i++) {
            String got = ImageRenderingSamples.taken(p.pixels(), p.width(), i, dpr), want = cases.get(i).taken();
            if (!same(want.split(" "), got.split(" "))) failures.add(cases.get(i).name() + "\n    Chrome " + want + "\n    here   " + got);
        }
        assertEquals(0, failures.size(), "細かさ " + dpr + " の " + cases.size() + " 組のうち " + failures.size() + " 組が違う\n" + String.join("\n", failures));
    }

    /** 縁の、画素の一部だけを覆う所（{@code ?}）は比べない。 */
    private static boolean same(String[] want, String[] got) {
        for (int k = 0; k < 2; k++) {
            for (int i = 0; i < Math.max(want[k].length(), got[k].length()); i++) {
                char a = i < want[k].length() ? want[k].charAt(i) : '.', b = i < got[k].length() ? got[k].charAt(i) : '.';
                if (a != b && a != '?' && b != '?') return false;
            }
        }
        return true;
    }

    /** {@code -webkit-optimize-contrast} だけは、標準に無いので受けない。 */
    @Test
    void acceptsTheSameValuesAsChrome() throws IOException {
        int rows = 0;
        try (View v = BulixEngine.html("<div id=d></div>").size(10, 10).build()) {
            HTMLElement d = (HTMLElement) v.window().getDocument().getElementById("d");
            for (String line : Files.readAllLines(Path.of("core/src/test/resources/chrome_comparison/activation/chrome-image-rendering.txt"))) {
                String[] c = line.split("\t");
                if (!c[0].equals("value") || c[1].startsWith("-webkit-")) continue;
                rows++;
                d.getStyle().setProperty("image-rendering", "");
                d.getStyle().setProperty("image-rendering", c[1]);
                String set = d.getStyle().getPropertyValue("image-rendering");
                assertEquals(c[2], (set.isEmpty() ? "-" : set) + " " + v.window().getComputedStyle(d).getPropertyValue("image-rendering"), c[1]);
            }
        }
        assertEquals(9, rows);
    }
}
