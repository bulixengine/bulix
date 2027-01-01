package io.github.bulixengine.whole_page.box_layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ⓪: インライン水準の箱の {@code position: relative} のずれを描く（CSS 2.2 §9.4.3）。インライン要素の背景と {@code inline-block}・
 * 置換要素は、行に置いた位置からずれの分だけ動いて描かれる（以前はずれを無視して行の位置に描いた。WPT {@code contain-layout-baseline-004}
 * の参照の {@code img}）。
 */
class InlineRelativePaintTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace}html{background:#fff}</style>";
    private static final String G = "background:rgb(0,128,0)";
    private static final int GREEN = 0xFF008000, WHITE = 0xFFFFFFFF, W = 160, H = 80;

    @Test
    void aRelativeInlineBlockIsPaintedAtItsOffset() {
        int[] px = render(CSS + "<div><span style='display:inline-block;width:20px;height:20px;position:relative;left:60px;top:30px;"
                + G + "'></span></div>");
        assertEquals(GREEN, px[40 * W + 70], "ずらした位置 (60, 30) から描く");
        assertEquals(WHITE, px[2 * W + 10], "行の位置 (0, 0) には描かない");
    }

    @Test
    void aRelativeSpanBackgroundIsPaintedAtItsOffset() {
        int[] px = render(CSS + "<div><span style='position:relative;left:50px;top:40px;" + G + "'>&nbsp;&nbsp;</span></div>");
        assertEquals(GREEN, px[50 * W + 55], "ずらした位置から描く");
        assertEquals(WHITE, px[10 * W + 5], "行の位置には描かない");
    }

    @Test
    void anInlineBlockInsideARelativeSpanIsPaintedWithTheSpan() {
        int[] px = render(CSS + "<div><span style='position:relative;left:60px;top:30px'><span style='display:inline-block;width:20px;"
                + "height:20px;" + G + "'></span></span></div>");
        assertEquals(GREEN, px[40 * W + 70], "外側の箱のずれで動く");
        assertEquals(WHITE, px[2 * W + 10]);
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
