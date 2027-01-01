package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-181: 断片の到達範囲（{@link ScrollableOverflow}。旧 {@code ScrollExtentCalc.updateScrollExtent} の移植）。
 * 結果は {@code {scrollWidth, scrollHeight, 子孫のはみ出しの右端, 下端}}。期待値は固定の大きさの箱から手で求めた数。
 */
class ScrollableOverflowTest {
    private static final float EPS = 0.02f;

    private static float[] of(String body, String id) {
        SpikeView v = new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        ScrollableOverflow.Reach r = ScrollableOverflow.of(f, new IdentityHashMap<>(), v.layout.session());
        return new float[]{r.scrollW(), r.scrollH(), r.right(), r.bottom()};
    }

    /** 行末にぶら下がる {@code pre-wrap} の空白はスクロールの幅を広げない（CSS Text 3 §4.1.3。BX-345 ⑬。以前は横のスクロールバーができた）。 */
    @Test
    void hangingSpacesDoNotWidenTheScrollableOverflow() {
        float w = io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace.INSTANCE.advance("XX",
                io.github.bulixengine.core.l1_base.text.text_types.FontStyle.DEFAULT.withSize(16));
        float[] r = of("<div id=s style='overflow-x:auto;height:100px;font-size:16px;white-space:pre-wrap;width:" + w + "px'>XX       XX</div>", "s");
        assertEquals(w, r[0], 0.5f);
    }

    @Test
    void scrollContainerReachesItsTallChildPlusEndPadding() {
        // 内容の幅 100・高さ 50、padding 5。子は 300 x 200 で余白 10: 到達範囲は 5 + 10 + 300 + 10(右の余白) + 5 = 330、
        // 5 + 10 + 200 + 10(下の余白。BFC の根なので突き抜けない) + 5 = 230
        float[] r = of("<div id=s style='overflow:auto;width:100px;height:50px;padding:5px'>"
                + "<div style='width:300px;height:200px;margin:10px'></div></div>", "s");
        assertArrayEquals(new float[]{330, 230, 315, 215}, r, EPS);
    }

    @Test
    void fittingContentKeepsTheBoxSize() {
        float[] r = of("<div id=s style='width:100px;height:50px'><div style='height:20px'></div></div>", "s");
        assertArrayEquals(new float[]{100, 50, 100, 50}, r, EPS);
    }

    @Test
    void absoluteChildrenOfTheBoxAndNonClippingDescendantsOverflow() {
        // 自分が包含ブロックの絶対配置の子は数える（CSS Overflow 3 §2.2。Chrome も 500 x 500）。clip しない子の中のはみ出し（子 50 x 30 の中の 80 x 90）は伝わる。clip する子の中は伝わらない
        float[] r = of("<div id=s style='width:100px;height:50px;position:relative'>"
                + "<div style='position:absolute;left:0;top:0;width:500px;height:500px'></div>"
                + "<div style='width:50px;height:30px'><div style='width:80px;height:90px'></div></div>"
                + "<div style='width:50px;height:10px;overflow:hidden'><div style='width:400px;height:400px'></div></div></div>", "s");
        assertArrayEquals(new float[]{500, 500, 500, 500}, r, EPS);
    }

    @Test
    void absoluteChildrenOfAnotherBoxDoNotOverflow() {
        // 包含ブロックが外にある絶対配置の子は、この箱のはみ出しではない（Chrome も 100 x 50）
        float[] r = of("<div id=s style='width:100px;height:50px'><div style='position:absolute;left:0;top:0;width:500px;height:500px'></div></div>", "s");
        assertArrayEquals(new float[]{100, 50, 100, 50}, r, EPS);
    }

    @Test
    void absoluteChildrenBeforeTheOriginDoNotOverflow() {
        // 左上へ出た分は、スクロールで届かないので数えない（Chrome も 100 x 50）
        float[] r = of("<div id=s style='width:100px;height:50px;position:relative'>"
                + "<div style='position:absolute;left:-400px;top:-400px;width:200px;height:200px'></div></div>", "s");
        assertArrayEquals(new float[]{100, 50, 100, 50}, r, EPS);
    }

