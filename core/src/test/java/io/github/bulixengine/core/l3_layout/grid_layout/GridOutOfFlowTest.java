package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ③: 包含ブロックがグリッドの位置指定の箱（{@link GridOutOfFlow}。CSS Grid 2 §7.2.3.2・§10.1）。直す前のコードでは全て落ちる。
 */
class GridOutOfFlowTest {
    private static final float EPS = 0.05f;

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    /** 子孫の位置指定の箱も、包含ブロックがグリッドならグリッドの線の領域に置く（§10.1）。以前は padding の箱いっぱい。 */
    @Test
    void descendantsUseTheGridArea() {
        String html = "<div style='display:grid;position:relative;grid-template-columns:50px 70px;height:40px'>"
                + "<div><div id=a style='position:absolute;inset:0;grid-column:2 / 3'></div></div></div>";
        assertEquals(50, at(html, "a")[0], EPS);
        assertEquals(70, at(html, "a")[2], EPS);
    }

    /** {@code transform} のグリッドは固定位置の箱の包含ブロックで、fixed の子もグリッドの領域に置く。以前は padding の箱いっぱい。 */
    @Test
    void fixedChildrenOfATransformedGridUseTheGridArea() {
        String html = "<div style='display:grid;transform:translateX(0);grid-template-columns:50px 70px;height:40px'>"
                + "<div id=a style='position:fixed;inset:0;grid-column:2 / 3'></div></div>";
        assertEquals(50, at(html, "a")[0], EPS);
        assertEquals(70, at(html, "a")[2], EPS);
    }

    /**
     * {@code auto-fit} で潰したトラックの線は潰す前の番号で数える（§7.2.3.2）: 5 本のうち 3 本目だけに項目があれば、3 本目の線は先頭へ
     * 重なる。以前は潰した後の番号で読み、3 本目の線を空の右側に置いた。
     */
    @Test
    void lineNumbersCountCollapsedAutoFitTracks() {
        String html = "<div style='display:grid;position:relative;width:300px;column-gap:10px;grid-template-columns:repeat(auto-fit, 50px)'>"
                + "<div style='grid-column:3;height:50px'></div><div id=a style='position:absolute;inset:0;grid-column:3 / 4'></div></div>";
        assertEquals(0, at(html, "a")[0], EPS);
        assertEquals(50, at(html, "a")[2], EPS);
    }

    /** 潰したトラックの両側の線の名前は重なった線に残る: 繰り返しが全て潰れると {@code [x]} と {@code [y]} は同じ線。以前は名前を捨てた。 */
    @Test
    void lineNamesSurviveCollapsedAutoFitTracks() {
        String html = "<div style='display:grid;position:relative;width:300px;grid-template-columns:[x] repeat(auto-fit, 50px) [y] 100px'>"
                + "<div style='grid-column:-2;height:50px'></div><div id=a style='position:absolute;inset:0;grid-column:y / -1'></div></div>";
        assertEquals(0, at(html, "a")[0], EPS);
        assertEquals(100, at(html, "a")[2], EPS);
    }

    /**
     * BX-333: 全てのトラックが空の {@code auto-fit} も潰す（§7.2.3.2。絶対配置の子はトラックを使用中にしない）。300px の
     * {@code repeat(auto-fit,100px)} の 2 本目の線の領域に {@code left:0} で置いた子は 0px（Chrome も 0px）。320px・gap 10px の 3 列は
     * どれも幅 0 で隣の gap も潰れ、線は全て先頭に重なる。以前は全部空だと潰さず、2 本目の線を 100px に置いた。
     */
    @Test
    void allEmptyAutoFitTracksCollapse() {
        String left = "<div style='display:grid;position:relative;width:300px;height:50px;grid-template-columns:repeat(auto-fit,100px)'>"
                + "<div id=a style='position:absolute;grid-column:2/3;left:0;top:0;width:20px;height:20px'></div></div>";
        assertEquals(0, at(left, "a")[0], EPS);
        String open = "<div style='display:grid;position:relative;width:320px;height:50px;column-gap:10px;grid-template-columns:repeat(auto-fit,100px)'>";
        for (String cols : new String[]{"1 / 2", "2 / 3", "3 / 4", "1 / -1", "-3 / -2"}) {
            String html = open + "<div id=a style='position:absolute;inset:0;grid-column:" + cols + "'></div></div>";
            assertEquals(0, at(html, "a")[0], EPS, cols);
            assertEquals(0, at(html, "a")[2], EPS, cols);
        }
    }

    /** 全て潰れても線の名前と繰り返しの外のトラックは残る: {@code [a]} と {@code [b]} は先頭の同じ線、50px の列は先頭から。 */
    @Test
    void allEmptyAutoFitKeepsNamesAndOtherTracks() {
        String open = "<div style='display:grid;position:relative;width:300px;height:50px;grid-template-columns:[a] repeat(auto-fit,100px) [b] 50px'>";
        float[] ab = at(open + "<div id=x style='position:absolute;inset:0;grid-column:a / b'></div></div>", "x");
        assertEquals(0, ab[0], EPS);
        assertEquals(0, ab[2], EPS);
        float[] last = at(open + "<div id=x style='position:absolute;inset:0;grid-column:b / -1'></div></div>", "x");
        assertEquals(0, last[0], EPS);
        assertEquals(50, last[2], EPS);
    }

    /** 行の {@code auto-fit} も全て空なら潰す: 200px の高さの {@code repeat(auto-fit,50px)} で 2 本目から 3 本目の線の領域は y=0・高さ 0。 */
    @Test
    void allEmptyAutoFitRowsCollapse() {
        String html = "<div style='display:grid;position:relative;width:100px;height:200px;row-gap:5px;grid-template-rows:repeat(auto-fit,50px)'>"
                + "<div id=a style='position:absolute;inset:0;grid-row:2 / 3'></div></div>";
        assertEquals(0, at(html, "a")[1], EPS);
        assertEquals(0, at(html, "a")[3], EPS);
    }

    /** 縦書きでも列（行の向きの軸）の空の {@code auto-fit} は潰れる: 縦の 300px に 100px の列 3 本、2 本目の線は上端。 */
    @Test
    void allEmptyAutoFitCollapsesInVerticalWritingMode() {
        String html = "<div style='writing-mode:vertical-lr;display:grid;position:relative;width:50px;height:300px;grid-template-columns:repeat(auto-fit,100px)'>"
                + "<div id=a style='position:absolute;inset:0;grid-column:2 / 3'></div></div>";
        assertEquals(0, at(html, "a")[1], EPS);
        assertEquals(0, at(html, "a")[3], EPS);
    }

    /** サブグリッドが占めるトラックは潰さない: 1〜2 列目のサブグリッドは幅 200、空の 3 列目は潰れて 3 本目と 4 本目の線は 200px に重なる。 */
    @Test
    void subgridKeepsItsAutoFitTracks() {
        String html = "<div style='display:grid;position:relative;width:300px;height:50px;grid-template-columns:repeat(auto-fit,100px)'>"
                + "<div id=s style='display:grid;grid-column:1 / span 2;grid-template-columns:subgrid;height:10px'></div>"
                + "<div id=a style='position:absolute;inset:0;grid-column:3 / 4'></div></div>";
        assertEquals(200, at(html, "s")[2], EPS);
        assertEquals(200, at(html, "a")[0], EPS);
        assertEquals(0, at(html, "a")[2], EPS);
    }
}
