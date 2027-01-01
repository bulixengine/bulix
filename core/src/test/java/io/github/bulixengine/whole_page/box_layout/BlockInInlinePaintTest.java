package io.github.bulixengine.whole_page.box_layout;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑥: インラインの中のブロック（block-in-inline）の描画の原点。インラインの箱は自分の位置の原点を持たないので、その中のブロック・float・
 * 負の {@code z-index} の箱・段組の列の断片は、インラインの外の最も近い箱を原点に描く（前は原点の無い親を引いて文書の左上から描いた。WPT
 * spanner-in-child-after-parallel-flow-003/004・multicol-span-float-003/004）。負の {@code z-index} の段は重ねの文脈の中の全ての流れの箱より先に
 * 描くので、間のブロックの箱も原点にしない（BX-313C ②。前はブロックの錨を親にして、本文の中の負の z-index の箱を文書の左上から描いた。WPT
 * space-evenly-001 ほか 85 件）。
 */
class BlockInInlinePaintTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace}html{background:#fff}</style>";
    private static final String G = "background:rgb(0,128,0)";
    private static final int GREEN = 0xFF008000, WHITE = 0xFFFFFFFF, W = 160, H = 80;

    private static void assertGreenBoxAt20(String body) {
        int[] px = render(CSS + body);
        assertEquals(GREEN, px[30 * W + 40], "内容ボックスの左上 (20, 20) から描く");
        assertEquals(WHITE, px[5 * W + 5], "文書の左上には描かない");
    }

    @Test
    void aBlockInsideASpanIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<div style='padding:20px'><span><div style='height:20px;width:40px;" + G + "'></div></span></div>");
    }

    @Test
    void aBlockInsideNestedSpansIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<div style='padding:20px'><span><span><div style='height:20px;width:40px;" + G + "'></div></span></span></div>");
    }

    @Test
    void aFloatInsideASpanIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<div style='padding:20px'><span><div style='float:left;height:20px;width:40px;" + G + "'></div></span></div>");
    }

    @Test
    void aNegativeZIndexBoxInsideASpanIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<div style='padding:20px;position:relative;z-index:0'><span><div style='position:relative;z-index:-1;height:20px;width:40px;"
                + G + "'></div></span></div>");
    }

    @Test
    void aNegativeZIndexBoxInsideABlockIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<div style='padding:20px;position:relative;z-index:0'><div><div style='position:relative;z-index:-1;height:20px;width:40px;"
                + G + "'></div></div></div>");
    }

    @Test
    void aNegativeZIndexBoxAfterAParagraphInTheBodyIsPaintedAtItsLayoutPosition() {
        assertGreenBoxAt20("<body style='margin:0 20px'><p style='margin:0;height:20px'></p><div style='position:relative;z-index:-1;height:20px;"
                + "width:40px;" + G + "'></div></body>");
    }

    @Test
    void anAbsoluteNegativeZIndexBoxInsideABlockIsPaintedAtItsStaticPosition() {
        assertGreenBoxAt20("<div style='padding:20px'><div><div style='position:absolute;z-index:-1;height:20px;width:40px;" + G + "'></div></div></div>");
    }

    @Test
    void columnPiecesOfABlockInsideASpanArePaintedInTheirColumns() {
        // 内容の幅 100 の 2 列: 高さ 40 の箱は 20 ずつ (20, 20) と (70, 20) の列へ
        int[] px = render(CSS + "<div style='columns:2;width:100px;column-gap:0;padding:20px'><span><div style='height:40px;" + G + "'></div></span></div>");
        assertEquals(GREEN, px[30 * W + 45], "1 列目");
        assertEquals(GREEN, px[30 * W + 95], "2 列目");
        assertEquals(WHITE, px[5 * W + 5], "文書の左上には描かない");
        assertEquals(WHITE, px[50 * W + 45], "列の高さ 20 より下には描かない");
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
