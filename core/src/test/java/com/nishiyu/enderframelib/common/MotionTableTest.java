package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.MotionTable;
import com.nishiyu.enderframelib.core.css.StyleMotionLog;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 論理の側の補間の不変の表（M9-4 ③ の 1）: ビューがフレームを確定するたびに公開する {@link MotionTable} が、要素・疑似要素ごとに遷移の
 * プロパティ・型付きの両端・開始時刻・長さ・遅れ・時間関数を持ち、後のフレームの変更で変わらず、どのスレッドからも読める。文書から外した要素の
 * 補間は捨てる。
 *
 * <p>直す前: 補間の状態は {@code StyleAnimator} の中の可変の表（節の弱い参照 → 書き換える項）で、外から読む形が無かった。端は字句のままで、
 * 標本のたびに両端を読み直した。外した要素の項は節が残る限り表に残り、同じ節を戻すと前の遷移の途中の値から続いた。</p>
 */
class MotionTableTest {
    private static final long T0 = 5_000L;

    private static MotionTable table(MotionTestPage page) {
        return page.view.ui().interactionState().motionTable();
    }

    @Test
    void publishedTableHoldsTypedEndpointsAndTimingPerElementAndPseudo() {
        String css = "#b{width:10px;height:4px;background:rgb(255,0,0);border-top:0 solid rgb(0,0,0);"
                + "transition:width 1s ease-in 200ms,border-top-color 500ms linear}"
                + "#b.go{width:110px;border-top-color:rgb(0,0,255)}"
                + "#b::before{content:'';display:block;height:2px;width:0px;transition:width 400ms linear -100ms}#b.go::before{width:40px}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            assertTrue(table(page).isEmpty(), "動くものが無ければ空の表");
            HtmlElement b = page.el("b");
            b.setAttribute("class", "go");
            page.frame(T0);
            MotionTable t = table(page);
            assertEquals(2, t.size(), "要素と ::before");

            MotionTable.Element el = t.get(b, StyleMotionLog.ELEMENT);
            assertNotNull(el);
            MotionTable.Transition width = el.transition("width");
            assertNotNull(width);
            assertEquals("px", width.from().unit(), "端は型付きに読んだ値");
            assertEquals(10.0, width.from().number(), 1e-9);
            assertEquals(110.0, width.to().number(), 1e-9);
            assertEquals("px", width.to().unit());
            assertEquals(T0, width.startMs());
            assertEquals(1_000, width.durationMs());
            assertEquals(200, width.delayMs());
            assertEquals("ease-in", width.easing().text());

            MotionTable.Transition border = el.transition("border-top-color");
            assertNotNull(border);
            assertEquals(0xFF000000, border.from().argb());
            assertEquals(0xFF0000FF, border.to().argb());
            assertEquals(500, border.durationMs());
            assertEquals("linear", border.easing().text());

            MotionTable.Transition before = t.get(b, StyleMotionLog.BEFORE).transition("width");
            assertNotNull(before, "疑似要素も同じ表");
            assertEquals(0.0, before.from().number(), 1e-9);
            assertEquals(40.0, before.to().number(), 1e-9);
            assertEquals(400, before.durationMs());
            assertEquals(-100, before.delayMs(), "負の遅れはそのまま（途中から）");
            assertNull(t.get(b, StyleMotionLog.AFTER));

            // 表の値と算出値が同じ時刻で一致する（遅れの 200 ms の後、ease-in の途中）
            page.frame(T0 + 700);
            String sampled = table(page).sample(b, StyleMotionLog.ELEMENT, T0 + 700).get("width");
            assertNotNull(sampled);
            float mid = Float.parseFloat(sampled.replace("px", ""));
            assertTrue(mid > 10f && mid < 60f, "ease-in の前半は線形より遅い: " + mid);
            assertEquals(mid, page.px("b", "width"), 0.01f, "算出値は表の値");
        }
    }

    @Test
    void publishedTableDoesNotChangeWithLaterFramesAndIsReadableFromAnyThread() throws Exception {
        String css = "#b{width:10px;height:4px;background:rgb(255,0,0);transition:width 1s linear}#b.go{width:110px}#b.back{width:30px}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            HtmlElement b = page.el("b");
            b.setAttribute("class", "go");
            page.frame(T0);
            MotionTable first = table(page);
            MotionTable.Transition started = first.get(b, StyleMotionLog.ELEMENT).transition("width");
            Map<String, String> atHalf = first.sample(b, StyleMotionLog.ELEMENT, T0 + 500);
            assertEquals("60px", atHalf.get("width"));

            // 途中で目標を替える（今の値から新しい遷移）・終える
            page.frame(T0 + 500);
            b.setAttribute("class", "back");
            page.frame(T0 + 600);
            MotionTable second = table(page);
            assertNotSame(first, second, "変更は新しい表として公開する");
            MotionTable.Transition retargeted = second.get(b, StyleMotionLog.ELEMENT).transition("width");
            assertEquals(70.0, retargeted.from().number(), 1e-9, "走っている遷移の今の値から");
            assertEquals(30.0, retargeted.to().number(), 1e-9);
            assertEquals(T0 + 600, retargeted.startMs());
            page.frame(T0 + 1_700);
            page.frame(T0 + 1_800);
            assertTrue(table(page).isEmpty(), "終えた遷移は次の表から消える");

            // 先に公開した表は後のフレームで変わらない
            assertSame(started, first.get(b, StyleMotionLog.ELEMENT).transition("width"));
            assertEquals(atHalf, first.sample(b, StyleMotionLog.ELEMENT, T0 + 500));
            assertEquals(1, first.size());

            // 公開した表は別のスレッドから読める（論理のスレッドの外で同じ値）
            MotionTable published = second;
            String other = CompletableFuture.supplyAsync(() -> published.sample(b, StyleMotionLog.ELEMENT, T0 + 800).get("width")).get();
            assertEquals(published.sample(b, StyleMotionLog.ELEMENT, T0 + 800).get("width"), other);
        }
    }

    @Test
    void idleFramesKeepThePublishedTable() {
        String css = "#b{width:10px;height:4px;transition:width 1s linear}#b.go{width:110px}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            MotionTable idle = table(page);
            page.frame(T0);
            page.frame(T0 + 16);
            assertSame(idle, table(page), "変化の無いフレームは表を作り直さない");
        }
    }

    @Test
    void removingAnElementCancelsItsTransitions() {
        String css = "#b{width:10px;height:4px;background:rgb(255,0,0);transition:width 1s linear}#b.go{width:110px}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='w'><div id='b'></div></div>", T0 - 100)) {
            HtmlElement b = page.el("b");
            HtmlNode parent = page.el("w");
            b.setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 300);
            assertEquals(40f, page.px("b", "width"), 0.01f);

            parent.removeChild(b);
            page.frame(T0 + 400);
            assertTrue(table(page).isEmpty(), "文書から外した要素の補間を捨てる");
            assertFalse(page.view.ui().interactionState().animator().isRunning(T0 + 400));

            parent.appendChild(b); // 戻した要素は前のスタイルの無い要素（遷移を続けない）
            page.frame(T0 + 500);
            assertEquals(110f, page.px("b", "width"), 0.01f);
            assertEquals(110, page.redWidth(1), "画素も終点の幅");
            assertTrue(table(page).isEmpty());
        }
    }
}
