package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-307: {@code direction: rtl} の向きを float・表・段組で揃える（旧経路は float の {@code inline-start}/{@code inline-end} と {@code clear} を
 * 常に ltr で読み、表の列と段組の列を左から並べていた）。期待値は物理の座標（{@link SpikeView#find}）で、手で求めた数。
 */
class DirectionRtlTest {
    private static final float EPS = 0.02f;

    private static float[] at(String body, String id) {
        LayoutFragment r = new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    /** rtl の容器の {@code float: inline-start} は右、{@code inline-end} は左（幅 200 の容器）。ltr では逆。 */
    @Test
    void logicalFloatsFollowTheContainersDirection() {
        String fl = "<div id=f style='float:%s;width:50px;height:20px'></div>";
        assertArrayEquals(new float[]{150, 0, 50, 20}, at("<div style='direction:rtl;width:200px'>" + fl.formatted("inline-start") + "</div>", "f"), EPS);
        assertArrayEquals(new float[]{0, 0, 50, 20}, at("<div style='direction:rtl;width:200px'>" + fl.formatted("inline-end") + "</div>", "f"), EPS);
        assertArrayEquals(new float[]{0, 0, 50, 20}, at("<div style='width:200px'>" + fl.formatted("inline-start") + "</div>", "f"), EPS);
        assertArrayEquals(new float[]{150, 0, 50, 20}, at("<div style='direction:rtl;width:200px'>" + fl.formatted("right") + "</div>", "f"),
                EPS, "物理の right は向きに依らない");
    }

    /** rtl の容器の {@code clear: inline-start} は右の float の下へ、{@code inline-end} は左の float を越さない。 */
    @Test
    void logicalClearFollowsTheContainersDirection() {
        String floats = "<div style='float:right;width:50px;height:30px'></div><div style='float:left;width:50px;height:10px'></div>";
        assertArrayEquals(new float[]{0, 30, 200, 5}, at("<div style='direction:rtl;width:200px'>" + floats
                + "<div id=c style='clear:inline-start;height:5px'></div></div>", "c"), EPS);
        assertArrayEquals(new float[]{0, 10, 200, 5}, at("<div style='direction:rtl;width:200px'>" + floats
                + "<div id=c style='clear:inline-end;height:5px'></div></div>", "c"), EPS);
    }

    /** rtl の表は 1 列目を右に置く（列の幅 30・40、間隔 0）。 */
    @Test
    void rtlTablePlacesTheFirstColumnOnTheRight() {
        String row = "<tr><td id=a style='width:30px;height:10px;padding:0'></td><td id=b style='width:40px;height:10px;padding:0'></td></tr>";
        String ltr = "<table style='border-spacing:0'>" + row + "</table>";
        String rtl = "<table style='border-spacing:0;direction:rtl'>" + row + "</table>";
        assertArrayEquals(new float[]{0, 0, 30, 10}, at(ltr, "a"), EPS);
        assertArrayEquals(new float[]{30, 0, 40, 10}, at(ltr, "b"), EPS);
        assertArrayEquals(new float[]{40, 0, 30, 10}, at(rtl, "a"), EPS);
        assertArrayEquals(new float[]{0, 0, 40, 10}, at(rtl, "b"), EPS);
    }

    /** rtl の段組は 1 列目を右に置く（2 列・幅 200・間隔 0。子 1 つが 1 列）。 */
    @Test
    void rtlMulticolPlacesTheFirstColumnOnTheRight() {
        String kids = "<div id=p1 style='height:40px'></div><div id=p2 style='height:40px'></div>";
        String box = "<div style='columns:2;column-gap:0;width:200px;height:40px;%s'>" + kids + "</div>";
        assertArrayEquals(new float[]{0, 0, 100, 40}, at(box.formatted(""), "p1"), EPS);
        assertArrayEquals(new float[]{100, 0, 100, 40}, at(box.formatted(""), "p2"), EPS);
        assertArrayEquals(new float[]{100, 0, 100, 40}, at(box.formatted("direction:rtl"), "p1"), EPS);
        assertArrayEquals(new float[]{0, 0, 100, 40}, at(box.formatted("direction:rtl"), "p2"), EPS);
    }
}
