package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-326 ②: 制約（{@code ConstraintSpace}）の入力を別の役目へ流用しない契約。
 * <ul>
 *   <li>float を避けて縮む箱（BFC の根）の % の余白・パディングは、float を引いた残り幅でなく包含ブロックの幅が基準（CSS 2.2 §8.3）。</li>
 * </ul>
 */
class ConstraintContractTest {
    private static final float EPS = 0.02f;

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    /** 400 幅の包含ブロックの左 100 に float。BFC の箱の margin-left:30% は 400 の 30% = 120（残り幅 300 の 90 ではない）で、float の幅に重なる。 */
    @Test
    void percentMarginOfFloatAvoidingBoxUsesContainingBlockWidth() {
        LayoutFragment r = root("<div style='width:400px'><div style='float:left;width:100px;height:50px'></div>"
                + "<div id=b style='overflow:hidden;margin-left:30%;height:20px'></div></div>");
        float[] b = at(r, "b");
        assertEquals(120, b[0], EPS, "x = 余白 120（float 100 の右。足し合わせない。Chrome と同じ）");
        assertEquals(280, b[2], EPS, "幅 = 400 - 余白 120");
    }

    /** padding の % も同じ。幅 auto の箱の border-box は残り幅いっぱい（padding を含む）で、中身が padding 40 を引いた分。 */
    @Test
    void percentPaddingOfFloatAvoidingBoxUsesContainingBlockWidth() {
        LayoutFragment r = root("<div style='width:400px'><div style='float:left;width:100px;height:50px'></div>"
                + "<div id=b style='overflow:hidden;padding-left:10%;height:20px'><i id=k style='display:block;height:5px'></i></div></div>");
        assertEquals(300, at(r, "b")[2], EPS);
        float[] k = at(r, "k");
        assertEquals(140, k[0], EPS, "中身の x = 100 + padding 40");
        assertEquals(260, k[2], EPS);
    }
}
