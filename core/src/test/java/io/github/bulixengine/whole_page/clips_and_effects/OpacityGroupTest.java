package io.github.bulixengine.whole_page.clips_and_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 不透明度の箱を 1 枚の層にまとめるか（BX-322）は、部分木が同じ画素を 2 度塗りうるかで決める（BX-399C）。命令が 1 つでも、文字は字どうしが重なり、
 * {@code backdrop-filter} は箱の下へ背景を貼るので、不透明度を項目に掛けると重なりが濃くなる。以前は背景の無い箱も透明な四角の命令を持ち、
 * 数が 2 になることで偶然に層を開いていた（四角の無い大きさ 0 の箱では、文字の重なりが濃くなった）。
 */
class OpacityGroupTest {
    private static final int W = 240, H = 120;
    private static final String BASE = "<style>html,body{margin:0}html{background:#fff}</style>";

    /** 字を詰めて重ねた文字の、不透明度 0.5 の箱: 重なりも 50% の黒のまま。 */
    @Test
    void overlappingLettersAreFadedOnce() {
        assertFadedOnce("opacity:.5");
    }

    /** 高さ 0 の箱（自分を描かない）でも同じ。 */
    @Test
    void overlappingLettersOfAZeroHeightBoxAreFadedOnce() {
        assertFadedOnce("opacity:.5;height:0");
    }

    private static void assertFadedOnce(String style) {
        int[] px = render(BASE + "<div style='" + style + ";font-size:60px;line-height:1;letter-spacing:-.4em;white-space:nowrap'>MMMMM</div>");
        int darkest = 255;
        for (int p : px) darkest = Math.min(darkest, p & 0xff);
        assertTrue(darkest >= 126, "字の重なりが濃くなった: " + darkest);
        assertTrue(darkest <= 130, "文字を描いていない: " + darkest);
    }

    /** 不透明度の箱の中の、自分は何も塗らない {@code backdrop-filter} の箱: 親の背景の影が、親と同じ濃さで現れる。 */
    @Test
    void aBackdropFilterInsideAFadedBoxReadsTheGroup() {
        int[] px = render(BASE + "<div style='opacity:.5;width:50px;height:100px;background:#080'>"
                + "<div style='width:100px;height:100px;backdrop-filter:drop-shadow(50px 0 0 #080)'></div></div>");
        assertEquals(Integer.toHexString(px[50 * W + 25]), Integer.toHexString(px[50 * W + 75]), "影の濃さが親の背景と違う");
        assertTrue((px[50 * W + 25] & 0xff) < 160, "親の背景を描いていない");
    }

    private static int[] render(String html) {
        try (StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }
    }
}
