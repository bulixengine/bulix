package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ③: グリッドの配置と明示的なグリッドの大きさ（{@link GridPlacement}・{@link GridTracks}。CSS Grid 2 §7.2.3.2・§7.5・§7.6・§8.3〜§8.5）。
 * 文字を含まない固定の大きさの箱だけで組む。直す前のコードでは全て落ちる。
 */
class GridPlacementTest {
    private static final float EPS = 0.05f;

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    /**
     * 明示的なグリッドの前を指す線は前に暗黙のトラックを作る（§7.5）。前の暗黙のトラックは {@code grid-auto-columns} を末尾から逆に
     * 取る（§7.6）: 30px 10px の繰り返しの前の 2 本は 30px・10px の順で、明示的な 50px の列は 40px 右へずれる。以前は先頭へ寄せた。
     */
    @Test
    void linesBeforeTheExplicitGridAddLeadingImplicitTracks() {
        String html = "<div id=g style='display:grid;width:max-content;grid-template-columns:50px;grid-auto-columns:30px 10px'>"
                + "<div id=a style='grid-column:-4 / -3;height:10px'></div><div id=b style='grid-column:1;grid-row:1;height:10px'></div></div>";
        assertEquals(0, at(html, "a")[0], EPS);
        assertEquals(30, at(html, "a")[2], EPS);
        assertEquals(40, at(html, "b")[0], EPS);
        assertEquals(90, at(html, "g")[2], EPS);
    }

    /** 自動配置の列の数は行に固定した項目を置いた後に決める（§8.5 の 3）: 1 行目に固定した項目が作った 3 列目へ、残りの項目が入る。 */
    @Test
    void autoPlacementUsesColumnsCreatedByRowLockedItems() {
        String html = "<div style='display:grid;grid-auto-columns:50px;grid-auto-rows:50px;grid-auto-flow:row dense'>"
                + "<div style='grid-column:1;grid-row:2'></div><div style='grid-column:2;grid-row:3'></div>"
                + "<div style='grid-row:2 / span 2'></div><div style='grid-row:1 / span 2'></div>"
                + "<div style='grid-row:1'></div><div style='grid-row:3'></div><div id=x></div></div>";
        assertEquals(100, at(html, "x")[0], EPS);
        assertEquals(0, at(html, "x")[1], EPS);
    }

    /** ロングハンドの {@code grid-row-start: z} だけを書いた終点は auto（1 本）。以前は省略形と同じく z-end まで伸ばした。 */
    @Test
    void longhandStartAloneSpansOneTrack() {
        String html = "<div style='display:grid;grid-template-columns:50px;grid-template-rows:50px [z-start] 100px 200px [z-end]'>"
                + "<div id=a style='grid-row-start:z'></div></div>";
        assertEquals(50, at(html, "a")[1], EPS);
        assertEquals(100, at(html, "a")[3], EPS);
    }

    /**
     * {@code repeat(auto-fill)} の回数は繰り返しの外のトラックと gap も含めて数え、{@code minmax()} の max を min で下から抑える（§7.2.3.2）:
     * 200px から固定の 80px と 45px を引いた 75px に 30px が 2 回、{@code minmax(30px, 13px)} は 30px として 6 回。
     */
    @Test
    void autoFillCountsTheOtherTracksAndFloorsMaxByMin() {
        String fixed = "<div style='display:grid;width:200px;grid-template-columns:repeat(auto-fill, 30px) minmax(60px, 80px) minmax(45px, max-content)'>"
                + "<div id=a style='grid-column:1 / -1;height:10px'></div></div>";
        assertEquals(185, at(fixed, "a")[2], EPS);
        String floored = "<div style='display:grid;width:200px;justify-content:start;grid-template-columns:repeat(auto-fill, minmax(30px, 13px))'>"
                + "<div id=a style='grid-column:1 / -1;height:10px'></div></div>";
        assertEquals(180, at(floored, "a")[2], EPS);
    }

    /** 高さが不定で {@code min-height} が確定したグリッドの {@code repeat(auto-fill)} の行は、その最小を満たす最小の数（§7.2.3.2）。 */
    @Test
    void autoFillRowsFulfilTheMinimumHeight() {
        String html = "<div style='display:grid;grid-template-rows:repeat(auto-fill, 50px);min-height:120px'>"
                + "<div id=a style='grid-row:-2'></div></div>";
        assertEquals(100, at(html, "a")[1], EPS);
    }

    /** 確定した高さは {@code min-height} で挟んだ値（CSS 2.2 §10.7）: 100px の指定と 200px の最小なら、4 回の 50px の行。 */
    @Test
    void definiteHeightIsClampedBeforeTheRowsAreCounted() {
        String html = "<div style='display:grid;grid-template-rows:repeat(auto-fill, 50px);height:100px;min-height:200px'>"
                + "<div id=a style='grid-row:-2'></div></div>";
        assertEquals(150, at(html, "a")[1], EPS);
    }

    /** 高さの不定なグリッドの % の行は、% を auto として決まった高さ（100px）を基準に解き直す（§7.2.1）: 50% の行は 50px。以前は auto（0）のまま。 */
    @Test
    void percentRowsResolveAgainstTheResultingHeight() {
        String html = "<div id=g style='display:grid;grid-template-rows:100px 50%'>"
                + "<div style='height:100px'></div><div id=b></div></div>";
        assertEquals(100, at(html, "b")[1], EPS);
        assertEquals(50, at(html, "b")[3], EPS);
    }

