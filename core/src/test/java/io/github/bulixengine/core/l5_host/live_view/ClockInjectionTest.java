package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-150 ①: 時刻は注入された {@link Clock} を通る。リサイズの間引き（直前のレイアウト所要時間の 2 倍まで反映を持ち越す）が、
 * 実時間を待たず手動の時計だけで決定的に再現・解除できること（{@code MeasureReadSetTest} の不安定の原因 §6-178 を構造で断つ）。
 */
class ClockInjectionTest {

    private static final String HTML = "<style>body{margin:0}.a{width:50%;height:20px;background:#ccc}</style><div class=\"a\">x</div>";

    /** 手動の時計は、進めない限り止まっている。 */
    @Test
    void manualClockOnlyMovesWhenAdvanced() {
        Clock.Manual c = new Clock.Manual(5_000_000L);
        assertEquals(5_000_000L, c.nanos());
        assertEquals(5L, c.millis());
        c.advanceMillis(3);
        assertEquals(8_000_000L, c.nanos());
        assertEquals(8L, c.millis());
    }

    /** 既定は実時計（単調に進む）。コアが時刻を読む入口はここだけ。 */
    @Test
    void defaultClockIsTheSystemClock() {
        try (StandaloneHost v = new StandaloneHost(HTML, 200, 100, FontResolver.FALLBACK)) {
            assertEquals(Clock.SYSTEM, v.ui().clock());
            long a = Clock.SYSTEM.nanos();
            assertTrue(Clock.SYSTEM.nanos() >= a);
            v.clock(null);
            assertEquals(Clock.SYSTEM, v.ui().clock(), "null は実時計へ戻す");
        }
    }

