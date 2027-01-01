package io.github.bulixengine.whole_page.painting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 外側のマーカーを描く順（BX-345 ⑯）: マーカーは項目の最初の行の頭のインラインの中身なので、後ろに続く中身（ここでは負の margin で左へ伸ばした
 * inline-block）の下に描く（CSS 2.1 付録 E。WPT css-lists の list-marker-paint-order）。以前はマーカーの層が生成した箱として子の並びの末尾に
 * 置かれ、中身の上に描かれた。
 */
class MarkerPaintOrderTest {
    private static final int W = 320, H = 100;
    private static final int GREEN = 0xFF008000;

    @Test
    void theOutsideMarkerIsPaintedBelowTheContentThatFollowsIt() {
        int[] px = render("<ul style='margin:0;padding-left:100px'><li style='list-style:disc outside;color:black;font:20px/1 monospace'>"
                + "<div><span style='display:inline-block;margin-left:-150px;width:300px;height:60px;background:green'></span></div></li></ul>");
        int green = 0, other = 0;
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 250; x++) {
                if (px[y * W + x] == GREEN) green++;
                else other++;
            }
        }
        assertTrue(green > 0, "緑の箱を描いた");
        assertEquals(0, other, "マーカーは緑の箱の下に隠れる");
    }

    private static int[] render(String body) {
        String html = "<style>html{background:#fff}html,body{margin:0}</style>" + body;
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