    @Test
    void manyChunkFlowFoldsTheChunksAndDropsOnlyTheLastEscapingMargin() {
        // 100 子（チャンク 4 つ）を高さ 10 で積む。70 番目の子だけ幅 300（3 つ目のチャンクの中のはみ出し）、最後の子の下の余白 40 は突き抜けるので
        // 数えない（BX-228: 一様なチャンクはチャンクの原点からの到達範囲を足し、最後の流れのブロックの子を含むチャンクだけ余白を除いた値）
        StringBuilder sb = new StringBuilder("<div id=s style='width:100px'>");
        for (int i = 1; i <= 100; i++) {
            sb.append("<div style='height:10px").append(i == 70 ? ";width:300px" : "").append(i == 100 ? ";margin-bottom:40px" : "").append("'></div>");
        }
        float[] r = of(sb.append("</div>").toString(), "s");
        assertArrayEquals(new float[]{300, 1000, 300, 1000}, r, EPS);
    }

    @Test
    void escapingBottomMarginOfTheLastChildIsNotCounted() {
        // 高さ auto・下の padding も border も無い箱: 最後の子の下の余白 40 は外へ突き抜けるので数えない（高さ 20 = 子の高さ）
        float[] r = of("<div id=s style='width:100px'><div style='height:20px;margin-bottom:40px'></div></div>", "s");
        assertArrayEquals(new float[]{100, 20, 100, 20}, r, EPS);
    }

    @Test
    void bottomPaddingBorderOrDefiniteHeightKeepTheLastMarginInside() {
        // 下の padding・下の border・確定した高さのどれかがあると、最後の子の下の余白は突き抜けず到達範囲に入る（BX-292: 縁を
        // BoxGeometry を作らずに読むようにしたので、突き抜けの判定の 3 つの条件を 1 つずつ確かめる）。padding と border の箱は高さ auto で
        // 余白を含んで 20 + 40 + 縁 になり、高さ 30 の箱は中身の到達範囲 20 + 40 = 60 が箱からはみ出す
        String child = "<div style='height:20px;margin-bottom:40px'></div>";
        assertArrayEquals(new float[]{100, 64, 100, 64}, of("<div id=s style='width:100px;padding-bottom:4px'>" + child + "</div>", "s"), EPS);
        assertArrayEquals(new float[]{100, 63, 100, 63}, of("<div id=s style='width:100px;border-bottom:3px solid red'>" + child + "</div>", "s"), EPS);
        assertArrayEquals(new float[]{100, 60, 100, 30}, of("<div id=s style='width:100px;height:30px'>" + child + "</div>", "s"), EPS);
    }

    @Test
    void percentMarginsOfChildrenResolveAgainstTheContainingBlockWidth() {
        // 子の右と下の余白 10% は包含ブロックの幅 200 の 10% = 20。到達範囲は 左右の padding と border（3 + 2）の内側から測る:
        // 横 2 + 3 + 300 + 20 + 3 + 2 = 330、縦 2 + 3 + 50 + 20 + 3 + 2 = 80（BFC の根なので余白は突き抜けない）
        float[] r = of("<div id=s style='overflow:hidden;width:200px;height:40px;padding:3px;border:2px solid red'>"
                + "<div style='width:300px;height:50px;margin-right:10%;margin-bottom:10%'></div></div>", "s");
        assertArrayEquals(new float[]{330, 80, 305, 55}, r, EPS);
    }

    @Test
    void inlineAtomsReachWithTheirRightMargin() {
        // 行の中の inline-block（80 x 30、右の余白 25）: 到達範囲の右端は余白を含めた 105、子孫のはみ出しは border-box の右端 80
        float[] r = of("<div id=s style='width:50px;height:10px;line-height:0'>"
                + "<span style='display:inline-block;width:80px;height:30px;margin-right:25px'></span></div>", "s");
        assertEquals(105, r[0], EPS);
        assertEquals(80, r[2], EPS);
    }
}
