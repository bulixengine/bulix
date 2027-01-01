package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridAreas;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridLines;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-310 ①: グリッドの値を群の型付きの値（{@link GridTrackList}・{@link GridLines}・{@link GridAreas}）で持ち、レイアウトが文字列を読み直さない
 * こと。字句の読みの単体と、文字列の読みの欠陥だった 2 件（直す前のコードで落ちる）。
 */
class GridTypedValuesTest {
    private static final float EPS = 0.02f;

    private static float[] at(String html, String id) {
        float[] r = SpikeView.find(new SpikeView(html, 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    private static String doc(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    /** {@code "a.b c"} は a・名前の無い升・b・c の 4 升（§7.3.1）。以前は空白だけで切り、{@code a.b} を 1 つの名前にした。 */
    @Test
    void areaStringsSplitNullCellTokens() {
        String html = doc("<div style='display:grid;grid-template-columns:10px 20px 30px 40px;grid-template-rows:10px;"
                + "grid-template-areas:\"a.b c\"'><div id=b style='grid-area:b'></div><div id=c style='grid-area:c'></div></div>");
        assertEquals(30, at(html, "b")[0], EPS);
        assertEquals(30, at(html, "b")[2], EPS);
        assertEquals(60, at(html, "c")[0], EPS);
    }

    /**
     * 高さの決まらないグリッドの {@code calc()} の % のトラックは auto（CSS Grid 2 §7.2.1）。以前は {@code calc} で始まるかを文字で見て
     * 素通りし、% を 0 で解いて 10px の行にした。
     */
    @Test
    void percentInsideCalcIsAutoInIndefiniteSpace() {
        String html = doc("<div id=g style='display:grid;grid-template-rows:calc(50% + 10px)'><div style='height:40px'></div></div>");
        assertEquals(40, at(html, "g")[3], EPS);
        // 高さが決まっていれば % を解く: 1 行目は 60px、2 行目の項目はその下
        String definite = doc("<div style='display:grid;height:100px;grid-template-rows:calc(50% + 10px) 10px'>"
                + "<div style='height:40px'></div><div id=i></div></div>");
        assertEquals(60, at(definite, "i")[1], EPS);
    }

    @Test
    void trackListParsesOnce() {
        GridTrackList v = GridTrackList.parse("[a] 10px repeat(2, [b] 1fr) minmax(1fr, 20%) fit-content(80px)");
        assertNotNull(v);
        assertFalse(v.subgrid());
        assertEquals(5, v.entries().size());
        assertInstanceOf(GridTrackList.Names.class, v.entries().get(0));
        GridTrackList.Repeat r = assertInstanceOf(GridTrackList.Repeat.class, v.entries().get(2));
        assertEquals(2, r.count());
        assertEquals(2, r.body().size());
        GridTrackList.Track mm = assertInstanceOf(GridTrackList.Track.class, v.entries().get(3));
        assertEquals(GridTrackList.Kind.AUTO, mm.min().kind()); // fr は min に置けない
        assertTrue(mm.max().percent());
        GridTrackList.Track fit = assertInstanceOf(GridTrackList.Track.class, v.entries().get(4));
        assertEquals(GridTrackList.Kind.AUTO, fit.min().kind());
        assertEquals(GridTrackList.Kind.FIT_CONTENT, fit.max().kind());
        assertEquals("[a] 10px repeat(2, [b] 1fr) minmax(1fr, 20%) fit-content(80px)", v.cssText());

        GridTrackList sub = GridTrackList.parse("subgrid [a] repeat(auto-fill, [b] [c])");
        assertNotNull(sub);
        assertTrue(sub.subgrid());
        assertEquals(GridTrackList.Repeat.AUTO_FILL, ((GridTrackList.Repeat) sub.entries().get(1)).auto());
        assertTrue(GridTrackList.parse("masonry").entries().isEmpty());
        assertNull(GridTrackList.parse("foo"));
        assertNull(GridTrackList.parse("repeat(2, repeat(2, 1px))"));
    }

    @Test
    void blockBaseFreeSeesPercentInsideFunctionsAndAutoRepeat() {
        assertTrue(GridTrackList.blockBaseFree(null));
        assertTrue(GridTrackList.blockBaseFree(GridTrackList.parse("10px 1fr minmax(auto, 2fr)")));
        assertFalse(GridTrackList.blockBaseFree(GridTrackList.parse("calc(10% + 1px)")));
        assertFalse(GridTrackList.blockBaseFree(GridTrackList.parse("repeat(auto-fill, 10px)")));
        assertFalse(GridTrackList.blockBaseFree(GridTrackList.parse("repeat(2, fit-content(5%))")));
    }

    @Test
    void gridLinesParseOnce() {
        GridLines v = GridLines.parse("span 2 foo / -1");
        assertNotNull(v);
        assertEquals(new GridLines.Line(0, "foo", 2), v.at(0));
        assertEquals(new GridLines.Line(-1, null, 0), v.at(1));
        assertNull(v.at(2));
        assertTrue(GridLines.parse("a").at(0).ident());
        assertTrue(GridLines.parse("auto").at(0).auto());
        assertEquals(new GridLines.Line(0, null, 1), GridLines.parse("span").at(0));
        assertEquals(4, GridLines.parse("1 / 2 / a / auto").lines().size());
        assertNull(GridLines.parse("1 / 2 / 3 / 4 / 5"));
        // 整数の式は丸め、span は 1 以上（算出値の書き方も解いた形）
        assertEquals("1 -a-", GridLines.parse("calc(1.1) -a-").cssText());
        assertEquals("span 1", GridLines.parse("span calc(-1)").cssText());
    }

    @Test
    void areasRejectNonRectangularAndRaggedRows() {
        GridAreas v = GridAreas.parse("\"h h s\" \"m m s\"");
        assertNotNull(v);
        assertEquals(2, v.rows());
        assertEquals(3, v.columns());
        assertEquals(new GridAreas.Area("s", 0, 2, 2, 3), v.areas().get(1));
        assertNull(GridAreas.parse("\"a b\" \"b a\""));
        assertNull(GridAreas.parse("\"a b\" \"c\""));
        assertNull(GridAreas.parse("\"a $\""));
        assertEquals(0, GridAreas.parse("none").rows());
    }
}
