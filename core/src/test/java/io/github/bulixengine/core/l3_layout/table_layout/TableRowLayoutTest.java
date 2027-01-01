package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ④: 行の高さが決まった後のセル（{@code TableFlow#relayoutCells}・{@code ConstraintSpace#CELL_CONTENT}）。セルの断片は中身の高さで、
 * 指定の高さと行の高さは表が足し、縦揃えは中身の高さで決まる。位置指定の子と置換要素の 2 件を除き、直す前のコードでは落ちる（その 2 件は
 * 整形し直す規則の番人。途中の版で WPT contain-layout-013・percent-height-replaced-in-percent-cell-003 を落とした）。
 */
class TableRowLayoutTest {
    private static float[] rect(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    private static final String CELL = "<td style='padding:0'><div id=a style='width:10px;height:50%'></div></td>";

    /** 行の高さ（100px）で伸びたセルの中身の {@code height: 50%} は 50px で、中央に揃う。以前は 0 で解け、行の真ん中の高さ 0 の箱だった。 */
    @Test
    void rowHeightsResolveCellChildPercentages() {
        assertArrayEquals(new float[]{0, 25, 10, 50}, rect("<table style='border-spacing:0'><tr style='height:100px'>" + CELL + "</tr></table>", "a"));
    }

    /** 表の高さ（100px）で伸びたセルも同じ。 */
    @Test
    void tableHeightsResolveCellChildPercentages() {
        assertArrayEquals(new float[]{0, 25, 10, 50}, rect("<table style='border-spacing:0;height:100px'><tr>" + CELL + "</tr></table>", "a"));
    }

    /**
     * 指定の高さ（100px）のセルの中身は中身の高さで縦に揃う（既定の middle で 40px 下がる）。以前は断片が指定の高さを含み、中身が上に付いた。
     */
    @Test
    void specifiedHeightCellsAlignTheirContent() {
        float[] a = rect("<table style='border-spacing:0'><tr><td style='padding:0;height:100px'><div id=a style='width:10px;height:20px'></div></td></tr></table>",
                "a");
        assertEquals(40f, a[1], 0.01f);
    }

    /** セルは {@code max-height} で中身より低くならない（WPT css-tables/table-cell-overflow-explicit-height-002）。以前は 20px で切れた。 */
    @Test
    void cellsAreNeverShorterThanTheirContent() {
        float[] c = rect("<table style='border-spacing:0'><tr><td id=c style='padding:0;height:20px;max-height:20px;overflow:hidden'>"
                + "<div style='height:300px'></div></td></tr></table>", "c");
        assertEquals(300f, c[3], 0.01f);
    }

    /**
     * ベースラインに揃える行の空のセルは行のベースラインに加わらない（WPT css-tables/baseline-empty-cell-001）: 行は指定の高さ 30px のまま。
     * 以前は空のセルの内容ボックスの下端をベースラインにして、文字のセルを下げ行を高くした。
     */
    @Test
    void emptyCellsStayOutOfTheRowBaseline() {
        float[] d = rect("<table style='border-spacing:0'><tr style='vertical-align:baseline'><td style='padding:0;height:30px'>ABCDE</td>"
                + "<td id=d style='padding:0;height:30px'></td></tr></table>", "d");
        assertEquals(30f, d[3], 0.01f);
    }

    /** 自分で位置指定の子を置くセル（layout containment）は、表が伸ばした箱の下端に {@code bottom: 0} の子を置く（番人）。 */
    @Test
    void positionedChildrenUseTheStretchedCell() {
        float[] a = rect("<div style='display:table-cell;contain:layout;width:100px;height:100px'>"
                + "<div id=a style='position:absolute;bottom:0;right:0;width:40px;height:40px'></div></div>", "a");
        assertArrayEquals(new float[]{60, 60, 40, 40}, a);
    }

    /**
     * 表・行に高さの無いまま隣のセルで伸びたセルの中の置換要素の % は、セルの指定の高さで解く（伸びた高さで解き直さない。番人。
     * WPT css-tables/percent-height-replaced-in-percent-cell-003）: 50px の 200% で 100px 角。
     */
    @Test
    void replacedPercentagesKeepTheSpecifiedCellHeight() {
        float[] a = rect("<div style='display:table'><div style='display:table-cell;height:50px'><div></div>"
                + "<canvas id=a width=1 height=1 style='height:200%;vertical-align:top'></canvas></div>"
                + "<div style='display:table-cell'><div style='height:100px'></div></div></div>", "a");
        assertEquals(100f, a[2], 0.01f);
        assertEquals(100f, a[3], 0.01f);
    }
}
