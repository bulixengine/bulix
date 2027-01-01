package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-308 ② の第 2 段: clearance（CSS 2.2 §9.5.2）・使った高さが auto の高さと違う親の余白の相殺（§8.3.1）・{@code letter-spacing}（字ごとに後ろへ
 * 足す・% は自分の {@code font-size} が基準）。期待値は手で求めた物理の座標（{@link SpikeView#find} の [x, y, w, h]）。
 *
 * <p>前の版は clear の箱を「流れの位置が float の下端より上なら」float の下端へ下げてから自分の上の余白を足し（clear の要らない箱まで下げ、要る箱
 * は余白の分だけ下げすぎた）、min-height で伸びた親の最後の子の下の余白を親の外へ渡し、節の最後の字の後ろの字間を引き、% の字間を 0 で解いた。</p>
 */
class ClearanceAndSpacingTest {
    private static final float EPS = 0.02f;

    private static float[] at(String body, String id) {
        LayoutFragment r = new SpikeView("<html><body style='margin:0;font:20px/1 monospace'>" + body + "</body></html>", 800, 600).frame();
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    private static final String FLOAT = "<div style='height:50px'></div><div style='float:left;width:20px;height:20px'></div>";

    /** clear が無いときの上端（50 + 50 = 100）が float の下端（70）より下なら clearance は無く、余白はふつうに相殺する。 */
    @Test
    void noClearanceWhenTheHypotheticalPositionIsPastTheFloat() {
        assertEquals(100, at(FLOAT + "<div id=c style='clear:left;margin-top:50px;height:10px'></div>", "c")[1], EPS);
    }

    /** 届かなければ border の上端を float の下端（70）に置く（自分の上の余白 10 は clearance に吸われる。以前は 80）。 */
    @Test
    void clearancePutsTheBorderEdgeAtTheFloatBottom() {
        assertEquals(70, at(FLOAT + "<div id=c style='clear:left;margin-top:10px;height:10px'></div>", "c")[1], EPS);
    }

    /** 負の余白で上がる箱も、仮の位置（50 − 40 = 10）が float の下端に届かなければ float の下端へ（以前は前の箱の下端と比べて 10 のまま）。 */
    @Test
    void negativeMarginDoesNotPullAClearedBoxAboveTheFloat() {
        assertEquals(70, at(FLOAT + "<div id=c style='clear:left;margin-top:-40px;height:10px'></div>", "c")[1], EPS);
    }

    /**
     * min-height で伸びた親（使った高さ 100 が中身の auto の高さ 30 と違う）の最後の子の下の余白は、親の下の余白と相殺せず外へ渡さない（中にも
     * 入れない）。後ろの箱は親の下端（100）に来る（以前は 30 + 550 = 580）。
     */
    @Test
    void minHeightStopsTheLastChildMarginFromEscaping() {
        String body = "<div style='min-height:100px'><div style='height:30px;margin-bottom:550px'></div></div><div id=f style='height:5px'></div>";
        assertEquals(100, at(body, "f")[1], EPS);
    }

    /** min-height が効かない（中身の方が高い）親は、これまでどおり最後の子の下の余白を外へ渡す。 */
    @Test
    void unclampedParentStillCollapsesTheLastChildMargin() {
        String body = "<div style='min-height:10px'><div style='height:30px;margin-bottom:50px'></div></div><div id=f style='height:5px'></div>";
        assertEquals(80, at(body, "f")[1], EPS);
    }

    /** letter-spacing は節の最後の字の後ろにも足すので、{@code <br>} で割った 2 節と改行を保った 1 節の縮めた幅が同じ。 */
    @Test
    void letterSpacingDoesNotDependOnHowTextIsSplitIntoNodes() {
        String common = "display:inline-block;letter-spacing:5px";
        float br = at("<div id=a style='" + common + "'>abc<br>de</div>", "a")[2];
        float pre = at("<div id=b style='" + common + ";white-space:pre'>abc\nde</div>", "b")[2];
        assertEquals(br, pre, EPS);
    }

    /** % の letter-spacing は自分の font-size（20px）が基準: 10% は 1 字ごとに 2px（以前は 0）。 */
    @Test
    void percentLetterSpacingUsesTheFontSize() {
        float plain = at("<span id=a style='display:inline-block'>abcd</span>", "a")[2];
        float spaced = at("<span id=a style='display:inline-block;letter-spacing:10%'>abcd</span>", "a")[2];
        assertEquals(plain + 4 * 2, spaced, EPS);
    }
}
