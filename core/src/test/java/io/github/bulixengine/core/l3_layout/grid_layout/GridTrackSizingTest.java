package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ②: トラックの寸法の解決（{@link GridTrackSizing}。CSS Grid 2 §11.5〜§11.7）。期待値は仕様から手で求めた数で、直す前の
 * {@code GridTracks#size} では全て落ちる。文字を含まない固定の大きさの箱だけで組むので、書体に依らない。
 */
class GridTrackSizingTest {
    private static final float EPS = 0.05f;

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    /** {@code min-width: 0} の項目の最小の寄与は 0（§6.6）。1fr の列は内容の 300px で押し広げず、半分ずつ。以前は min-content を下限にした。 */
    @Test
    void explicitMinimumLetsFlexibleColumnsShrinkBelowTheContent() {
        String html = "<div style='display:grid;width:100px;grid-template-columns:1fr 1fr'>"
                + "<div id=a style='min-width:0'><div style='width:300px;height:10px'></div></div><div id=b></div></div>";
        assertEquals(50, at(html, "a")[2], EPS);
        assertEquals(50, at(html, "b")[0], EPS);
    }

    /** スクロールコンテナの最小の寄与は枠とパディングだけ（§6.6）。 */
    @Test
    void scrollContainerItemsHaveNoContentBasedMinimum() {
        String html = "<div style='display:grid;width:100px;grid-template-columns:1fr 1fr'>"
                + "<div id=a style='overflow:hidden'><div style='width:300px;height:10px'></div></div><div id=b></div></div>";
        assertEquals(50, at(html, "b")[0], EPS);
    }

    /** max が固定長のトラックだけにまたがる項目の内容に基づく最小は、その和で限る（§6.6）。以前は 300px の列になった。 */
    @Test
    void contentBasedMinimumIsClampedByFixedMaxTracks() {
        String html = "<div style='display:grid;width:500px;grid-template-columns:minmax(auto, 100px) 50px'>"
                + "<div><div style='width:300px;height:10px'></div></div><div id=b></div></div>";
        assertEquals(100, at(html, "b")[0], EPS);
    }

    /** 不定の空間の 1fr は、fr のトラックをまたぐ項目の内容からも決める（§11.7）。以前は 1 本だけの項目しか見ず、0 の列になった。 */
    @Test
    void indefiniteFlexFractionReadsSpanningItems() {
        String html = "<div id=g style='display:grid;width:max-content;grid-template-columns:1fr 1fr'>"
                + "<div style='grid-column:1 / span 2;width:200px;height:10px'></div><div id=b></div></div>";
        assertEquals(200, at(html, "g")[2], EPS);
        assertEquals(0, at(html, "b")[0], EPS); // 2 行目の 1 列目
        assertEquals(100, at(html, "b")[2], EPS);
    }

    /** min-content の制約では 1fr は 0（§11.7）: {@code minmax(0, 1fr)} の列は 0。以前は項目の min-content の 30px にした。 */
    @Test
    void flexFractionIsZeroUnderAMinContentConstraint() {
        String html = "<div id=g style='display:grid;width:min-content;grid-template-columns:minmax(0, 1fr)'>"
                + "<div style='width:30px;height:10px'></div></div>";
        assertEquals(0, at(html, "g")[2], EPS);
    }

    /**
     * またがる数の小さい項目から解く（§11.5 の 3）: 2 本にまたがる 100px の項目を先に入れてから 3 本の 300px の項目の足りない分を配るので、
     * 3 本の auto の列は 50・50・200 になる。以前は項目の順に 1 回だけ見たので、3 本の項目が先にあると 100・100・100 になった。
     * 3 列目の領域は寸法に寄与しない位置指定の箱で測る（空の項目を置くとその列の伸びの上限が 0 になり、足りない分は 3 本に等分される）。
     */
    @Test
    void spanningItemsAreResolvedInOrderOfSpan() {
        String html = "<div style='display:grid;position:relative;width:max-content;grid-template-columns:auto auto auto'>"
                + "<div style='grid-column:1 / span 3;width:300px;height:10px'></div>"
                + "<div style='grid-column:1 / span 2;width:100px;height:10px'></div>"
                + "<div id=c style='position:absolute;grid-column:3;left:0;right:0;top:0;height:10px'></div></div>";
        assertEquals(100, at(html, "c")[0], EPS);
        assertEquals(200, at(html, "c")[2], EPS);
    }
}
