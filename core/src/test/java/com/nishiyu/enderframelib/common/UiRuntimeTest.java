package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.model.CanvasContent;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.Clock;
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
        UiTimers timers = new UiTimers("s", () -> 0L);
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
        UiTimers timers = new UiTimers("s", clock::millis);
        AtomicInteger once = new AtomicInteger();
        AtomicInteger every = new AtomicInteger();
        timers.setTimeout(once::incrementAndGet, 100);
        int interval = timers.setInterval(every::incrementAndGet, 50);

        clock.advanceMillis(10);
        timers.runDueTimers();
        assertEquals(0, once.get());
        assertEquals(0, every.get());

        clock.advanceMillis(50);
        timers.runDueTimers();
        assertEquals(0, once.get());
        assertEquals(1, every.get());

        clock.advanceMillis(60);
        timers.runDueTimers();
        assertEquals(1, once.get());
        assertEquals(2, every.get());

        clock.advanceMillis(380);
        timers.runDueTimers();
        assertEquals(1, once.get(), "setTimeout は 1 回だけ");
        assertEquals(3, every.get());

        assertTrue(timers.clearInterval(interval));
        clock.advanceMillis(4500);
        timers.runDueTimers();
        assertEquals(3, every.get());
        assertTrue(timers.isEmpty());
    }

    /** ビューのタイマーはビューの時計で動く（M3b-4.25a）。時計を差し替えても、待っているタイマーの残りの待ち時間は変わらない。 */
    @Test
    void viewTimersFollowTheViewClock() {
        StandaloneHost view = new StandaloneHost("<div id='x'></div>", 100, 100);
        try {
            AtomicInteger every = new AtomicInteger();
            Clock.Manual first = new Clock.Manual(5_000_000_000L);
            view.clock(first);
            view.timers().setInterval(every::incrementAndGet, 1000);
            first.advanceMillis(600);
            view.timers().runDueTimers();
            assertEquals(0, every.get());

            Clock.Manual second = new Clock.Manual(90_000_000_000L); // 別の時計へ: 残り 400ms を保つ
            view.clock(second);
            second.advanceMillis(399);
            view.timers().runDueTimers();
            assertEquals(0, every.get(), "差し替えた時計で残りの待ち時間が縮んだ");
            second.advanceMillis(1);
            view.timers().runDueTimers();
            assertEquals(1, every.get());
            second.advanceMillis(999);
            view.timers().runDueTimers();
            assertEquals(1, every.get());
            second.advanceMillis(1);
            view.timers().runDueTimers();
            assertEquals(2, every.get(), "実時間でなくビューの時計で次の回が来る");
        } finally {
            view.close();
        }
    }

    @Test
    void failingCallbackDoesNotStopTheOthers() {
        Clock.Manual clock = new Clock.Manual();
        UiTimers timers = new UiTimers("s", clock::millis);
        AtomicInteger ran = new AtomicInteger();
        timers.requestAnimationFrame(t -> { throw new IllegalStateException("boom"); });
        timers.requestAnimationFrame(t -> ran.incrementAndGet());
        timers.setTimeout(() -> { throw new IllegalStateException("boom"); }, 0);
        timers.setTimeout(ran::incrementAndGet, 0);

        timers.runAnimationFrames(1);
        clock.advanceMillis(10);
        timers.runDueTimers();
        assertEquals(2, ran.get());
    }

    @Test
    void framesOfSeveralRegistriesRunAsOneBatch() {
        UiTimers a = new UiTimers("a", () -> 0L);
        UiTimers b = new UiTimers("b", () -> 0L);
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
        view.dataBindings().add(new UiPubSub.DataBinding("x", "c", "p", "text"));
        assertFalse(view.timers().isEmpty());
        view.close();
        assertTrue(view.timers().isEmpty());
        assertTrue(view.dataBindings().isEmpty());
    }

    // ---------------------------------------------------------------- UiStateStore

    /** M3f-9b: 値はどのスレッドからでも変えてよく、DOM へ写すのは渡した口（ビューの論理のスレッド）が回したときだけ。 */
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
        assertEquals(2, store.getInt("count", -1));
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

    // ---------------------------------------------------------------- UiPubSub

    @Test
    void pubSubUpdatesSubscribedViewsOnly() {
        EngineView sub = load("<div><span id='n'>0</span></div>");
        EngineView other = load("<div><span id='n'>0</span></div>");
        UiPubSub bus = new UiPubSub();
        List<String> sent = new ArrayList<>();
        bus.subscriptionSender = sent::add;

        bus.registerDataBinding(sub, "n", "stats", "hp", "text");
        bus.requestSubscribe(sub, "stats");
        bus.registerDataBinding(other, "n", "stats", "hp", "text");
        assertEquals(List.of("stats"), sent);

        assertTrue(bus.receive("stats", true, Map.of("hp", 20)));
        bus.refresh(sub, "stats");
        bus.refresh(other, "stats");
        assertEquals("20", sub.rootNode().getElementById("n").getTextContent());
        assertEquals("0", other.rootNode().getElementById("n").getTextContent(), "購読していないビューは触らない");
        assertEquals(20, bus.getChannelData("stats").get("hp"));

        // 差分更新・削除
        assertTrue(bus.receive("stats", false, Map.of("hp", 15)));
        bus.refresh(sub, "stats");
        assertEquals("15", sub.rootNode().getElementById("n").getTextContent());
        Map<String, Object> removal = new java.util.HashMap<>();
        removal.put("hp", null);
        assertTrue(bus.receive("stats", false, removal));
        bus.refresh(sub, "stats");
        assertFalse(bus.getChannelData("stats").containsKey("hp"));
    }

    @Test
    void pubSubChannelListenersAreCalledEvenWithoutChange() {
        UiPubSub bus = new UiPubSub();
        AtomicInteger calls = new AtomicInteger();
        java.util.function.Consumer<Map<String, Object>> l = m -> calls.incrementAndGet();
        bus.addChannelListener("c", l);
        assertTrue(bus.receive("c", true, Map.of("k", 1)));
        assertFalse(bus.receive("c", true, Map.of("k", 1)), "同じ値は変化ではない");
        assertEquals(2, calls.get());
        bus.removeChannelListener("c", l);
        bus.receive("c", true, Map.of("k", 2));
        assertEquals(2, calls.get());
        bus.clearAll();
        assertTrue(bus.getChannelData("c").isEmpty());
    }

    @Test
    void pubSubReregisteringReplacesTheBinding() {
        EngineView view = load("<span id='n'></span>");
        UiPubSub bus = new UiPubSub();
        bus.registerDataBinding(view, "n", "c1", "a", "text");
        bus.registerDataBinding(view, "n", "c2", "b", "text");
        assertEquals(1, view.dataBindings().size());
        assertEquals("c2", view.dataBindings().get(0).channel());
        HtmlNode tpl = new HtmlNode("template");
        bus.registerVirtualList(view, "n", "c", tpl, 10, 10);
        bus.registerVirtualList(view, "n", "c", tpl, 20, 10);
        assertEquals(1, view.virtualListBindings().size());
        assertEquals(20, view.virtualListBindings().get(0).itemW());
    }

    // ---------------------------------------------------------------- CanvasSurface

    @Test
    void canvasSurfaceDrawsWithoutAnyHost() {
        CanvasSurface canvas = new CanvasSurface();
        assertEquals(CanvasSurface.DEFAULT_WIDTH, canvas.width());
        assertEquals(CanvasSurface.DEFAULT_HEIGHT, canvas.height());
        long before = canvas.context2d().modCount();
        canvas.resize(40, 20).fillRect(0, 0, 10, 10, 0xFFFF0000);
        assertEquals(40, canvas.width());
        assertEquals(0xFFFF0000, canvas.context2d().bitmap().get(5, 5));
        assertEquals(0, canvas.context2d().bitmap().get(30, 15));
        assertTrue(canvas.context2d().modCount() > before);

        canvas.clear();
        assertEquals(0, canvas.context2d().bitmap().get(5, 5));
        canvas.fillRect(0, 0, 0, 5, 0xFF00FF00); // 幅 0 は無視
        canvas.drawLine(0, 10, 39, 10, 2, 0xFF0000FF).drawCircle(20, 10, 5, 0, 0xFFFFFFFF);
        assertNotEquals(0, canvas.context2d().bitmap().get(20, 10));
    }

    @Test
    void canvasSurfaceAdoptsTheElementSize() {
        CanvasSurface canvas = new CanvasSurface();
        canvas.adoptSize(new CanvasContent(64, 32));
        assertEquals(64, canvas.width());
        assertEquals(32, canvas.height());
        canvas.adoptSize(CanvasContent.of(Float.NaN, 9000f)); // 読めない属性・上限を超える属性は箱の組み立てで既定の大きさになる
        assertEquals(CanvasSurface.DEFAULT_WIDTH, canvas.width());
        assertEquals(CanvasSurface.DEFAULT_HEIGHT, canvas.height());
    }
}
