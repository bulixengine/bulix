package io.github.bulixengine.whole_page.painting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/**
 * 大きさ 0 の箱（中身が流れの外か、はみ出すだけの箱）も、不透明度・変形・切り抜きを子孫へ渡す（CSS Color 4 §3.2・CSS Transforms 1 §3。
 * 効果と変形は箱の大きさに依らず子孫に掛かる）。以前は自分の節（錨）を大きさのある箱にしか出さず、子孫に何も掛からなかった。
 */
class ZeroSizeEffectBoxPaintTest {
    private static final String CSS = "<style>html,body{margin:0}html{background:#fff}</style>";
    private static final int W = 160, H = 100, HALF_BLUE = 0xFF8080FF, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;
    private static final String SQUARE = "<div style='height:40px;width:40px;background:#00f'></div>";

    @Test
    void theOpacityOfAZeroHeightBoxReachesItsOverflowingChild() {
        int[] px = render(CSS + "<div style='opacity:.5;height:0'>" + SQUARE + "</div>");
        assertNear(HALF_BLUE, px[20 * W + 20], "半透明の青");
    }

    @Test
    void theTransformOfAZeroHeightBoxMovesItsOverflowingChild() {
        int[] px = render(CSS + "<div style='transform:translateX(50px);height:0'>" + SQUARE + "</div>");
        assertEquals(BLUE, px[20 * W + 70], "動いた先に描く");
        assertEquals(WHITE, px[20 * W + 20], "元の位置には描かない");
    }

    @Test
    void theOpacityOfAZeroHeightContainingBlockReachesItsAbsoluteChild() {
        int[] px = render(CSS + "<div style='opacity:.5;position:relative'><div style='position:absolute;left:10px;top:10px;width:40px;"
                + "height:40px;background:#00f'></div></div>");
        assertNear(HALF_BLUE, px[30 * W + 30], "半透明の青");
    }

    @Test
    void theClipPathOfAZeroHeightBoxClipsItsOverflowingChild() {
        int[] px = render(CSS + "<div style='clip-path:inset(0);height:0'>" + SQUARE + "</div>");
        assertEquals(WHITE, px[20 * W + 20], "大きさ 0 の箱の切り抜きは子を全て切る");
    }

    private static void assertNear(int expected, int actual, String what) {
        for (int sh = 0; sh < 32; sh += 8) {
            int e = (expected >>> sh) & 0xFF, a = (actual >>> sh) & 0xFF;
            if (Math.abs(e - a) > 2) assertEquals(Integer.toHexString(expected), Integer.toHexString(actual), what);
        }
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
