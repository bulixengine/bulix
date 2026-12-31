package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ④: 枠線を重ねる表（{@link TableBorders}・{@link TableBorderPaint}。CSS 2.2 §17.6.2）。見えない表と位置指定のセルの 2 件を除き、
 * 直す前のコードでは落ちる（その 2 件は、表が辺の片をまとめて描く新しい描き方の番人。途中の版で WPT visibility-hidden-collapsed-borders・
 * border-collapse-dynamic-oof を落とした）。
 */
class TableBordersTest {
    private static final int W = 200, H = 120;
    private static final int GREEN = 0xFF008000, BLUE = 0xFF0000FF;

    private static int[] render(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            v.frame(1000L, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    /**
     * 隣り合う 2 つのセルの同じ太さの枠線は線種の強い方（solid &gt; dashed）の色で 1 本に描く: 辺の中心の右の側（右のセルの中）も緑。
     * 以前は各セルが自分の色と線種で半分を描き、右の半分は赤の破線だった。
     */
    @Test
    void theStrongerStyleWinsTheWholeEdge() {
        int[] px = render("<table style='border-collapse:collapse'><tr>"
                + "<td style='width:40px;height:40px;border:6px solid #008000'></td>"
                + "<td style='width:40px;height:40px;border:6px dashed #f00'></td></tr></table>");
        // 表の左の枠線の半分 3 + 左のセル（半分 3・padding 1・幅 40・padding 1・半分 3）: 2 つのセルの間の辺の中心は x = 51、幅 6
        for (int y = 12; y < 40; y++) assertEquals(GREEN, px[y * W + 53], "y = " + y);
    }

    /** 行の枠線も重ねる候補（§17.6.2.1）: 太い行の青い枠線が細いセルの赤い枠線に勝ち、表の上の辺は 8px の青。以前は行の枠線を無視した。 */
    @Test
    void rowBordersTakePartInTheConflict() {
        int[] px = render("<table style='border-collapse:collapse'><tr style='border:8px solid #00f'>"
                + "<td style='width:40px;height:40px;border:4px solid #f00'></td></tr></table>");
        assertEquals(BLUE, px[6 * W + 20]);
        assertEquals(BLUE, px[W + 20]);
    }

    /** {@code visibility: hidden} の表は重ねた枠線を描かない（幅は持つ）。勝った枠線を持つ箱が見えなければ、表の層はその片を描かない。 */
    @Test
    void hiddenTablesPaintNoCollapsedBorders() {
        int[] px = render("<table style='border:solid #f00 20px;border-collapse:collapse;width:100px;height:100px;visibility:hidden'>"
                + "<tr><td></td></tr></table>");
        for (int p : px) assertFalse((p & 0x00FF0000) == 0x00FF0000 && (p & 0x0000FF00) == 0, "赤が見える");
    }

    /**
     * セルが位置指定の箱（子のブロックの段に出ない）だけの表も、表が重ねた枠線を描く: 50px の緑の枠線が 100px の赤い地を覆う。表の段の
     * 末尾で描く呼び出しが、ブロックの段の無い表を飛ばしていた途中の版の番人。
     */
    @Test
    void positionedCellsStillGetTheCollapsedBorders() {
        int[] px = render("<div style='width:100px;height:100px;background:#f00'><div style='display:table;border-collapse:collapse;"
                + "border:solid #008000 50px;width:0;height:0'><div style='display:table-cell;position:relative'></div></div></div>");
        for (int y = 0; y < 100; y += 7) for (int x = 0; x < 100; x += 7) assertEquals(GREEN, px[y * W + x], x + "," + y);
    }

    /**
     * rtl の表では列の始めは右: 最初の列（右）のセルの {@code border-left} は 2 つのセルの間の辺。左のセルは表の左の端から始まる。以前は
     * 左右を入れ替えず、最初のセルの左の枠線を表の外の辺として表の左に 5px を持たせた。
     */
    @Test
    void rtlTablesCollapseTheInlineStartSide() {
        float[] b = SpikeView.find(new SpikeView("<html><body style='margin:0'><table dir=rtl style='border-collapse:collapse'><tr>"
                + "<td id=a style='width:20px;border-left:10px solid'></td><td id=b style='width:20px'></td></tr></table></body></html>",
                400, 300).frame(), "b");
        assertNotNull(b);
        assertEquals(0, b[0], 0.05f);
        assertEquals(27, b[2], 0.05f); // 幅 20・padding 2・間の辺の半分 5
    }
}