    /**
     * 間引きの再現: 直前のレイアウトに 10 ms かかったと時計が言うとき、resize は 20 ms が過ぎるまで持ち越され、過ぎたら反映される。
     * 実時間は 1 ms も待たない。
     */
    @Test
    void resizeThrottleFollowsTheInjectedClock() {
        Clock.Manual clock = new Clock.Manual();
        try (StandaloneHost v = new StandaloneHost(HTML, 200, 100, FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            v.clock(clock);
            // レイアウトの前後で時計を進めて「重いレイアウト」を作る: 開始時刻・終了時刻を時計から取る
            v.frame(1000, be, true);
            v.ui().lastLayoutCostNanos = 10_000_000L; // 直前のレイアウトは 10 ms
            v.ui().lastLayoutFinishedNanos = clock.nanos();

            v.resize(300, 100);
            clock.advanceMillis(5); // 5 ms < 20 ms: 持ち越し
            v.frame(1016, be, true);
            assertFalse(v.ui().rootW() == 300, "間引きの窓の中では反映されない");

            clock.advanceMillis(20); // 25 ms >= 20 ms: 反映
            v.frame(1032, be, true);
            assertEquals(300, v.ui().rootW(), "窓を過ぎたら反映される");
        }
    }

    /** 止めた時計（所要時間 0）では間引きが起きず、resize は常に 1 フレームで反映される（{@link ResizeSettle}）。 */
    @Test
    void frozenClockNeverThrottlesResize() {
        for (int i = 0; i < 50; i++) {
            try (StandaloneHost v = new StandaloneHost(HTML, 200, 100, FontResolver.FALLBACK);
                 var be = new MutationScenario.NoDraw()) {
                ResizeSettle.freezeClock(v);
                v.frame(1000, be, true);
                v.resize(260 + i, 100);
                v.frame(1016, be, true);
                assertEquals(260 + i, v.ui().rootW());
                v.resize(180, 100); // 直後の連続した resize も間引かれない
                v.frame(1032, be, true);
                assertEquals(180, v.ui().rootW());
            }
        }
    }

    /** アニメーション・レイアウトの所要時間も、注入した時計から取る（実時計を読まない）。 */
    @Test
    void layoutCostIsMeasuredWithTheInjectedClock() {
        Clock.Manual clock = new Clock.Manual(777L);
        try (StandaloneHost v = new StandaloneHost(HTML, 200, 100, FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            v.clock(clock);
            v.resize(240, 100);
            v.frame(1000, be, true);
            assertEquals(0L, v.ui().lastLayoutCostNanos, "止めた時計ではレイアウトの所要時間は 0");
            assertEquals(777L, v.ui().lastLayoutFinishedNanos);
        }
    }

    // ------------------------------------------------------------------
    // 入力とイベントの時刻（BX-384A。注入した時計を入力の経路も読む）
    // ------------------------------------------------------------------

    private static final String INPUT = "<html><body style=\"margin:0\">"
            + "<button id=\"b\" style=\"display:block;width:80px;height:30px\">x</button>"
            + "<div id=\"s\" style=\"overflow:auto;width:100px;height:40px\"><div style=\"height:400px\">y</div></div>"
            + "</body></html>";

    /** 時計を {@code t} まで進めて、その時刻のフレームを出す（ホストが時刻を握る形）。 */
    private static void at(StandaloneHost v, MutationScenario.NoDraw be, Clock.Manual clock, long t) {
        clock.advanceMillis(t - clock.millis());
        v.frame(t, be, false);
    }

    private static void click(StandaloneHost v, MutationScenario.NoDraw be, Clock.Manual clock, long t) {
        v.mouseMove(10, 10);
        at(v, be, clock, t);
        v.mouseButton(true, 0);
        v.mouseButton(false, 0);
        at(v, be, clock, t + 1);
    }

    /** dblclick の判定は注入した時計で数える: 時計で 1 秒離れた 2 回は dblclick にならず、100 ms なら dblclick になる（実時間はどちらも数 ms）。 */
    @Test
    void doubleClickFollowsTheInjectedClock() {
        for (long gap : new long[] {1000, 100}) {
            Clock.Manual clock = new Clock.Manual();
            try (StandaloneHost v = new StandaloneHost(INPUT, 160, 100, FontResolver.FALLBACK);
                 var be = new MutationScenario.NoDraw()) {
                v.clock(clock);
                List<String> log = new ArrayList<>();
                v.document().getElementById("b").addEventListener("dblclick", e -> log.add("dbl"));
                at(v, be, clock, 0);
                click(v, be, clock, 10);
                click(v, be, clock, 10 + gap);
                assertEquals(gap <= 500 ? List.of("dbl") : List.of(), log, "gap=" + gap);
            }
        }
    }

    /** 同じ要素の上の mousemove の間引き（50 ms）も注入した時計で数える: 時計で 100 ms おきの 4 回の移動は 4 回とも届く。 */
    @Test
    void pointerMoveThrottleFollowsTheInjectedClock() {
        Clock.Manual clock = new Clock.Manual();
        try (StandaloneHost v = new StandaloneHost(INPUT, 160, 100, FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            v.clock(clock);
            List<Double> moves = new ArrayList<>();
            v.document().getElementById("b").addEventListener("mousemove", e -> moves.add(e.getTimeStamp()));
            at(v, be, clock, 0);
            for (int i = 0; i < 4; i++) {
                at(v, be, clock, 100L * (i + 1));
                v.mouseMove(10 + (i % 2) * 10, 10);
            }
            assertEquals(List.of(100.0, 200.0, 300.0, 400.0), moves, "4 回とも、その時計の時刻で届く");
        }
    }

    /** 入力から作ったイベントの timeStamp は注入した時計の時刻（実時計の epoch ms ではない）。 */
    @Test
    void inputEventTimeStampIsTheInjectedTime() {
        Clock.Manual clock = new Clock.Manual();
        try (StandaloneHost v = new StandaloneHost(INPUT, 160, 100, FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            v.clock(clock);
            List<Double> stamps = new ArrayList<>();
            v.document().getElementById("b").addEventListener("mousedown", e -> stamps.add(e.getTimeStamp()));
            at(v, be, clock, 0);
            click(v, be, clock, 1234);
            assertEquals(List.of(1234.0), stamps);
        }
    }

    /** ホイールのスクロールの減速は時刻の原点に依らない: 0 から始めても 10 秒から始めても、同じ間隔のフレームで同じ位置を通る。 */
    @Test
    void wheelScrollDoesNotDependOnTheTimeOrigin() {
        List<List<Float>> runs = new ArrayList<>();
        for (long origin : new long[] {0, 10_000}) {
            Clock.Manual clock = new Clock.Manual();
            try (StandaloneHost v = new StandaloneHost(INPUT, 160, 100, FontResolver.FALLBACK);
                 var be = new MutationScenario.NoDraw()) {
                v.clock(clock);
                at(v, be, clock, origin);
                v.mouseMove(20, 50);
                assertTrue(v.scroll(0, -2), "スクロール箱がホイールを受ける");
                List<Float> ys = new ArrayList<>();
                for (int i = 1; i <= 6; i++) { // 原点のフレームの直後から減速が始まる
                    at(v, be, clock, origin + 50L * i);
                    ys.add((float) v.document().getElementById("s").getScrollTop());
                }
                runs.add(ys);
            }
        }
        assertEquals(runs.get(1), runs.get(0), "時刻の原点 0 と 10000 で同じ軌跡");
    }
}
