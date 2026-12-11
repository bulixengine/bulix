package com.nishiyu.enderframelib.core.layout.fragment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * M8-9 ③: 包含ブロックがグリッドの位置指定の箱（{@link GridOutOfFlow}。CSS Grid 2 §7.2.3.2・§10.1）。直す前のコードでは全て落ちる。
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
}
