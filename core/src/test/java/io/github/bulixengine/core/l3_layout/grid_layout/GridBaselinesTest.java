package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-310 ③: グリッドの項目の行のベースラインの揃え（{@link GridBaselines}。CSS Grid 2 §8.3・§10.7・§11.5 の 1）。文字を含まない箱だけで
 * 組み、ベースラインは枠線の箱の下の縁から合成する（CSS Box Alignment 3 §9.1）ので書体に依らない。直す前のコードでは全て落ちる
 * （{@code baseline} を {@code start} と同じに扱い、行の寸法にもずれを入れなかった）。
 */
class GridBaselinesTest {
    private static final float EPS = 0.05f;

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    /** 同じ行の {@code baseline} の項目は合成したベースライン（下の縁）が揃う: 20px の箱は 50px の箱の下の縁まで下がる。 */
    @Test
    void firstBaselineItemsShareTheRowBaseline() {
        String html = "<div style='display:grid;grid-template-columns:50px 50px;align-items:baseline'>"
                + "<div id=a style='height:20px'></div><div id=b style='height:50px'></div></div>";
        assertEquals(30, at(html, "a")[1], EPS);
        assertEquals(0, at(html, "b")[1], EPS);
    }

    /** {@code last baseline} の項目は終点の側で揃う（行の高さ 100px の中で、下の縁が行の終わりへ）。 */
    @Test
    void lastBaselineItemsAlignTowardTheRowEnd() {
        String html = "<div style='display:grid;grid-template:100px / 50px 50px;align-items:last baseline'>"
                + "<div id=a style='height:20px'></div><div id=b style='height:50px'></div></div>";
        assertEquals(80, at(html, "a")[1], EPS);
        assertEquals(50, at(html, "b")[1], EPS);
    }

    /** 揃えるためのずれは行の寸法に入る（§11.5 の 1）: 下の余白 30px の 10px の箱は 30px 下がり、行は 10+30+30=70px になる。 */
    @Test
    void baselineShimGrowsTheRow() {
        String html = "<div id=g style='display:grid;grid-template-columns:50px 50px;align-items:baseline'>"
                + "<div style='height:40px'></div><div id=b style='height:10px;margin-bottom:30px'></div></div>";
        assertEquals(30, at(html, "b")[1], EPS);
        assertEquals(70, at(html, "g")[3], EPS);
    }

    /**
     * グリッドの容器のベースラインは最初の行のベースラインで揃う項目から（§10.7）: 1 列目の 20px の {@code start} の項目でなく、2 列目の
     * 40px の項目の 40px。外の flex の {@code baseline} で、10px の箱は 30px 下がる。以前は 1 列目を選び 10px だった。
     */
    @Test
    void containerBaselinePrefersTheBaselineAlignedItem() {
        String html = "<div style='display:flex;align-items:baseline'><div id=x style='width:10px;height:10px'></div>"
                + "<div style='display:grid;grid-template-columns:50px 50px'>"
                + "<div style='height:20px;align-self:start'></div><div style='height:40px;align-self:baseline'></div></div></div>";
        assertEquals(30, at(html, "x")[1], EPS);
    }
}
