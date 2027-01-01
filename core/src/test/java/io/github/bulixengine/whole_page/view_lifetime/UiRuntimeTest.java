package io.github.bulixengine.whole_page.view_lifetime;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.UiStateStore;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Step 5-3: タイマー・リアクティブ状態・pub/sub・canvas が Minecraft なし（コアだけ）で動くことの確認。 */
class UiRuntimeTest {

    private static EngineView load(String html) {
        EngineView view = new EngineView("rt");
        view.loadLocalHtml(html, 320, 240);
        return view;
    }

    // ---------------------------------------------------------------- UiTimers

    @Test
    void animationFrameRunsOnceAndCanBeCancelled() {
        UiTimers timers = new UiTimers("s", new java.util.concurrent.atomic.AtomicInteger(1), () -> 0L, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        List<Double> seen = new ArrayList<>();
        int a = timers.requestAnimationFrame(seen::add);
        int b = timers.requestAnimationFrame(seen::add);
        assertNotEquals(a, b);
        assertTrue(timers.cancelAnimationFrame(b));
        assertFalse(timers.cancelAnimationFrame(b));

        timers.runAnimationFrames(16.5);
        assertEquals(List.of(16.5), seen);
        timers.runAnimationFrames(33.0);
        assertEquals(1, seen.size(), "1 回実行したら解除される");
        assertEquals(-1, timers.requestAnimationFrame(null));
    }

    @Test
    void timeoutAndIntervalFollowTheClock() {
        Clock.Manual clock = new Clock.Manual(7_000_000_000L);
        UiTimers timers = new UiTimers("s", new java.util.concurrent.atomic.AtomicInteger(1), clock::millis, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        AtomicInteger once = new AtomicInteger();
        AtomicInteger every = new AtomicInteger();
        timers.setTimeout(once::incrementAndGet, 100);
        int interval = timers.setInterval(every::incrementAndGet, 50);

        clock.advanceMillis(10);
        timers.runDueTimers(0);
        assertEquals(0, once.get());
        assertEquals(0, every.get());

        clock.advanceMillis(50);
        timers.runDueTimers(0);
        assertEquals(0, once.get());
        assertEquals(1, every.get());

        clock.advanceMillis(60);
        timers.runDueTimers(0);
        assertEquals(1, once.get());
        assertEquals(2, every.get());

        clock.advanceMillis(380);
        timers.runDueTimers(0);
        assertEquals(1, once.get(), "setTimeout は 1 回だけ");
        assertEquals(3, every.get());

        assertTrue(timers.clearInterval(interval));
        clock.advanceMillis(4500);
        timers.runDueTimers(0);
        assertEquals(3, every.get());
        assertTrue(timers.isEmpty());
    }

    /** ビューのタイマーはビューの時計で動く（BX-235A）。時計を差し替えても、待っているタイマーの残りの待ち時間は変わらない。 */
    @Test
    void viewTimersFollowTheViewClock() {
        StandaloneHost view = new StandaloneHost("<div id='x'></div>", 100, 100);
        try {
            AtomicInteger every = new AtomicInteger();
            Clock.Manual first = new Clock.Manual(5_000_000_000L);
            view.clock(first);
            view.timers().setInterval(every::incrementAndGet, 1000);
            first.advanceMillis(600);
            view.timers().runDueTimers(0);
            assertEquals(0, every.get());

            Clock.Manual second = new Clock.Manual(90_000_000_000L); // 別の時計へ: 残り 400ms を保つ
            view.clock(second);
            second.advanceMillis(399);
            view.timers().runDueTimers(0);
            assertEquals(0, every.get(), "差し替えた時計で残りの待ち時間が縮んだ");
            second.advanceMillis(1);
            view.timers().runDueTimers(0);
            assertEquals(1, every.get());
            second.advanceMillis(999);
            view.timers().runDueTimers(0);
            assertEquals(1, every.get());
            second.advanceMillis(1);
            view.timers().runDueTimers(0);
            assertEquals(2, every.get(), "実時間でなくビューの時計で次の回が来る");
        } finally {
            view.close();
        }
    }

    @Test
    void failingCallbackDoesNotStopTheOthers() {
        Clock.Manual clock = new Clock.Manual();
        UiTimers timers = new UiTimers("s", new java.util.concurrent.atomic.AtomicInteger(1), clock::millis, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        AtomicInteger ran = new AtomicInteger();
        timers.requestAnimationFrame(t -> { throw new IllegalStateException("boom"); });
        timers.requestAnimationFrame(t -> ran.incrementAndGet());
        timers.setTimeout(() -> { throw new IllegalStateException("boom"); }, 0);
        timers.setTimeout(ran::incrementAndGet, 0);

        timers.runAnimationFrames(1);
        clock.advanceMillis(10);
        timers.runDueTimers(0);
        assertEquals(2, ran.get());
    }

    @Test
    void framesOfSeveralRegistriesRunAsOneBatch() {
        UiTimers a = new UiTimers("a", new java.util.concurrent.atomic.AtomicInteger(1), () -> 0L, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        UiTimers b = new UiTimers("b", new java.util.concurrent.atomic.AtomicInteger(1), () -> 0L, () -> io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        List<String> order = new ArrayList<>();
        a.requestAnimationFrame(t -> {
            order.add("a");
            // バッチ実行中に登録したものは次のフレームへ回る
            b.requestAnimationFrame(x -> order.add("late"));
        });
        b.requestAnimationFrame(t -> order.add("b"));
        UiTimers.runAnimationFrames(List.of(a, b), 1);
        assertEquals(2, order.size());
        assertTrue(order.containsAll(List.of("a", "b")));
        UiTimers.runAnimationFrames(List.of(a, b), 2);
        assertEquals(3, order.size());
        assertEquals("late", order.get(2));
    }

    @Test
    void closingTheViewDropsItsRegistrations() {
        EngineView view = load("<div id='x'></div>");
        view.timers().setInterval(() -> {}, 10);
        view.timers().requestAnimationFrame(t -> {});
        assertFalse(view.timers().isEmpty());
        view.close();
        assertTrue(view.timers().isEmpty());
    }

    // ---------------------------------------------------------------- UiStateStore

    /** BX-274B: 値はどのスレッドからでも変えてよく、DOM へ写すのは渡した口（ビューの論理のスレッド）が回したときだけ。 */
    @Test
    void stateStoreWritesTheDomOnlyThroughTheLogicRunner() {
        EngineView view = load("<div id='root'><p id='msg'>n={{n}}</p></div>");
        java.util.ArrayDeque<Runnable> logic = new java.util.ArrayDeque<>();
        UiStateStore store = new UiStateStore("rt", () -> view, logic::add);
        AtomicInteger source = new AtomicInteger(3);
        store.bind("n", source::get);
        store.syncToDom();
        assertEquals("3", store.get("n"), "サプライヤは呼び手のスレッドで読む");
        assertEquals("n={{n}}", view.rootNode().getElementById("msg").getTextContent(), "DOM はまだ");
        while (!logic.isEmpty()) logic.poll().run();
        assertEquals("n=3", view.rootNode().getElementById("msg").getTextContent());

        store.set("n", 4);
        assertEquals("n=3", view.rootNode().getElementById("msg").getTextContent(), "値を変えても DOM は論理の口が回るまで");
        while (!logic.isEmpty()) logic.poll().run();
        assertEquals("n=4", view.rootNode().getElementById("msg").getTextContent());
        store.applyToDom();
        assertEquals("n=4", view.rootNode().getElementById("msg").getTextContent(), "変わっていなければ何もしない");
    }

    @Test
    void stateStoreRewritesThePlaceholdersOfTheView() {
        EngineView view = load("<div id='root'><p id='msg'>Hello {{name}}, count is {{count}}</p></div>");
        UiStateStore store = new UiStateStore("rt", () -> view);
        store.set("name", "Alice").set("count", 1);
        store.syncToDom();
        assertEquals("Hello Alice, count is 1", view.rootNode().getElementById("msg").getTextContent());

        store.set("count", 2);
        assertEquals("Hello Alice, count is 2", view.rootNode().getElementById("msg").getTextContent());
        assertEquals("2", store.get("count"));
    }

    @Test
    void stateStoreWatchersAndSuppliersWork() {
        EngineView view = load("<p id='msg'>{{v}}</p>");
        UiStateStore store = new UiStateStore("rt", () -> view);
        List<String> seen = new ArrayList<>();
        store.watch("v", seen::add);
        AtomicInteger source = new AtomicInteger(5);
        store.bind("w", source::get);
        store.set("v", "a").set("v", "a").set("v", "b");
        assertEquals(List.of("a", "b"), seen, "同じ値の再設定では通知しない");
        assertEquals("5", store.get("w"));
        source.set(7);
        store.syncToDom();
        assertEquals("7", store.get("w"), "bind したサプライヤは syncToDom で引き直す");
    }

    @Test
    void stateStoreWithoutViewIsHarmless() {
        UiStateStore store = new UiStateStore("none", () -> null);
        store.set("a", 1);
        store.syncToDom();
        assertEquals("1", store.get("a"));
    }
}