    /**
     * 内在サイズを測る間の列の {@code repeat(auto-fit)} の回数は確定した {@code max-width} で数える（§7.2.3.2）: 400px に 50px が 6 回入り、
     * 項目の無い 4 本が潰れて {@code max-content} の幅は 50 + 10 + 50。以前は 1 回だけ数え、3 本目の線を暗黙の列で作って 170。
     */
    @Test
    void intrinsicAutoFitCountsTheMaxWidth() {
        String html = "<div id=g style='display:grid;width:max-content;max-width:400px;column-gap:10px;"
                + "grid-template-columns:repeat(auto-fit, 50px);grid-auto-columns:50px'>"
                + "<div style='grid-column:1;height:50px'></div><div style='grid-column:3;height:50px'></div></div>";
        assertEquals(110, at(html, "g")[2], EPS);
    }

    /** 子の {@code style} の並びから、50px 角のトラックの grid の各子の {x, y}（{@code flow} は {@code grid-auto-flow}）。 */
    private static float[][] cells(String flow, String template, String... items) {
        StringBuilder html = new StringBuilder("<div style='display:grid;grid-auto-columns:50px;grid-auto-rows:50px;" + template
                + ";grid-auto-flow:" + flow + "'>");
        for (int i = 0; i < items.length; i++) html.append("<div id=i").append(i).append(" style='").append(items[i]).append("'></div>");
        html.append("</div>");
        float[][] out = new float[items.length][];
        for (int i = 0; i < items.length; i++) {
            float[] r = at(html.toString(), "i" + i);
            out[i] = new float[]{r[0], r[1]};
        }
        return out;
    }

    private static void assertCells(float[][] want, float[][] got) {
        for (int i = 0; i < want.length; i++) {
            assertEquals(want[i][0], got[i][0], EPS, "x of " + i);
            assertEquals(want[i][1], got[i][1], EPS, "y of " + i);
        }
    }

    /**
     * BX-333: dense は項目ごとに最初の空きへ戻る（§8.5）。3 列で 2 列幅の a・b の後の 1 列の c は a の右の穴（1 行目の 3 列目）へ、d は
     * b の右へ入る。dense でなければカーソルは戻らず、c は b の右、d は 3 行目の先頭。
     */
    @Test
    void denseBackfillsTheFirstHoleAndSparseKeepsTheCursor() {
        String[] items = {"grid-column:span 2", "grid-column:span 2", "", ""};
        String cols = "grid-template-columns:repeat(3,50px)";
        assertCells(new float[][]{{0, 0}, {0, 50}, {100, 0}, {100, 50}}, cells("row dense", cols, items));
        assertCells(new float[][]{{0, 0}, {0, 50}, {100, 50}, {0, 100}}, cells("row", cols, items));
    }

    /** 幅広の項目が入らなかった穴は後の小さい項目に残す: 4 列で 3 列幅の a の右の 1 列の穴は 2 列幅の b・c には狭く、最後の 1 列の d が入る。 */
    @Test
    void denseKeepsNarrowHolesForLaterSmallItems() {
        String[] items = {"grid-column:span 3", "grid-column:span 2", "grid-column:span 2", ""};
        assertCells(new float[][]{{0, 0}, {0, 50}, {100, 50}, {150, 0}}, cells("row dense", "grid-template-columns:repeat(4,50px)", items));
    }

    /** 列の向きの dense も同じ規則（行と列を入れ替える）: 3 行で 2 行高の a・b の後の c は a の下の穴へ。 */
    @Test
    void columnDenseBackfillsAlongTheColumns() {
        String[] items = {"grid-row:span 2", "grid-row:span 2", ""};
        assertCells(new float[][]{{0, 0}, {50, 0}, {0, 100}}, cells("column dense", "grid-template-rows:repeat(3,50px)", items));
    }

    /**
     * 列を固定した項目も dense なら先頭の行から探す: 2 列目を固定した c は、a（1 行目の 2 列）と b（2 行目の 2 列目）の後の最初の空き
     * である 3 行目へ。行をまたぐ d（2 行高・1 列目固定）は 2〜3 行目の 1 列目。
     */
    @Test
    void denseItemsWithAFixedColumnSearchFromTheFirstRow() {
        String[] items = {"grid-column:span 2", "grid-column:2", "grid-column:2", "grid-column:1;grid-row:span 2"};
        assertCells(new float[][]{{0, 0}, {50, 50}, {50, 100}, {0, 50}}, cells("row dense", "grid-template-columns:repeat(2,50px)", items));
    }

    /** 遠い行の項目があっても自動配置は先頭から詰める（大きな暗黙のグリッドを一括で確保しない）: 5,000 行目の a の後の b は 1 行目。 */
    @Test
    void farAwayItemsDoNotDisturbAutoPlacement() {
        String[] items = {"grid-row:5000;grid-column:1", "", "grid-column:span 2"};
        assertCells(new float[][]{{0, 249950}, {0, 0}, {0, 50}}, cells("row dense", "grid-template-columns:repeat(2,50px)", items));
    }
}
