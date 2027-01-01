package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-326 ④: アンカーの矩形を、包含ブロックの書字方向・向きの文脈で読む番人（{@code Anchors}・{@code AnchorPlacement}）。
 * 書字方向の根の中のアンカー・rtl の包含ブロックの論理の語（{@code anchor(start)}・{@code position-area} の {@code inline-start}）。
 */
class AnchorContextTest {
    private static final float EPS = 0.5f;

    private static float[] at(String body, String id) {
        float[] b = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 400, 300).frame(), id);
        assertNotNull(b, id);
        return b;
    }

    /** 縦書きの根の中のアンカー: 根の論理の軸の位置を包含ブロック（初期包含ブロック）の物理へ写して読む。 */
    @Test
    void anchorInsideVerticalRootIsReadPhysically() {
        float[] t = at("<div style='writing-mode:vertical-rl;width:200px;height:100px'>"
                + "<div style='anchor-name:--a;width:30px;height:40px;margin-top:20px'></div></div>"
                + "<div id=t style='position:absolute;left:anchor(--a left);top:anchor(--a top);width:10px;height:10px'></div>", "t");
        assertEquals(170, t[0], EPS);
        assertEquals(20, t[1], EPS);
    }

    /** 縦書きの根の中の流れの深いところのアンカー（根の中のブロックの子）。 */
    @Test
    void nestedAnchorInsideVerticalLrRoot() {
        float[] t = at("<div style='writing-mode:vertical-lr;width:200px;height:100px'>"
                + "<div style='width:50px'></div><div style='padding-left:5px'><div style='anchor-name:--a;width:30px;height:40px;margin-top:10px'></div></div></div>"
                + "<div id=t style='position:absolute;left:anchor(--a right);top:anchor(--a bottom);width:10px;height:10px'></div>", "t");
        assertEquals(50 + 5 + 30, t[0], EPS);
        assertEquals(10 + 40, t[1], EPS);
    }

    /** 包含ブロックが縦書き: 物理の {@code top}/{@code left} は物理の辺で読む。 */
    @Test
    void verticalContainingBlockPhysicalInsets() {
        float[] t = at("<div style='writing-mode:vertical-rl;position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:40px;top:60px;width:30px;height:20px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;left:anchor(--a right);top:anchor(--a bottom);width:10px;height:10px'></div></div>", "t");
        assertEquals(70, t[0], EPS);
        assertEquals(80, t[1], EPS);
    }

    /** rtl の包含ブロックの {@code anchor(start)}: インラインの軸の始めは右の辺。 */
    @Test
    void rtlAnchorStartIsTheRightEdge() {
        float[] t = at("<div style='direction:rtl;position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:50px;top:20px;width:40px;height:30px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;left:anchor(--a start);top:anchor(--a end);width:10px;height:10px'></div></div>", "t");
        assertEquals(90, t[0], EPS);
        assertEquals(50, t[1], EPS);
    }

    /** rtl の包含ブロックの {@code position-area: inline-start}: アンカーの右（物理）に置き、アンカーへ寄せる。 */
    @Test
    void rtlPositionAreaInlineStartIsRightOfAnchor() {
        float[] t = at("<div style='direction:rtl;position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:50px;top:20px;width:40px;height:30px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;position-anchor:--a;position-area:inline-start block-end;width:10px;height:10px'></div></div>", "t");
        assertEquals(90, t[0], EPS);
        assertEquals(50, t[1], EPS);
    }

    /** ltr なら同じ指定は左。 */
    @Test
    void ltrPositionAreaInlineStartIsLeftOfAnchor() {
        float[] t = at("<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:50px;top:20px;width:40px;height:30px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;position-anchor:--a;position-area:inline-start block-end;width:10px;height:10px'></div></div>", "t");
        assertEquals(40, t[0], EPS);
        assertEquals(50, t[1], EPS);
    }

    /** rtl の {@code flip-start}: 包含ブロックの始めの辺どうし（右上）を軸に裏返す。 */
    @Test
    void rtlFlipStartUsesTheInlineStartCorner() {
        float[] t = at("<div style='direction:rtl;position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:250px;top:170px;width:40px;height:20px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;position-anchor:--a;top:anchor(bottom);right:anchor(right);width:30px;height:60px;"
                + "position-try-fallbacks:flip-start'></div></div>", "t");
        // 下に入らない（170+20+60 > 200）。flip-start は top↔right（rtl の始めの角は右上）: right = anchor(bottom) の写し、top = anchor(right) の写し
        assertEquals(190, t[0], EPS);
        assertEquals(170, t[1], EPS);
        assertEquals(60, t[2], EPS);
        assertEquals(30, t[3], EPS);
    }

    /** アンカーが無い {@code anchor()} は代わりの値（CSS Anchor Positioning 1 §2.2）。 */
    @Test
    void missingAnchorUsesFallback() {
        float[] t = at("<div style='position:relative;width:300px;height:200px'>"
                + "<div id=t style='position:absolute;left:anchor(--none right, 25px);top:anchor(--none bottom, 10%);width:10px;height:10px'></div></div>", "t");
        assertEquals(25, t[0], EPS);
        assertEquals(20, t[1], EPS);
    }

    /** {@code inside}・{@code outside} は inset の辺で決まる（{@code left: anchor(outside)} はアンカーの右の辺）。 */
    @Test
    void insideAndOutsideFollowTheInsetSide() {
        float[] t = at("<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:50px;top:20px;width:40px;height:30px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;position-anchor:--a;left:anchor(outside);bottom:anchor(inside);width:10px;height:10px'></div></div>", "t");
        assertEquals(90, t[0], EPS);
        assertEquals(50 - 10, t[1], EPS);
    }

    /** 縦書きの包含ブロックの {@code position-area}: 物理の語は物理の向きで読む。 */
    @Test
    void verticalContainingBlockPositionAreaPhysicalWords() {
        float[] t = at("<div style='writing-mode:vertical-rl;position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:100px;top:60px;width:30px;height:20px;anchor-name:--a'></div>"
                + "<div id=t style='position:absolute;position-anchor:--a;position-area:right bottom;width:10px;height:10px'></div></div>", "t");
        assertEquals(130, t[0], EPS);
        assertEquals(80, t[1], EPS);
    }
}
