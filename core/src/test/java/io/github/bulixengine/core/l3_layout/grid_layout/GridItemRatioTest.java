package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ③: 比を持つ項目と置換要素の大きさ（CSS Grid 2 §11.1・CSS Sizing 4 §5.2.2・CSS 2.2 §10.4）。比は {@code viewBox} の SVG と
 * {@code aspect-ratio} で与え、画像の読み込みに依らない。比を持たない SVG の 1 件を除き、直す前のコードでは落ちる（その 1 件は、高さの
 * 最小・最大を幅へ移す処理が比の無い置換要素に掛からないことの番人。途中の版で WPT svg-root-as-flex-item-007 を落とした）。
 */
class GridItemRatioTest {
    private static final float EPS = 0.05f;

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    /** 置換要素の {@code min-height} は比で幅へ移る: 100x50 の比の SVG に {@code min-height: 70px} なら 140x70。以前は幅 100 のまま。 */
    @Test
    void minHeightTransfersToTheWidthOfReplacedElements() {
        String html = "<div style='display:grid;width:min-content'><svg id=a viewBox='0 0 100 50' width=100 style='min-height:70px'></svg></div>";
        assertEquals(140, at(html, "a")[2], EPS);
        assertEquals(70, at(html, "a")[3], EPS);
    }

    /** 指定の高さは {@code min-height} で挟んでから比で幅へ移す: 25px と最小 30px で 60x30。以前は幅を 25px から求めて 50。 */
    @Test
    void specifiedHeightIsClampedBeforeTheRatioTransfer() {
        String html = "<div style='display:grid;width:min-content'><svg id=a viewBox='0 0 100 50' style='height:25px;min-height:30px'></svg></div>";
        assertEquals(60, at(html, "a")[2], EPS);
    }

    /** 大きさも {@code viewBox} も無い SVG は比を持たない（CSS Images 3 §4.1）: {@code max-height} は高さだけを抑え、幅は既定の 300。 */
    @Test
    void ratiolessSvgKeepsItsDefaultWidthUnderMaxHeight() {
        String html = "<div style='display:flex'><svg id=a style='max-height:45px'></svg></div>";
        assertEquals(300, at(html, "a")[2], EPS);
        assertEquals(45, at(html, "a")[3], EPS);
    }

    /**
     * 列の寸法を決める間、max が確定した行の項目の領域の高さはその行の和（§11.1 の 1）: {@code height: 100%} と {@code aspect-ratio: 1}
     * の項目は 100px の行で幅 100 の寄与になる。以前は % を解けず幅 0。
     */
    @Test
    void percentHeightRatioItemsContributeThroughFixedRows() {
        String html = "<div id=g style='display:inline-grid;grid-template-rows:100px'><div id=a style='aspect-ratio:1/1;height:100%'></div></div>";
        assertEquals(100, at(html, "g")[2], EPS);
        assertEquals(100, at(html, "a")[2], EPS);
    }
}
