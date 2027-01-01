package io.github.bulixengine.api.cssom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.input.HostInput;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * 見えないビュー（BX-376。Page Visibility と {@code View#setVisible}）: 頁へ届く知らせ、見えない間に休む物と動く物、見えた後の最初のフレーム。
 * 知らせの順と値、タイマーの間引きは、実機の Chrome 159 で後ろの頁を測ったもの。
 */
class VisibilityContractTest {
    private static final String PAGE = "<style>body{margin:0}#a{width:10px;height:10px;background:#f00}</style><div id=a></div><input id=i style='position:absolute;top:30px'>";

    private static View view(String html) {
        return BulixEngine.html(html).size(100, 60).systemFonts(false).manualTime().build();
    }

    /** 今の状態と、文書と Window に届く知らせを {@code log} に書く。 */
    private static void listen(Window w, List<String> log) {
        Document d = w.getDocument();
        d.addEventListener("visibilitychange", e -> log.add("document " + state(d) + " " + (e.getTarget() == d) + e.isBubbles() + e.isCancelable() + e.isTrusted()));
        w.addEventListener("visibilitychange", e -> log.add("window " + state(d)));
        w.addEventListener("pagehide", e -> log.add("pagehide " + state(d)));
    }

    private static String state(Document d) { return d.getVisibilityState() + " " + d.isHidden(); }

    /** ホストの回し方で {@code from} から {@code to} まで進める: {@link View#untilNextFrameMs} が 0 なら 16 ミリ秒ごと、先なら期限まで眠る。呼んだフレームの数。 */
    private static int drive(View v, double from, double to) {
        int frames = 0;
        for (double t = from; t <= to; ) {
            v.frame(t, false);
            frames++;
            double wait = v.untilNextFrameMs();
            if (wait == Double.POSITIVE_INFINITY) break;
            t += wait == 0 ? 16 : wait;
        }
        return frames;
    }

    @Test
    void thePageHearsTheChangeOnceAndReadsTheNewState() {
        try (View v = view(PAGE)) {
            List<String> log = new ArrayList<>();
            assertEquals("visible false", state(v.window().getDocument()));
            listen(v.window(), log);
            v.setVisible(true); // 変わらない
            v.setVisible(false);
            v.setVisible(false);
            v.setVisible(true);
            assertEquals(List.of("document hidden true truetruefalsetrue", "window hidden true", "document visible false truetruefalsetrue", "window visible false"), log);
        }
    }

    /** ビューに入っていない文書は見えない。 */
    @Test
    void aDocumentWithoutAViewIsHidden() {
        try (View v = view(PAGE)) {
            Document parsed = v.window().newDOMParser().parseFromString("<p>x</p>", "text/html");
            assertEquals("hidden true", state(parsed));
        }
    }

    /** 見えている頁を離れると {@code pagehide} の後に見えなくなる。見えないビューへ入れた文書は、見えないまま始まる。 */
    @Test
    void leavingAPageHidesItAndTheNextPageStartsInTheStateOfTheView() {
        List<String> log = new ArrayList<>();
        View v = view(PAGE);
        Document first = v.window().getDocument();
        listen(v.window(), log);
        v.load(PAGE);
        assertEquals(List.of("pagehide visible false", "document hidden true truetruefalsetrue", "window hidden true"), log);
        assertEquals("hidden true", state(first));
        assertEquals("visible false", state(v.window().getDocument()));

        v.setVisible(false);
        log.clear();
        listen(v.window(), log);
        v.load(PAGE);
        assertEquals(List.of("pagehide hidden true"), log, "もう見えない頁は、離れるときに 2 度目を聞かない");
        assertEquals("hidden true", state(v.window().getDocument()));
        log.clear();
        listen(v.window(), log);
        v.setVisible(true);
        v.close();
        assertEquals(List.of("document visible false truetruefalsetrue", "window visible false", "pagehide visible false", "document hidden true truetruefalsetrue", "window hidden true"), log);
        v.setVisible(false); // 閉じたビューでは何もしない
    }

    /** 見えない間: rAF は待ち、タイマーは 1 秒に 1 度まで。見えたら、溜まった rAF が 1 度だけ動き、タイマーの間隔も戻る。 */
    @Test
    void animationFramesWaitAndTimersRunAtMostOnceASecond() {
        try (View v = view(PAGE)) {
            Window w = v.window();
            List<String> log = new ArrayList<>();
            v.frame(0, true);
            v.setVisible(false);
            w.requestAnimationFrame(t -> log.add("raf " + Math.round(t)));
            int[] n = {0};
            w.setInterval(() -> log.add("interval " + n[0]++ + " " + Math.round(v.now())), 100);
            w.setTimeout(() -> log.add("timeout 10 " + Math.round(v.now())), 10);
            w.setTimeout(() -> {
                log.add("timeout 1200 " + Math.round(v.now()));
                w.setTimeout(() -> log.add("chained " + Math.round(v.now())), 0);
            }, 1200);
            int frames = drive(v, 0, 4500);
            assertEquals(List.of("timeout 10 10", "interval 0 1010", "interval 1 2010", "timeout 1200 2010", "chained 3010", "interval 2 3010", "interval 3 4010"), sorted(log));
            assertTrue(frames <= 7, "起きるのはタイマーの分だけ: " + frames);
            log.clear();
            v.setVisible(true);
            assertEquals(0, v.untilNextFrameMs());
            v.frame(4600, false);
            v.frame(4700, false);
            v.frame(4800, false);
            assertEquals(List.of("raf 4600", "interval 4 4600", "interval 5 4700", "interval 6 4800"), log);
        }
    }

    /** 同じ時刻に動いた物の並びは期限の順なので、比べやすいように時刻と名前で並べる。 */
    private static List<String> sorted(List<String> log) {
        List<String> out = new ArrayList<>(log);
        out.sort(java.util.Comparator.<String>comparingInt(s -> Integer.parseInt(s.substring(s.lastIndexOf(' ') + 1))).thenComparing(s -> s));
        return out;
    }

    /** 見えないビューは、描いていない変化・動いている補間・頼まれた描き直しでは起きず、描きもしない。見えた後の最初のフレームに、全ての変化が載る。 */
    @Test
    void aHiddenViewSleepsAndTheFirstVisibleFrameHasTheNewValues() {
        try (View v = view(PAGE + "<style>#a.go{animation:g 200ms forwards}@keyframes g{to{background:#00f}}</style>")) {
            Element a = v.window().getDocument().getElementById("a");
            v.frame(0, true);
            a.setClassName("go");
            v.frame(16, false);
            assertEquals(0, v.untilNextFrameMs(), "動いている間は起きる");
            v.setVisible(false);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "動いていても、見えなければ眠る");
            a.setAttribute("style", "width:40px");
            v.requestFrame();
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            long before = v.frames().committed().orElseThrow().frameNumber();
            assertFalse(v.frame(32, false));
            assertFalse(v.frame(1000, false), "補間が終わる時刻を過ぎても描かない");
            assertEquals(before, v.frames().committed().orElseThrow().frameNumber(), "フレームも確定しない");
            assertEquals(40, a.getBoundingClientRect().getWidth(), "問えば、その場で組んで答える");
            v.setVisible(true);
            assertEquals(0, v.untilNextFrameMs());
            assertTrue(v.frame(1016, false));
            assertEquals(0xFF0000FF, v.pixels()[30], "幅も、終わった補間の最後の色も載る");
            drive(v, 1032, 2000);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
        }
    }

    /** 見えない間に補間だけが終わった（ほかに何も変わらない）ときも、最後の値を描く。 */
    @Test
    void anAnimationThatEndsWhileHiddenShowsItsLastValue() {
        for (String how : List.of("animation:g 200ms forwards", "background:#00f;transition:background 200ms")) {
            try (View v = view(PAGE + "<style>#a.go{" + how + "}@keyframes g{to{background:#00f}}</style>")) {
                Element a = v.window().getDocument().getElementById("a");
                v.frame(0, true);
                a.setClassName("go");
                for (int t = 16; t < 100; t += 16) v.frame(t, false);
                v.setVisible(false);
                drive(v, 100, 900);
                v.setVisible(true);
                assertTrue(v.frame(1000, false));
                assertEquals(0xFF0000FF, v.pixels()[5], how);
            }
        }
    }

    /** 求められれば見えなくても描く: {@code frame(…, true)} は最後に確定したフレームを、{@code render} は渡したフレームを描く。 */
    @Test
    void aHostCanStillDrawAHiddenView() {
        try (View v = view(PAGE)) {
            v.frame(0, true);
            v.window().getDocument().getElementById("a").setAttribute("style", "background:#0f0");
            v.stepLogic(16);
            v.setVisible(false);
            assertFalse(v.frame(32, false));
            assertEquals(0xFFFF0000, v.pixels()[0]);
            assertTrue(v.render(v.frames().committed().orElseThrow(), 32));
            assertEquals(0xFF00FF00, v.pixels()[0]);
            assertTrue(v.frame(48, true));
        }
    }

    /** 仕事と入力は見えなくても動く。大きさの変化は見えてから組む。 */
    @Test
    void workInputAndResizingKeepWorkingWhileHidden() {
        try (View v = view(PAGE)) {
            Document d = v.window().getDocument();
            HTMLInputElement field = (HTMLInputElement) d.getElementById("i");
            v.frame(0, true);
            v.setVisible(false);
            field.focus();
            v.input().dispatch(HostInput.text("ab")).toCompletableFuture().join();
            assertEquals("ab", field.getValue());
            List<String> log = new ArrayList<>();
            v.post(w -> w.queueMicrotask(() -> log.add("post")));
            assertEquals(List.of("post"), log);
            v.window().queueMicrotask(() -> log.add("outside"));
            assertEquals(0, v.untilNextFrameMs(), "コールバックの外で入れたマイクロタスクは、次のフレームが動かす");
            v.frame(16, false);
            assertEquals(List.of("post", "outside"), log);
            v.resize(200, 80);
            v.setVisible(true);
            v.frame(1000, false);
            v.frame(2000, false);
            assertEquals(200, v.window().getInnerWidth());
        }
    }

    /** ワーカー方式でも同じ: 描く側のスレッドから知らせ、起床の条件は公開した値で答える。 */
    @Test
    void aWorkerViewSleepsToo() throws Exception {
        try (View v = BulixEngine.html(PAGE).size(100, 60).systemFonts(false).manualTime().workerThread().build()) {
            List<String> log = java.util.Collections.synchronizedList(new ArrayList<>());
            v.post(w -> {
                listen(w, log);
                w.requestAnimationFrame(new FrameRequestCallback() {
                    @Override public void call(double t) { w.requestAnimationFrame(this); }
                });
            }).get(20, TimeUnit.SECONDS);
            v.frame(0, true);
            v.setVisible(false);
            v.post(w -> log.add("after")).get(20, TimeUnit.SECONDS);
            assertEquals(List.of("document hidden true truetruefalsetrue", "window hidden true", "after"), log);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            assertFalse(v.frame(16, false));
            v.setVisible(true);
            v.post(w -> { }).get(20, TimeUnit.SECONDS);
            assertEquals(0, v.untilNextFrameMs());
        }
    }
}
