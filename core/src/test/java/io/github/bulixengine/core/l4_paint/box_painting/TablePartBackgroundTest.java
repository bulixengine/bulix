package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-310 ④: 行・行グループの背景はセルの中だけ（{@link TablePartBackground}。CSS 2.2 §17.5.1）。間隔 0 の表と block になった行グループの
 * 2 件を除き、直す前のコードでは落ちる（その 2 件は番人: セルが行を覆うときに箱いっぱいの 1 枚で描く足切りと、{@code display} の値ではなく
 * 整形の箱の種類で行を選ぶこと。途中の版で WPT left-applies-to-002・float-applies-to-001 ほか 16 本を落とした）。
 */
class TablePartBackgroundTest {
    private static final int W = 200, H = 120;
    private static final int RED = 0xFFFF0000, LIME = 0xFF00FF00;

    private static int[] render(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            v.frame(1000L, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    private static int at(int[] px, int x, int y) {
        return px[y * W + x];
    }

    /** 分離した表のセルの間隔（横 10px）には行の背景を描かず、表の背景が見える。以前は行の箱いっぱいに塗った（WPT table-backgrounds-bs-row-001）。 */
    @Test
    void rowBackgroundsStayInsideTheCells() {
        int[] px = render("<table style='border-spacing:10px;background:#0f0'><tr style='background:#f00'>"
                + "<td style='width:40px;height:40px;padding:0'>a</td><td style='width:40px;padding:0'>b</td></tr></table>");
        assertEquals(RED, at(px, 30, 30));
        assertEquals(LIME, at(px, 55, 30));
        assertEquals(RED, at(px, 80, 30));
    }

    /** 行グループの背景も同じ: 行の間の縦の間隔には描かない。 */
    @Test
    void rowGroupBackgroundsSkipTheRowSpacing() {
        int[] px = render("<table style='border-spacing:10px;background:#0f0'><tbody style='background:#f00'>"
                + "<tr><td style='width:40px;height:20px;padding:0'>a</td></tr><tr><td style='height:20px;padding:0'>b</td></tr></tbody></table>");
        assertEquals(RED, at(px, 30, 20));
        assertEquals(LIME, at(px, 30, 35));
        assertEquals(RED, at(px, 30, 50));
    }

    /**
     * {@code empty-cells: hide} の空のセルは行の背景も透かして表の背景を見せる（CSS 2.2 §17.5.1 の 6）。以前はセル自身の背景だけを隠し、
     * 行の背景が出ていた。
     */
    @Test
    void hiddenEmptyCellsShowTheTableBackground() {
        int[] px = render("<table style='empty-cells:hide;border-spacing:0;background:#0f0'><tr style='background:#f00'>"
                + "<td style='width:40px;height:40px;padding:0;background:#00f'></td><td style='width:40px;padding:0'>x</td></tr></table>");
        assertEquals(LIME, at(px, 20, 20));
        assertEquals(RED, at(px, 60, 30));
    }

    /** 間隔 0 でセルが行を覆う表は、これまでどおり行の背景がセルの下を埋める（番人）。 */
    @Test
    void tilingCellsKeepTheWholeRowBackground() {
        int[] px = render("<table style='border-spacing:0;background:#0f0'><tr style='background:#f00'>"
                + "<td style='width:40px;height:40px;padding:0'>a</td><td style='width:40px;padding:0'>b</td></tr></table>");
        assertEquals(RED, at(px, 20, 20));
        assertEquals(RED, at(px, 60, 20));
    }

    /** 位置指定で block になった {@code table-header-group} は普通の箱で、背景を箱いっぱいに描く（番人。WPT CSS2/positioning/left-applies-to-002）。 */
    @Test
    void blockifiedRowGroupsPaintTheirOwnBackground() {
        int[] px = render("<div style='display:table'><div style='display:table-header-group;position:absolute;left:0;top:0;background:#0f0'>"
                + "<div style='display:table-row'><div style='display:table-cell;width:50px;height:50px'></div></div></div></div>");
        assertEquals(LIME, at(px, 25, 25));
    }
}
