package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 144 Hz の画面で駆動する利用者の例（計画書 §2.5 の BX-373「時刻」）。1 フレームは 6.944 ms なので、時刻がミリ秒の整数だと 1 秒で 1000 px
 * 動く要素の歩みが 6 px と 7 px に揺れる。公開 API だけを使う。
 */
class HighRefreshTimeTest {
    private static final double FRAME_MS = 1000.0 / 144;
    private static final String MOVING = "<style>body{margin:0}@keyframes go{from{transform:translateX(0)}to{transform:translateX(1000px)}}"
            + "#b{width:10px;height:10px;background:red;animation:go 1000ms linear}</style><div id=b></div>";

    private static View view(String html) {
        return BulixEngine.html(html).size(1200, 40).manualTime().build();
    }

    private static double left(View v, FrameSnapshot frame) {
        return frame.bounds(v.elements().handle(v.window().getDocument().getElementById("b"))).orElseThrow().getX();
    }

    @Test
    void animationsAdvanceEvenlyAt144Hz() {
        try (View v = view(MOVING)) {
            List<Double> steps = new ArrayList<>();
            double last = Double.NaN;
            for (int i = 0; i < 100; i++) {
                v.frame(i * FRAME_MS, false);
                double x = left(v, v.frames().drawn().orElseThrow());
                if (i > 0) steps.add(x - last);
                last = x;
            }
            for (double s : steps) assertEquals(FRAME_MS, s, 0.01, "1 フレームの歩み（px = ms）: " + steps);
        }
    }

    /** 論理と描画を分けて駆動しても、描いた時刻の値で描く。 */
    @Test
    void drawingBetweenCommitsUsesTheExactDrawTime() {
        try (View v = view(MOVING)) {
            v.stepLogic(0);
            v.stepLogic(1);
            FrameSnapshot committed = v.frames().committed().orElseThrow();
            for (int i = 1; i < 40; i++) {
                v.render(committed, i * FRAME_MS);
                FrameSnapshot drawn = v.frames().drawn().orElseThrow();
                assertEquals(i * FRAME_MS, drawn.timeMs(), 1e-6);
                assertEquals(i * FRAME_MS, left(v, drawn), 0.01);
            }
        }
    }

    @Test
    void animationFrameCallbacksReceiveTheExactFrameTime() {
        try (View v = view(MOVING)) {
            List<Double> seen = new ArrayList<>();
            v.window().requestAnimationFrame(seen::add);
            v.frame(3 * FRAME_MS, false);
            assertEquals(1, seen.size());
            assertEquals(3 * FRAME_MS, seen.getFirst(), 1e-9);
        }
    }

    /** 寸法の遷移（再スタイルで動かす分）も同じ時刻で進む。 */
    @Test
    void restyledTransitionsUseTheExactTime() {
        String html = "<style>body{margin:0}#b{height:10px;width:0;transition:width 1000ms linear}#b.on{width:1000px}</style><div id=b></div>";
        try (View v = view(html)) {
            v.frame(0, false);
            v.window().getDocument().getElementById("b").getClassList().add("on");
            v.frame(0, false);
            double start = -1;
            for (int i = 1; i < 40; i++) {
                v.frame(i * FRAME_MS, false);
                double w = v.frames().drawn().orElseThrow().bounds(v.elements().handle(v.window().getDocument().getElementById("b"))).orElseThrow().getWidth();
                assertTrue(Math.abs(w - i * FRAME_MS) <= 0.51, "幅 " + w + " は " + i * FRAME_MS + " の近く");
                assertTrue(w > start);
                start = w;
            }
        }
    }

    /** 起点の違う時計（ここでは epoch）を渡すホストでも、読み込みで始まった補間は最初のフレームから始まる（飛ばない）。 */
    @Test
    void firstFrameStartsAnimationsWhateverTheHostsOrigin() {
        try (View v = BulixEngine.html(MOVING).size(1200, 40).build()) {
            double origin = 1.8e12;
            v.frame(origin, false);
            assertEquals(0, left(v, v.frames().drawn().orElseThrow()), 0.01);
            v.frame(origin + 3 * FRAME_MS, false);
            assertEquals(3 * FRAME_MS, left(v, v.frames().drawn().orElseThrow()), 0.01);
        }
    }

    /** {@code now()} を渡して回すと、イベント・{@code requestAnimationFrame}・フレームの時刻が 1 つの時計にそろう。 */
    @Test
    void theViewClockIsSharedByFramesCallbacksAndEvents() {
        try (View v = view(MOVING)) {
            v.frame(2 * FRAME_MS, false);
            assertEquals(2 * FRAME_MS, v.now(), 1e-5);
            List<Double> stamps = new ArrayList<>();
            v.window().getDocument().addEventListener("mousemove", e -> stamps.add(e.getTimeStamp()));
            v.input().dispatch(io.github.bulixengine.host.HostInput.pointerMove(5, 5));
            assertEquals(1, stamps.size());
            assertEquals(2 * FRAME_MS, stamps.getFirst(), 1e-5);
        }
        try (View v = BulixEngine.html(MOVING).size(100, 40).build()) {
            double a = v.now(), b = v.now();
            assertTrue(b >= a);
            assertTrue(a < 1e11, "壁時計（epoch）ではない: " + a);
        }
    }

    /**
     * 単調な時計の起点は決まっていない（{@code System.nanoTime()} は負の値も返す）。負の時刻でも、正の時刻と同じ値で動き、同じフレームで静止する。
     */
    @Test
    void theOriginOfTheClockDoesNotMatter() {
        List<String> positive = run(5_000_000), negative = run(-5_000_000), acrossZero = run(-500);
        assertEquals(positive, negative);
        assertEquals(positive, acrossZero);
        assertTrue(positive.getLast().endsWith(" rest"), "補間が終わったら起きる用は無い: " + positive.getLast());
    }

    private static List<String> run(double origin) {
        List<String> out = new ArrayList<>();
        try (View v = BulixEngine.html(MOVING).size(1200, 40).build()) {
            for (double t = 0; t < 3000; t += 50) {
                boolean drew = v.frame(origin + t, false);
                long x = Math.round(left(v, v.frames().drawn().orElseThrow()) * 100);
                out.add(t + " x=" + x + (drew ? " drew" : " kept") + (v.untilNextFrameMs() == Double.POSITIVE_INFINITY ? " rest" : " awake"));
            }
        }
        return out;
    }

    @Test
    void nonFiniteTimesAreRejected() {
        try (View v = view(MOVING)) {
            v.stepLogic(0);
            FrameSnapshot f = v.frames().committed().orElseThrow();
            for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> v.frame(bad, false));
                assertThrows(IllegalArgumentException.class, () -> v.stepLogic(bad));
                assertThrows(IllegalArgumentException.class, () -> v.render(f, bad));
            }
        }
    }

    /** 期限まで 1 ms に満たないタイマーは、その端数のまま答える（丸めると高いリフレッシュレートで起きるのが遅れ、0 にすると回り続ける）。 */
    @Test
    void waitsShorterThanAMillisecondKeepTheirFraction() {
        try (View v = BulixEngine.html("<p>x</p>").size(100, 40).manualTime().build()) {
            v.frame(0, true);
            v.window().setTimeout(() -> { }, 10);
            v.frame(9.5, false);
            v.frame(9.5, false);
            assertEquals(0.5, v.untilNextFrameMs(), 1e-9);
        }
    }
}
