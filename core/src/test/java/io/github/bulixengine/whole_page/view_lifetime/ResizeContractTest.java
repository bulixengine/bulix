package io.github.bulixengine.whole_page.view_lifetime;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-326 ③: 視口に依る箱（直交する書字方向の根・絶対位置の箱の {@code vw}/{@code vh}）はリサイズで前回の断片を使い回さない。
 * BX-349: ホストのリサイズ（{@link StandaloneHost#resize}）は視口に依る要素だけを解き直す。
 */
class ResizeContractTest {
    // ---- リサイズ: 視口に依る箱は、前回の断片を使い回さずに解き直す

    private static List<String> sigs(StandaloneHost v) {
        return TestItems.of(v.ui()).stream()
                .map(MutationScenario::sig).toList();
    }

    /** 320x240 で描いてから大きさを変えた結果が、最初から変えた後の大きさで開いた面と一致する。 */
    private static void assertResizeMatchesScratch(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        var font = io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK;
        try (var v = new StandaloneHost(html, 320, 240, font);
             var be = new MutationScenario.NoDraw()) {
            long now = 1000;
            v.frame(now, be, true);
            for (int[] size : new int[][] {{480, 160}, {200, 300}, {320, 240}}) {
                v.resize(size[0], size[1]);
                now += 16;
                v.frame(now, be, true);
                ResizeSettle.frameUntilApplied(v, be, now);
                List<String> inc = sigs(v);
                try (var fresh = new StandaloneHost(html, size[0], size[1], font);
                     var be2 = new MutationScenario.NoDraw()) {
                    fresh.frame(1000, be2, true);
                    assertEquals(sigs(fresh), inc, "リサイズ " + size[0] + "x" + size[1]);
                }
            }
        }
    }

    @Test
    void orthogonalRootFollowsViewportResize() {
        assertResizeMatchesScratch("<div style='width:300px'><div style='writing-mode:vertical-rl;height:50vh'>abc def ghi</div>"
                + "<div style='writing-mode:vertical-lr;block-size:30vw;inline-size:40vh'>x</div></div>");
    }

    /** 包含ブロックの高さが auto の直交する根の行の長さは初期包含ブロック（CSS Writing Modes 4 §7.3）: 視口の高さが変われば組み直す。 */
    @Test
    void orthogonalRootOnInitialContainingBlockFollowsResize() {
        assertResizeMatchesScratch("<div><div style='writing-mode:vertical-rl'>aaa bbb ccc ddd eee fff ggg hhh iii jjj kkk lll mmm nnn"
                + " ooo ppp qqq rrr sss ttt uuu vvv www xxx yyy zzz</div></div>");
    }

    /** {@code @position-try} の中の視口の単位は、リサイズで選び直しと位置を解き直す。 */
    @Test
    void atPositionTryWithViewportUnitsFollowsResize() {
        assertResizeMatchesScratch("<style>@position-try --p{top:anchor(--a top);left:10vw;width:20vw;height:10vh}</style>"
                + "<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:150px;top:150px;width:40px;height:20px;anchor-name:--a'></div>"
                + "<div style='position:absolute;position-anchor:--a;top:anchor(bottom);left:anchor(left);width:30vw;height:30vh;"
                + "position-try-fallbacks:--p'>t</div></div>");
    }

    @Test
    void positionTryFollowsViewportResize() {
        assertResizeMatchesScratch("<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:10px;top:10px;width:40vw;height:20vh;background:red'></div></div>");
    }

    // ---- リサイズで解き直す要素（BX-349）

    private static final String LIST = "<style>body{margin:0;font:14px sans-serif} .vw{font-size:3vw} .half{width:50%}"
            + " @media (max-width:300px){li{color:red;padding-left:4px}}</style>"
            + "<p class=vw>viewport font</p><div class=half>half width text that wraps</div><ul>" + "<li>item</li>".repeat(40) + "</ul>";

    /**
     * ホストのリサイズの予約（{@code FrameRequests#resize}）が台帳へ節の無い変更を積み、箱の木が全ての要素を解き直していた（showcase の
     * 1px の幅の変更で 402 要素。Chrome はビューポートに依る要素だけ）。大きさの変化は解き方の差し替え（{@code BoxTreeCompiler#restyleWith}）で
     * 視口に依る要素とルート要素だけを解き直し、{@code @media} の切り替わりは切り替わった規則が当たる要素（この文書では全ての li）も解き直す。どちらも最初から作った面と一致する。
     */
    @Test
    void hostResizeRestylesOnlyViewportDependentElements() {
        String html = "<html><body>" + LIST + "</body></html>";
        try (var v = new StandaloneHost(html, 400, 300, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            long now = 1000;
            v.frame(now, be, true);
            for (int w : new int[]{399, 400, 360}) {
                long before = v.ui().restyledNodes();
                v.resize(w, 300);
                ResizeSettle.frameUntilApplied(v, be, now += 16);
                long restyled = v.ui().restyledNodes() - before;
                assertTrue(restyled > 0 && restyled <= 6, "w=" + w + " は vw の要素とルート要素だけを解き直す（文書は 90 節）: " + restyled);
                assertNull(FrameOracle.firstDifference(v), "w=" + w);
            }
            long before = v.ui().restyledNodes();
            v.resize(280, 300); // @media (max-width:300px) が掛かる
            ResizeSettle.frameUntilApplied(v, be, now += 16);
            assertTrue(v.ui().restyledNodes() - before >= 40, "切り替わった規則が当たる li を解き直す: " + (v.ui().restyledNodes() - before));
            assertNull(FrameOracle.firstDifference(v), "w=280");
        }
    }

    /**
     * 間引かれたリサイズ（直前のレイアウトが重い間は次を待つ）の間もホストは起きている: 予約が残る限り次のフレームが要る。以前は台帳の
     * 節の無い変更が起床の合図を兼ね、間引いたフレームがそれを凍結して消すと、予約が残ったまま窓が眠り得た。
     */
    @Test
    void throttledResizeKeepsTheHostAwake() {
        String html = "<html><body>" + LIST + "</body></html>";
        StepClock clock = new StepClock();
        try (var v = new StandaloneHost(html, 400, 300, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
             var be = new MutationScenario.NoDraw()) {
            v.clock(clock);
            long now = 1000;
            v.frame(now, be, true);
            clock.step = 1_000_000_000L; // 次のレイアウトを 1 秒以上と測らせる
            v.resize(399, 300);
            assertTrue(v.needsFrame(), "リサイズの予約でフレームが要る");
            v.frame(now += 16, be, false);
            assertEquals(399, v.ui().rootW());
            clock.step = 0; // 時計を止める: 直前のレイアウトの 2 倍の時間が過ぎていないので、次のリサイズは間引かれる
            v.resize(398, 300);
            v.frame(now += 16, be, false);
            assertEquals(399, v.ui().rootW(), "間引かれて前の大きさのまま");
            assertTrue(v.needsFrame(), "予約が残る間はフレームが要る");
            clock.t += 10_000_000_000L;
            v.frame(now += 16, be, false);
            assertEquals(398, v.ui().rootW(), "時間が過ぎれば反映する");
            assertNull(FrameOracle.firstDifference(v));
        }
    }

    /** 読むたびに {@code step} ns 進む時計。 */
    private static final class StepClock implements io.github.bulixengine.core.l1_base.primitives.Clock {
        volatile long t, step;

        @Override public long nanos() { return t += step; }

        @Override public long millis() { return t / 1_000_000L; }
    }
}
