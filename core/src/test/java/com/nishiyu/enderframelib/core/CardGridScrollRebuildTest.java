package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.diag.PipelineStage;
import com.nishiyu.enderframelib.core.diag.StageProfiler;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * M3b-4.25a のゲート: {@code transition} を持つカードの格子（{@code card-grid-3000}。デモの {@code CatalogApp} の形）をスクロールしても、
 * 補間が動いていないフレームでは箱の木を作り直さない（スクロール量だけの変化は節の移動で済む）。
 *
 * <p>デモで見えた「スクロールの 120 フレーム中 120 回の作り直し」の原因は台帳の側ではなく、1 フレームの長さにあった: 毎秒のタイマーが
 * 数枚のカードの {@code box-shadow} を変え、{@code box-shadow} の補間（150 ms。描画の側の補間でなく再スタイルで進める）とその終わりの
 * 1 回が台帳に入る。1 フレームが補間より長いと、どのフレームにもタイマーか補間の 1 歩か終わりが入る。ここでは同じ形をビューの時計
 * （{@link Clock.Manual}）で決まった時刻に再現し、作り直したフレームには必ずその原因があることを、16 ms と 500 ms の 1 フレームで確かめる。</p>
 *
 * <p>作り直しは段の計測器（{@link StageProfiler} の {@link PipelineStage#BOX_TREE}）の回数で数える（作り直しは 1 回ごとに 1 標本を足す）。</p>
 */
class CardGridScrollRebuildTest {
    private static final int W = 800, H = 600;
    /** タイマーの間隔（デモの毎秒の更新）と、1 回に影を変えるカードの数（デモは 6 枚を点け 6 枚を消す）。 */
    private static final long TICK_MS = 1000;
    private static final int FLASHED = 6;
    private static String html;

    private boolean profilerWas;

    @BeforeEach
    void profileBoxTree() {
        profilerWas = StageProfiler.enabled();
        StageProfiler.enable(true);
        if (html == null) html = MemoryAndLatencyGate.cardGrid(3000);
    }

    @AfterEach
    void restoreProfiler() {
        StageProfiler.enable(profilerWas);
    }

    /** 60Hz: 補間が動いていないスクロールのフレームは 1 つも作り直さない。作り直すのはタイマーの後の補間の間だけ。 */
    @Test
    void scrollFramesWithoutRunningInterpolationDoNotRebuild() {
        Run r = scroll(16, 180);
        System.out.println("CARD-GRID-REBUILD " + r);
        assertEquals(0, r.uncaused, "補間もタイマーも無いスクロールのフレームで箱の木を作り直した: " + r);
        assertTrue(r.quiet >= 120, "補間の止まったスクロールのフレームが少なすぎて確かめになっていない: " + r);
        assertTrue(r.rebuilt > 0 && r.rebuilt <= r.caused, "タイマーの後の補間で作り直していない（場面が再現していない）: " + r);
    }

    /**
     * 1 フレームが補間より長い（4.24a の前のデモの 557〜795 ms と同じ桁）と、どのフレームにもタイマーか補間の 1 歩か終わりが入り、
     * 全てのフレームを作り直す。それでも原因の無い作り直しは 0（台帳の側に余分な入口が無い）。
     */
    @Test
    void slowFramesRebuildOnlyForTimersAndInterpolation() {
        Run r = scroll(500, 60);
        System.out.println("CARD-GRID-REBUILD " + r);
        assertEquals(0, r.uncaused, "原因の無い作り直しがある: " + r);
        assertEquals(r.caused, r.rebuilt, "タイマーか補間の入ったフレームは作り直すはず: " + r);
        assertTrue(r.quiet <= 1, "遅いフレームでは最初のタイマーの前の 1 フレームの後、毎フレームにタイマーか補間が入るはず: " + r);
    }

    /** {@code transition} が無ければ、遅いフレームでも作り直すのはタイマーの入ったフレームだけ。 */
    @Test
    void withoutTransitionOnlyTimerFramesRebuild() {
        Run r = scroll(500, 60, html.replace(" transition: transform .15s, box-shadow .15s;", ""));
        System.out.println("CARD-GRID-REBUILD " + r);
        assertEquals(0, r.uncaused, "原因の無い作り直しがある: " + r);
        assertEquals(r.timerFrames, r.rebuilt, "補間が無いのにタイマーの無いフレームで作り直した: " + r);
        assertTrue(r.timerFrames >= 25, "ビューの時計でタイマーが回っていない: " + r);
    }

    private Run scroll(long stepMs, int frames) {
        return scroll(stepMs, frames, html);
    }

    /**
     * ポインタをカードの上に置き（ホバーの補間が始まる）、毎フレームホイールを 1 段回す。{@link #TICK_MS} ごとのビューのタイマーが
     * 前の回のカードの影を戻し、別の {@link #FLASHED} 枚に影を付ける（デモの {@code .flash}）。ホバーの補間を始めた後はポインタを窓の外へ
     * 出し（ホバーを外す補間が始まる）、ホイールは位置を渡して回す: 止まったポインタの下に別のカードが来るとそのフレームで {@code :hover} を
     * 当て直す（M6g-1。Chrome と同じ）ので、ポインタを格子の上に残すと殆どのフレームにホバーの移りが入り、補間の止まったフレームが無くなる。
     */
    private static Run scroll(long stepMs, int frames, String doc) {
        StandaloneHost view = new StandaloneHost(doc, W, H, FontResolver.FALLBACK);
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        view.clock(clock);
        try (RenderBackend backend = new NullBackend()) {
            int[] tick = {0};
            List<Element> lit = new ArrayList<>();
            boolean[] timerRan = {false};
            view.timers().setInterval(() -> {
                timerRan[0] = true;
                for (Element e : lit) e.removeAttribute("style");
                lit.clear();
                tick[0]++;
                for (int i = 0; i < FLASHED; i++) {
                    Element e = view.document().getElementById("item-" + (1 + (tick[0] * 7 + i) % 40));
                    e.setAttribute("style", "box-shadow: 0 0 0 3px #f59e0b");
                    lit.add(e);
                }
            }, TICK_MS);
            view.frame(clock.millis(), backend, true);
            view.mouseMove(100, 100); // 最初のカードの上（ホバーの transform と box-shadow の補間）
            for (int i = 0; i < 20; i++) {
                clock.advanceMillis(16);
                view.frame(clock.millis(), backend, true);
            }
            view.mouseLeave(); // ホバーを外す補間が始まる（外した再スタイルは数える前のフレームで済ませる）
            clock.advanceMillis(16);
            view.frame(clock.millis(), backend, true);
            Run r = new Run(stepMs);
            var animator = view.ui().interactionState().animator();
            for (int i = 0; i < frames; i++) {
                boolean runningBefore = animator.isRunning(clock.millis()); // 前のフレームの終わりに補間が残っている
                view.input().scrolling().glide(100, 100, 0, -1); // 窓のホイールと同じ減速するスクロール（ポインタは動かさない）
                clock.advanceMillis(stepMs);
                timerRan[0] = false;
                long before = boxTreeBuilds();
                view.frame(clock.millis(), backend, true);
                boolean rebuilt = boxTreeBuilds() > before;
                boolean caused = runningBefore || timerRan[0];
                r.frames++;
                if (timerRan[0]) r.timerFrames++;
                if (caused) r.caused++;
                else r.quiet++;
                if (rebuilt) r.rebuilt++;
                if (rebuilt && !caused) r.uncaused++;
            }
            assertTrue(view.ui().scrollState().getScrollY(view.ui().rootNode().getElementById("scroller")) > 0, "スクロールしていない");
            return r;
        } finally {
            view.close();
        }
    }

    private static long boxTreeBuilds() {
        for (StageProfiler.StageStats s : StageProfiler.snapshot()) if (s.stage() == PipelineStage.BOX_TREE) return s.count();
        return 0;
    }

    private static final class Run {
        final long stepMs;
        int frames, rebuilt, caused, quiet, uncaused, timerFrames;

        Run(long stepMs) { this.stepMs = stepMs; }

        @Override public String toString() {
            return "step " + stepMs + " ms: frames " + frames + ", rebuilt " + rebuilt + ", caused " + caused + " (timer " + timerFrames
                    + "), quiet " + quiet + ", rebuilt without cause " + uncaused;
        }
    }

    /** 描かない描画先（作り直しの回数だけを見る。描画の費用は {@code latency:card-grid-3000:scroll} が見る）。 */
    private static final class NullBackend implements RenderBackend {
        @Override public void render(PreparedFrame frame) { }
        @Override public Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }
}
