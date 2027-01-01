package io.github.bulixengine.whole_page.scrolling;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.api.cssom.ScrollOptions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code scroll-behavior: smooth}（CSSOM View §13）: その箱へのプログラムからのスクロール（{@code scrollTop}・{@code scrollTo}・
 * {@code scrollIntoView}）は目標だけを置き、ホイールと同じ減速でビューの時刻ごとに近づける。指定の無い箱はすぐに動く。
 */
class ScrollBehaviorTest {

    private static String page(String behavior) {
        return "<html><body style=\"margin:0\"><div id=\"s\" style=\"overflow:auto;width:100px;height:100px;scroll-behavior:" + behavior + "\">"
                + "<div style=\"height:800px\"></div><div id=\"t\" style=\"height:20px\">t</div><div style=\"height:400px\"></div></div></body></html>";
    }

    private static View surface(String behavior) {
        View s = BulixEngine.html(page(behavior)).size(120, 120).systemFonts(false).manualTime().build();
        s.frame(0, true);
        return s;
    }

    /** smooth の箱は、設定した直後はまだ動かず、16 ms おきのフレームで単調に近づいて目標に着く。算出値は {@code smooth}。 */
    @Test
    void smoothBoxApproachesTheTargetFrameByFrame() {
        try (View s = surface("smooth")) {
            var box = s.window().getDocument().getElementById("s");
            assertEquals("smooth", s.window().getComputedStyle(box).getPropertyValue("scroll-behavior"));
            box.setScrollTop(400);
            assertEquals(0f, box.getScrollTop(), "目標を置いただけ");
            List<Float> path = new ArrayList<>();
            for (long t = 16; t <= 1000; t += 16) {
                s.frame(t, false);
                path.add((float) box.getScrollTop());
            }
            assertTrue(path.get(0) > 0f && path.get(0) < 400f, "最初のフレームで途中まで: " + path.get(0));
            for (int i = 1; i < path.size(); i++) assertTrue(path.get(i) >= path.get(i - 1), "戻らない: " + path);
            assertEquals(400f, path.get(path.size() - 1), "目標に着く");
        }
    }

    /** 指定の無い（auto の）箱は、設定した直後に動く。 */
    @Test
    void autoBoxJumpsImmediately() {
        try (View s = surface("auto")) {
            var box = s.window().getDocument().getElementById("s");
            box.setScrollTop(400);
            assertEquals(400f, box.getScrollTop());
        }
    }

    /** smooth の箱の中の要素への scrollIntoView も減速して進み、最後に要素が箱の上端に来る。 */
    @Test
    void scrollIntoViewIsSmoothInASmoothBox() {
        try (View s = surface("smooth")) {
            var box = s.window().getDocument().getElementById("s");
            s.window().getDocument().getElementById("t").scrollIntoView();
            assertEquals(0f, box.getScrollTop());
            s.frame(16, false);
            float first = (float) box.getScrollTop();
            assertTrue(first > 0f && first < 800f, "途中: " + first);
            for (long t = 32; t <= 1000; t += 16) s.frame(t, false);
            assertEquals(800f, box.getScrollTop());
        }
    }

    /** 減速の最中に、即時に動かす箱へ戻した（auto にした）あとのスクロールは即時で、前の減速を取り消す。 */
    @Test
    void anInstantScrollCancelsTheSmoothOne() {
        try (View s = surface("smooth")) {
            var box = s.window().getDocument().getElementById("s");
            box.setScrollTop(400);
            s.frame(16, false);
            box.setAttribute("style", "overflow:auto;width:100px;height:100px");
            s.frame(32, false); // 再スタイルで auto に戻る（この 1 フレームはまだ減速の目標へ進む）
            box.setScrollTop(10);
            assertEquals(10f, box.getScrollTop());
            for (long t = 48; t <= 600; t += 16) s.frame(t, false);
            assertEquals(10f, box.getScrollTop(), "取り消した減速の目標へは戻らない");
        }
    }

    /** {@code scrollIntoView} の {@code behavior} は、箱の指定より強い。{@code "instant"} は減速の最中でもすぐに着き、前の目標へは戻らない。 */
    @Test
    void theCallChoosesTheBehavior() {
        try (View s = surface("auto")) {
            var box = s.window().getDocument().getElementById("s");
            s.window().getDocument().getElementById("t").scrollIntoView(new ScrollIntoViewOptions().setBehavior("smooth"));
            assertEquals(0f, box.getScrollTop());
            s.frame(16, false);
            assertTrue(box.getScrollTop() > 0 && box.getScrollTop() < 800, "途中: " + box.getScrollTop());
            for (long t = 32; t <= 1000; t += 16) s.frame(t, false);
            assertEquals(800f, box.getScrollTop());
        }
        try (View s = surface("smooth")) {
            var box = s.window().getDocument().getElementById("s");
            var target = s.window().getDocument().getElementById("t");
            box.setScrollTop(300);
            s.frame(16, false);
            target.scrollIntoView(new ScrollIntoViewOptions().setBehavior("instant").setBlock("end"));
            assertEquals(720f, box.getScrollTop());
            for (long t = 32; t <= 1000; t += 16) s.frame(t, false);
            assertEquals(720f, box.getScrollTop(), "止めた減速の目標へは戻らない");
            target.scrollIntoView(new ScrollIntoViewOptions().setBlock("center"));
            assertEquals(720f, box.getScrollTop(), "auto は箱の指定（smooth）に従う");
            for (long t = 1016; t <= 2000; t += 16) s.frame(t, false);
            assertEquals(760f, box.getScrollTop());
        }
    }

    /** 辞書の値は書いたものが読め、名前でない値は断る（Web IDL の列挙。{@code TypeError} に当たる）。 */
    @Test
    void theOptionsTakeOnlyTheStandardNames() {
        ScrollIntoViewOptions o = new ScrollIntoViewOptions();
        assertEquals("start nearest auto", o.getBlock() + " " + o.getInline() + " " + o.getBehavior());
        o.setBlock("end").setInline("center").setBehavior("smooth");
        assertEquals("end center smooth", o.getBlock() + " " + o.getInline() + " " + o.getBehavior());
        assertThrows(IllegalArgumentException.class, () -> o.setBlock("top"));
        assertThrows(IllegalArgumentException.class, () -> o.setInline("Start"));
        assertThrows(IllegalArgumentException.class, () -> o.setBehavior("fast"));
        ScrollOptions base = new ScrollOptions().setBehavior("instant");
        assertEquals("instant", base.getBehavior());
    }
}
