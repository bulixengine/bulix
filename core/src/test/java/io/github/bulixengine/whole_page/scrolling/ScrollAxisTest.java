package io.github.bulixengine.whole_page.scrolling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.web.Element;
import org.junit.jupiter.api.Test;

/**
 * 軸ごとに違う {@code overflow}（BX-345 ㉓。WPT css-overflow の text-overflow-030）: 利用者がスクロールできるのは {@code scroll}・{@code auto} の軸だけで、
 * {@code hidden} の軸にはスクロールバーを描かず、ホイール・キー・バーの押下でも動かさない（スクリプトからは動く）。以前は箱に 1 つの印しか無く、
 * {@code overflow-x: hidden; overflow-y: auto} の箱に横のバーが出て、横にも動いた。
 */
class ScrollAxisTest {
    private static final int W = 160, H = 120;

    private static String page(String overflow) {
        return "<style>html,body{margin:0;background:#fff} #s{width:100px;height:80px;" + overflow + "} #c{width:300px;height:400px}</style>"
                + "<div id=s tabindex=0><div id=c></div></div>";
    }

    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f);
        long t = 1000;

        Page(String overflow) {
            view = new StandaloneHost(page(overflow), W, H, FontResolver.FALLBACK);
            settle();
        }

        void settle() {
            for (int i = 0; i < 200; i++) {
                view.frame(t += 16, cpu, true);
                if (view.ui().smoothScrolls().isEmpty()) break;
            }
            view.frame(t += 16, cpu, true);
        }

        int pixel(int x, int y) {
            return cpu.pixmap().pixels()[y * W + x];
        }

        Element box() {
            return view.document().getElementById("s");
        }

        @Override
        public void close() {
            cpu.close();
            view.close();
        }
    }

    /** 横のバーは下の辺（{@code y = 74…77}）、縦のバーは右の辺（{@code x = 94…97}）に沿う。 */
    @Test
    void onlyTheAxesTheUserCanScrollHaveBars() {
        try (Page both = new Page("overflow:auto")) {
            assertNotEquals(0xFFFFFFFF, both.pixel(50, 76), "横のバー");
            assertNotEquals(0xFFFFFFFF, both.pixel(96, 40), "縦のバー");
        }
        try (Page y = new Page("overflow-x:hidden;overflow-y:auto")) {
            assertEquals(0xFFFFFFFF, y.pixel(50, 76), "hidden の軸に横のバーは無い");
            assertNotEquals(0xFFFFFFFF, y.pixel(96, 40), "縦のバー");
        }
        try (Page x = new Page("overflow-x:scroll;overflow-y:hidden")) {
            assertNotEquals(0xFFFFFFFF, x.pixel(50, 76), "横のバー");
            assertEquals(0xFFFFFFFF, x.pixel(96, 40), "hidden の軸に縦のバーは無い");
        }
    }

    @Test
    void theWheelAndKeysMoveOnlyThoseAxes() {
        try (Page p = new Page("overflow-x:hidden;overflow-y:auto")) {
            assertFalse(p.view.input().scrolling().wheel(50, 40, -2, 0), "横には動かない");
            p.box().setScrollLeft(50); // スクリプトからは動く
            p.settle();
            assertTrue(p.view.input().scrolling().wheel(50, 40, -2, -1));
            p.settle();
            assertEquals(50f, p.box().getScrollLeft(), 0.01f, "縦のホイールは、スクリプトが動かした横の位置を変えない");
            assertEquals(30f, p.box().getScrollTop(), 0.01f);
            p.view.mouseMove(50, 40);
            assertTrue(p.view.scroll(0, -1), "減速するホイール");
            p.settle();
            assertEquals(50f, p.box().getScrollLeft(), 0.01f);
            assertEquals(70f, p.box().getScrollTop(), 0.01f);
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode node = (io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode) p.box();
            assertFalse(p.view.input().scrolling().key(node, KeyCodes.RIGHT, false), "横の矢印では動かない");
            assertTrue(p.view.input().scrolling().key(node, KeyCodes.DOWN, false));
            p.settle();
            assertEquals(50f, p.box().getScrollLeft(), 0.01f);
            assertEquals(110f, p.box().getScrollTop(), 0.01f);
        }
    }
}
