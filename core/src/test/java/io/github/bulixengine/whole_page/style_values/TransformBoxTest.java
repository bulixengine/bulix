package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.whole_page.motion.MotionTestPage;
import io.github.bulixengine.whole_page.motion.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * BX-323B の 1: HTML の箱の {@code transform-box}（CSS Transforms 1 §6.2）。{@code content-box}・{@code fill-box} は内容の箱、{@code border-box}・
 * {@code stroke-box}・{@code view-box}（初期値）は境界の箱を、原点と割合の移動の基準にする。枠と余白の偏った箱で、静止・補間の途中の絵、
 * 当たり判定、CSSOM の矩形が同じ基準を使うことを照らす。
 *
 * <p>何が壊れていたか: {@code transform-box} は SVG の要素だけが読み、HTML の箱はどの値でも境界の箱を基準にした。</p>
 */
class TransformBoxTest {
    /** 境界の箱 (60, 40) 60×30、内容の箱 (80, 50) 40×20。左の枠は青、残りは赤。 */
    private static final String BOX = "#b{position:absolute;left:60px;top:40px;width:40px;height:20px;border-left:20px solid rgb(0,0,255);"
            + "padding-top:10px;background:rgb(255,0,0);transform-origin:0 0;";
    private static final int RED = 0xFF0000, BLUE = 0x0000FF, WHITE = 0xFFFFFF;

    private static MotionTestPage page(String css) {
        return new MotionTestPage(css, "<div id='b'></div>", 1_000);
    }

    private static float[] rect(MotionTestPage p) {
        var r = p.el("b").getBoundingClientRect();
        return new float[]{(float) r.getX(), (float) r.getY(), (float) r.getWidth(), (float) r.getHeight()};
    }

    private static String hit(MotionTestPage p, float x, float y) {
        var h = p.view.ui().hitTest(x, y);
        HtmlNode n = h == null ? null : h.node();
        return n == null ? "" : String.valueOf(n.getAttribute("id"));
    }

    /** 内容の箱の左上 (80, 50) の周りに 90° 回す: 境界の箱は (60, 30)〜(90, 90)。 */
    @Test
    void contentBoxMovesTheOrigin() {
        for (String box : new String[]{"content-box", "fill-box"}) {
            try (MotionTestPage p = page(BOX + "transform:rotate(90deg);transform-box:" + box + "}")) {
                assertArrayEquals(new float[]{60, 30, 30, 60}, rect(p), 0.01f, box);
                assertEquals(RED, p.rgb(70, 80), box + ": 中身は下");
                assertEquals(BLUE, p.rgb(70, 40), box + ": 左の枠は上");
                assertEquals(WHITE, p.rgb(100, 60), box + ": 元の位置には無い");
                assertEquals("b", hit(p, 70, 80), box);
                assertNotEquals("b", hit(p, 100, 60), box);
                assertEquals(box, p.computed("b", "transform-box"));
            }
        }
    }

    /** 初期値と境界の箱の 3 つは、境界の箱の左上 (60, 40) の周りに回す: (30, 40)〜(60, 100)。 */
    @Test
    void borderBoxKeywordsKeepTheBorderBox() {
        for (String box : new String[]{"", "transform-box:view-box", "transform-box:border-box", "transform-box:stroke-box"}) {
            try (MotionTestPage p = page(BOX + "transform:rotate(90deg);" + box + "}")) {
                assertArrayEquals(new float[]{30, 40, 30, 60}, rect(p), 0.01f, box);
                assertEquals(RED, p.rgb(40, 90), box);
                assertEquals("b", hit(p, 40, 90), box);
            }
        }
    }

    /** 既定の原点（50% 50%）と割合の移動も内容の箱の大きさで解く。 */
    @Test
    void percentagesUseTheContentBox() {
        try (MotionTestPage p = page(BOX + "transform:translate(100%,50%);transform-box:content-box}");
             MotionTestPage q = page(BOX + "transform:scale(2);transform-origin:50% 50%;transform-box:content-box}")) {
            assertArrayEquals(new float[]{100, 50, 60, 30}, rect(p), 0.01f, "40×20 の 100%・50%");
            // 内容の箱の中心 (100, 60) から 2 倍: (100 − 40·2, 60 − 20·2)
            assertArrayEquals(new float[]{20, 20, 120, 60}, rect(q), 0.01f, "中心は (100, 60)");
        }
    }

    /** 遷移とキーフレームの途中も同じ基準。絵・当たり判定・CSSOM の値がそろう。 */
    @Test
    void motionUsesTheSameBox() {
        String moving = "transform-box:content-box;transition:transform 1s linear}#b.go{transform:translateX(100%)}";
        try (MotionTestPage p = page(BOX + "transform:translateX(0%);" + moving)) {
            p.el("b").setAttribute("class", "go");
            p.frame(1_100);
            p.frame(1_600);
            assertMoved(p, 20f, "遷移の途中");
            p.frame(2_200);
            assertMoved(p, 40f, "遷移の後");
        }
        try (MotionTestPage p = page("@keyframes k{from{transform:translateX(0%)}to{transform:translateX(100%)}}"
                + BOX + "transform-box:content-box;animation:k 1s linear both}")) {
            p.frame(1_500);
            assertMoved(p, 20f, "キーフレームの途中");
        }
        try (MotionTestPage p = page("@keyframes k{from{transform:rotate(0deg)}to{transform:rotate(180deg)}}"
                + BOX + "transform-box:content-box;animation:k 1s linear both}")) {
            p.frame(1_500); // 90°
            assertArrayEquals(new float[]{60, 30, 30, 60}, rect(p), 0.1f, "静的な変形が無くても原点は内容の箱");
            assertEquals(RED, p.rgb(70, 80));
            assertEquals(BLUE, p.rgb(70, 40));
            assertEquals("b", hit(p, 70, 80));
        }
    }

    private static void assertMoved(MotionTestPage p, float dx, String when) {
        assertEquals(60f + dx, rect(p)[0], 0.01f, when);
        assertEquals("matrix(1, 0, 0, 1, " + Math.round(dx) + ", 0)", p.computed("b", "transform").replace("translateX(100%)", "matrix(1, 0, 0, 1, 40, 0)"), when);
        assertEquals(BLUE, p.rgb(60 + Math.round(dx) + 1, 60), when);
        assertEquals(WHITE, p.rgb(60 + Math.round(dx) - 2, 60), when);
        assertEquals("b", hit(p, 60 + dx + 1, 60), when);
    }

    /** 枠の幅・余白・{@code transform-box} の変化は、同じフレームで原点を移す（最初から作った絵と同じ）。 */
    @Test
    void changingTheBoxMovesTheOrigin() {
        try (MotionTestPage p = page(BOX + "transform:rotate(90deg);transform-box:content-box}")) {
            p.el("b").setAttribute("style", "border-left-width:10px");
            p.frame(1_100);
            assertArrayEquals(new float[]{50, 40, 30, 50}, rect(p), 0.01f, "内容の箱の左上は (70, 50)");
            assertEquals(BLUE, p.rgb(60, 45));
            p.el("b").setAttribute("style", "transform-box:border-box");
            p.frame(1_200);
            assertArrayEquals(new float[]{30, 40, 30, 60}, rect(p), 0.01f);
            assertEquals(RED, p.rgb(40, 90));
            assertEquals(WHITE, p.rgb(80, 35), "前の位置は消える");
        }
    }
}
