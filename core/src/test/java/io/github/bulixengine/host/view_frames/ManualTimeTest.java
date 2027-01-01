package io.github.bulixengine.host.view_frames;

import io.github.bulixengine.benchmark.paper_experiments.ReplayScenario;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/**
 * {@link View.Builder#manualTime}（BX-384A）: 面の時刻は {@code frame(nowMs)} だけで進み、同じ文書・同じ入力の列・同じ時刻の列なら
 * 何度・どのスレッドで動かしても同じ画素になる（見た目のテストと前後の比較の土台）。
 */
class ManualTimeTest {

    private static final String PLAIN = "<html><body style=\"margin:0\"><div id=\"d\">x</div></body></html>";

    /** タイマーは frame の時刻で期限が来る（実時間を待たない）。rAF は frame の時刻を受け取る。 */
    @Test
    void timersAndAnimationFramesRunOnFrameTime() {
        try (View s = BulixEngine.html(PLAIN).size(100, 50).manualTime().build()) {
            List<String> log = new ArrayList<>();
            s.window().setTimeout(() -> log.add("timeout"), 250);
            s.window().requestAnimationFrame(t -> log.add("raf@" + (long) t));
            s.frame(0, true);
            s.frame(200, false);
            assertEquals(List.of("raf@0"), log, "200 ms ではまだ期限が来ない");
            s.frame(250, false);
            assertEquals(List.of("raf@0", "timeout"), log, "250 ms の frame で期限が来る");
        }
    }

    /** 実時計の面（既定）は時刻を注入しない: 250 ms 先の frame でも、実時間が経っていなければタイマーは動かない。 */
    @Test
    void defaultSurfaceKeepsTheWallClockForTimers() {
        try (View s = BulixEngine.html(PLAIN).size(100, 50).build()) {
            List<String> log = new ArrayList<>();
            s.window().setTimeout(() -> log.add("timeout"), 60_000);
            s.frame(0, true);
            s.frame(120_000, false);
            assertEquals(List.of(), log);
        }
    }

    /**
     * 遷移・キーフレーム・タイマー・ホイールのスクロール・rAF を含むシナリオを 4 本の面で同時に（別のスレッドで）流しても、
     * 51 標本すべての画素が 1 本だけで流したときと一致する。動きが本当に起きていることも確かめる。
     */
    @Test
    void sameInputsGiveSamePixelsOnConcurrentSurfaces() throws Exception {
        ReplayScenario.Run ref = ReplayScenario.run(ReplayScenario.page(), 50, 2500);
        assertTrue(Arrays.stream(ref.pixels()).distinct().count() > 30, "シナリオの画面は時間とともに変わる: " + Arrays.stream(ref.pixels()).distinct().count());
        // クリックは 700 ms の標本の直後。250 ms 後のタイマーは 950 ms のフレームで動く（実時間は 0.2 秒ほどしか経たない）
        int shown = List.of(ref.states()).indexOf("show|0.0");
        assertEquals(19, shown, "通知は 950 ms の標本で初めて出る: " + Arrays.toString(ref.states()));
        assertTrue(ref.states()[ref.states().length - 1].startsWith("show|") && !ref.states()[ref.states().length - 1].endsWith("|0.0"),
                "ホイールでスクロール箱が動いた: " + ref.states()[ref.states().length - 1]);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<ReplayScenario.Run>> runs = new ArrayList<>();
            for (int i = 0; i < 4; i++) runs.add(pool.submit(() -> ReplayScenario.run(ReplayScenario.page(), 50, 2500)));
            for (Future<ReplayScenario.Run> f : runs) {
                ReplayScenario.Run r = f.get();
                assertArrayEquals(ref.pixels(), r.pixels(), "同時に流した面も同じ画素の列");
                assertArrayEquals(ref.states(), r.states());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * 前後の比較: 遷移の長さだけを変えた版は、hover（200 ms の標本の後）までは同じ画素で、遷移が動く 250 ms の標本で初めて違う。
     */
    @Test
    void aTransitionChangeFirstShowsWhileTheTransitionRuns() {
        long[] before = ReplayScenario.run(ReplayScenario.page(), 50, 600).pixels();
        long[] after = ReplayScenario.run(ReplayScenario.page("800ms linear", "1s"), 50, 600).pixels();
        int first = -1;
        for (int i = 0; i < before.length && first < 0; i++) if (before[i] != after[i]) first = i;
        assertEquals(5, first, "最初に違う標本は 250 ms（hover は 200 ms の標本の直後）");
        assertNotEquals(before[before.length - 1], after[after.length - 1]);
    }
}
