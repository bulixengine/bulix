package io.github.bulixengine.whole_page.scrolling;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 止まったポインタの下をスクロールで中身が動いたら、次のフレームで {@code :hover} を当て直す（BX-353。Chrome もスクロールの後の次のフレームの
 * 初めに当て直す）。Chrome との表示の照合で見つけた: ホイールで回した後も、ポインタの下から外れた行が {@code :hover} のまま赤く、ポインタの
 * 下に来た行は当たらなかった。
 */
class HoverAfterScrollTest {

    private static final int ROW = 40;

    private static String html() {
        StringBuilder sb = new StringBuilder("<!DOCTYPE html><html><head><style>body{margin:0} #s{height:400px;overflow-y:auto}"
                + " .r{height:" + ROW + "px} .r:hover{background:#c00}</style></head><body><div id=s>");
        for (int i = 0; i < 50; i++) sb.append("<div class=r id=r").append(i).append(">row ").append(i).append("</div>");
        return sb.append("</div></body></html>").toString();
    }

    private static String hovered(StandaloneHost h) {
        var n = h.ui().interactionState().hoveredNode();
        return n == null ? null : n.getId();
    }

    @Test
    void wheelScrollUnderAStillPointerMovesTheHover() {
        StandaloneHost h = new StandaloneHost(html(), 400, 400, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 400)) {
            long t = 0;
            h.frame(t += 16, be, true);
            h.mouseMove(100, 5 * ROW + 10); // r5 の上
            h.frame(t += 16, be, true);
            assertEquals("r5", hovered(h));
            h.device().wheelStep(ROW);
            h.input().scrolling().wheel(100, 5 * ROW + 10, 0, -2); // 2 行下へ: ポインタの下は r7
            h.frame(t += 16, be, true);
            assertEquals("r7", hovered(h), "スクロールの後のフレームで、ポインタの下に来た行が :hover になる");
            Element r5 = h.document().getElementById("r5"), r7 = h.document().getElementById("r7");
            assertEquals("rgb(204, 0, 0)", h.document().getDefaultView().getComputedStyle(r7).getPropertyValue("background-color"));
            assertEquals("rgba(0, 0, 0, 0)", h.document().getDefaultView().getComputedStyle(r5).getPropertyValue("background-color"), "外れた行は戻る");
            // スクロールの量を直に書いても同じ（scrollTop）
            h.document().getElementById("s").setScrollTop(0);
            h.frame(t += 16, be, true);
            assertEquals("r5", hovered(h));
        } finally {
            h.close();
        }
    }

    /** 減速するスクロール（窓のホイール）は、そのフレームのスクロール量で当てる（次のフレームまで遅れない。同じ時刻で描き直しても変わらない）。 */
    @Test
    void glidingScrollHoversTheRowUnderThePointerOnEveryFrame() {
        StandaloneHost h = new StandaloneHost(html(), 400, 400, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 400)) {
            long t = 0;
            h.frame(t += 16, be, true);
            int y = 2 * ROW + 10;
            h.mouseMove(100, y);
            h.frame(t += 16, be, true);
            h.scroll(0, -3); // 3 目盛り下へ（減速して数フレームで動く）
            var scroller = h.document().getElementById("s");
            float last = -1;
            for (int i = 0; i < 40; i++) {
                h.frame(t += 16, be, true);
                float top = (float) scroller.getScrollTop();
                assertEquals("r" + (int) ((y + top) / ROW), hovered(h), "フレーム " + i + "（scrollTop " + top + "）");
                h.frame(t, be, true); // 同じ時刻の描き直し
                assertEquals("r" + (int) ((y + top) / ROW), hovered(h), "同じ時刻で描き直すと変わった（フレーム " + i + "）");
                if (top == last) break;
                last = top;
            }
            assertEquals(true, last > 2 * ROW, "スクロールした: " + last);
        } finally {
            h.close();
        }
    }

    @Test
    void noPointerNoHoverAfterScroll() {
        StandaloneHost h = new StandaloneHost(html(), 400, 400, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 400)) {
            long t = 0;
            h.frame(t += 16, be, true);
            h.document().getElementById("s").setScrollTop(3 * ROW);
            h.frame(t += 16, be, true);
            assertNull(hovered(h), "ポインタが文書の上に来ていなければ当てない");
            h.mouseMove(100, 10);
            h.frame(t += 16, be, true);
            assertEquals("r3", hovered(h));
            h.mouseLeave();
            h.document().getElementById("s").setScrollTop(0);
            h.frame(t += 16, be, true);
            assertNull(hovered(h), "窓の外へ出た後のスクロールでは当てない");
        } finally {
            h.close();
        }
    }

    @Test
    void boundaryEventsFollowTheScroll() {
        StandaloneHost h = new StandaloneHost(html(), 400, 400, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 400)) {
            long t = 0;
            h.frame(t += 16, be, true);
            List<String> seen = new ArrayList<>();
            for (String id : List.of("r1", "r2")) {
                Element e = h.document().getElementById(id);
                e.addEventListener("mouseover", ev -> seen.add("over " + id));
                e.addEventListener("mouseout", ev -> seen.add("out " + id));
            }
            h.mouseMove(100, ROW + 10);
            h.frame(t += 16, be, true);
            h.document().getElementById("s").setScrollTop(ROW);
            h.frame(t += 16, be, true);
            assertEquals(List.of("over r1", "out r1", "over r2"), seen, "スクロールで入れ替わった行に mouseout / mouseover が届く");
        } finally {
            h.close();
        }
    }
}
