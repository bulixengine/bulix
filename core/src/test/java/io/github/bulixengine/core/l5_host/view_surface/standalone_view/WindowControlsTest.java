package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowState;

import io.github.bulixengine.web.Element;
import io.github.bulixengine.platform.window.WindowState.DisplayState;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 頁から窓を操作する Java の口 {@link WindowControls}（計画書 §3.8 BX-259 ②）を、OS の窓なしで確かめる: 論理のスレッドで動くボタンの処理が
 * 出した閉じる・最小化・最大化・元に戻すの求めを窓のスレッドが窓の系に行わせること、窓の状態の知らせが論理のスレッドの受け手へ届くこと、
 * Java から示した最大化のボタンを OS の当たり判定の答えにすること。HTML と CSS には何も足さない（頁は Web の標準のまま）。
 */
class WindowControlsTest {
    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);

    private static WindowSpec spec(int w, int h) {
        return WindowSpec.of("test", w, h).visible(false).decorated(false);
    }

    /** 論理のスレッドが今入っている仕事を全て片付けるまで待つ（実時間を眠らない）。 */
    private static void settle(StandaloneHost v) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        v.post(() -> done.complete(null));
        done.get(20, TimeUnit.SECONDS);
    }

    private static final String CHROME = "<html><body style='margin:0;background:#fff'>"
            + "<header style='position:absolute;left:0;top:0;width:200px;height:30px;app-region:drag;background:#334'>"
            + "<button id='min' style='position:absolute;left:80px;top:0;width:40px;height:30px;app-region:no-drag'>_</button>"
            + "<button id='max' style='position:absolute;left:120px;top:0;width:40px;height:30px;app-region:no-drag'>"
            + "<span id='icon' style='display:block;width:20px;height:20px'></span></button>"
            + "<button id='close' style='position:absolute;left:160px;top:0;width:40px;height:30px;app-region:no-drag'>x</button>"
            + "</header>"
            + "<button id='plain' style='position:absolute;left:0;top:60px;width:40px;height:30px'>m</button>"
            + "</body></html>";

    /** 頁のボタンに Java から窓の操作を付ける（見本の窓の作りと同じ形）。 */
    private static void wire(StandaloneHost view, List<String> logicThreads) {
        WindowControls win = view.windowControls();
        io.github.bulixengine.web.Document doc = view.document();
        doc.getElementById("min").addEventListener("click", e -> win.minimize());
        doc.getElementById("max").addEventListener("click", e -> {
            logicThreads.add(Thread.currentThread().getName());
            if (win.state().displayState() == DisplayState.MAXIMIZED) win.restore();
            else win.maximize();
        });
        doc.getElementById("close").addEventListener("click", e -> win.close());
        win.addStateListener(s -> doc.getElementById("max").getClassList()
                .toggle("restore", s.displayState() == DisplayState.MAXIMIZED));
    }

    @Test
    void pageButtonsOperateTheWindowFromTheWindowThread() throws Exception {
        List<String> logicThreads = Collections.synchronizedList(new ArrayList<>());
        StandaloneHost view = new StandaloneHost(CHROME, 200, 120, FontResolver.FALLBACK, LogicLoop.worker("controls-logic"));
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(spec(200, 120), view, null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            view.post(() -> wire(view, logicThreads));
            settle(view);
            app.step();

            press(app, view, w, 140, 15); // 最大化のボタン
            assertEquals(List.of(PlatformWindow.Command.MAXIMIZE), w.performed);
            assertEquals(Thread.currentThread(), w.performedOn.get(0), "求めは窓を開いたスレッドで行う（論理のスレッドは窓の系を呼ばない）");
            assertEquals(List.of("controls-logic"), logicThreads, "ボタンの処理は論理のスレッドで動く");
            assertEquals(DisplayState.MAXIMIZED, view.windowControls().state().displayState());
            CompletableFuture<Boolean> marked = new CompletableFuture<>();
            view.post(() -> marked.complete(view.document().getElementById("max").getClassList().contains("restore")));
            assertTrue(marked.get(20, TimeUnit.SECONDS), "受け手が頁の class を替えてボタンの絵を切り替える");

            press(app, view, w, 140, 15); // もう一度押すと元に戻す
            assertEquals(PlatformWindow.Command.RESTORE, w.performed.get(1));
            assertEquals(DisplayState.NORMAL, view.windowControls().state().displayState());

            press(app, view, w, 100, 15);
            assertEquals(PlatformWindow.Command.MINIMIZE, w.performed.get(2));
            assertEquals(DisplayState.MINIMIZED, view.windowControls().state().displayState());

            w.click(180, 15);
            app.step();
            settle(view);
            for (int i = 0; i < 3 && !app.windows().isEmpty(); i++) app.step(); // 求めを行い、OS の閉じる求めで閉じる
            assertEquals(PlatformWindow.Command.CLOSE, w.performed.get(3));
            assertTrue(app.windows().isEmpty(), "閉じる求めで窓を閉じる");
            assertTrue(w.closed());
            assertFalse(view.windowControls().attached(), "閉じた窓の口は外れ、求めは何もしない");
            view.windowControls().maximize();
            assertEquals(4, w.performed.size());
        }
    }

    /**
     * 窓の {@code (x, y)} を押して離し、ボタンの処理（論理のスレッド）が出した求めを窓のスレッドが行い、その結果の状態が受け手まで届くまで回す
     * （論理のスレッドがいつ求めを出しても同じ所で止まる）。
     */
    private static void press(WindowApp app, StandaloneHost view, FakeWindowSystem.FakeWindow w, double x, double y) throws Exception {
        w.click(x, y);
        app.step();   // 入力を論理のスレッドへ
        settle(view); // ボタンの処理が求めを出す
        app.step();   // 窓のスレッドが求めを行う（窓の系は結果を出来事で返す）
        app.step();   // 結果の状態の知らせを配る
        settle(view); // 状態の受け手（論理のスレッド）
    }

    @Test
    void osStateChangesReachTheListenersInOrderOnTheLogicThread() throws Exception {
        StandaloneHost view = new StandaloneHost(CHROME, 200, 120, FontResolver.FALLBACK, LogicLoop.worker("state-logic"));
        List<String> heard = Collections.synchronizedList(new ArrayList<>());
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(spec(200, 120), view, null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            view.windowControls().addStateListener(s -> heard.add(Thread.currentThread().getName() + " " + s.displayState() + " " + s.focused()));
            assertEquals(WindowState.INITIAL, view.windowControls().state());
            w.osFocus(true);
            w.osDisplayState(DisplayState.MAXIMIZED);
            w.osDisplayState(DisplayState.MAXIMIZED); // 同じ状態は知らせない
            w.osDisplayState(DisplayState.MINIMIZED);
            w.osFocus(false);
            w.osDisplayState(DisplayState.NORMAL);
            app.step();
            settle(view);
            assertEquals(List.of("state-logic NORMAL true", "state-logic MAXIMIZED true", "state-logic MINIMIZED true",
                    "state-logic MINIMIZED false", "state-logic NORMAL false"), heard);
            assertEquals(new WindowState(DisplayState.NORMAL, false), view.windowControls().state());

            java.util.function.Consumer<WindowState> second = s -> heard.add("second " + s.displayState());
            view.windowControls().addStateListener(second);
            w.osDisplayState(DisplayState.MAXIMIZED);
            app.step();
            settle(view); // 届けてから外す（外した後の知らせは届けない）
            view.windowControls().removeStateListener(second);
            w.osDisplayState(DisplayState.NORMAL);
            app.step();
            settle(view);
            assertEquals(List.of("state-logic MAXIMIZED false", "second MAXIMIZED", "state-logic NORMAL false"),
                    heard.subList(5, heard.size()), "外した受け手は呼ばない");
        }
    }

    @Test
    void theMaximizeButtonDeclaredFromJavaIsAnsweredFromTheDrawnFrame() {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(spec(200, 120), new StandaloneHost(CHROME, 200, 120), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(140, 15), "示す前は no-drag のボタン（頁の中）");
            assertEquals(WindowEvents.Region.CAPTION, w.regionAt(40, 15));

            Element max = win.view().document().getElementById("max");
            win.view().windowControls().setMaximizeButton(max);
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(124, 25), "Java から示した要素が最大化のボタン");
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(130, 10), "その中の子の箱もボタン");
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(100, 15), "他のボタンは頁の中");
            assertEquals(WindowEvents.Region.CAPTION, w.regionAt(40, 15), "題の棒はそのまま");
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(20, 70));

            win.view().windowControls().setMaximizeButton(win.view().document().getElementById("plain"));
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(140, 15), "示し直すと前の要素は外れる");
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(20, 70), "題の棒の外の要素も示せる");

            win.view().post(() -> win.view().root().getNodeById("plain").setAttribute("style",
                    "position:absolute;left:100px;top:60px;width:40px;height:30px"));
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(20, 70), "動かした頁は描くまで答えに出ない");
            app.step();
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(20, 70));
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(120, 70), "描いたら新しい位置で答える");

            w.moveToScreen(2f);
            system.pollEvents();
            assertEquals(WindowEvents.Region.MAXIMIZE_BUTTON, w.regionAt(240, 140), "窓の画素を倍率で割って CSS px で答える");

            win.view().windowControls().setMaximizeButton(null);
            assertEquals(WindowEvents.Region.CLIENT, w.regionAt(240, 140), "null で外す");
        }
    }

    @Test
    void requestsWithoutAWindowDoNothing() {
        try (StandaloneHost view = new StandaloneHost(CHROME, 200, 120)) {
            WindowControls c = view.windowControls();
            assertFalse(c.attached(), "窓なしの描画（--png・MOD の面）では窓に出ていない");
            c.maximize();
            c.close();
            List<PlatformWindow.Command> drained = new ArrayList<>();
            c.drain(drained::add);
            assertTrue(drained.isEmpty(), "窓が無い間の求めは溜めない");
            assertEquals(WindowEvents.Region.CLIENT, view.regionAt(140, 15));
        }
    }

    /**
     * 最小化した窓の頁は見えない（{@code document.hidden}。BX-376）: アニメーションで回り続けず、タイマーだけが 1 秒に 1 度まで動く。画面に出した知らせが来ない窓
     * （{@code frameReady} が偽）でもタイマーは進む。元に戻すと、次のフレームで溜まった変化を描く。
     */
    @Test
    void aMinimizedWindowIsHiddenAndSleeps() {
        StandaloneHost view = new StandaloneHost("<html><body style='margin:0;background:#fff'><div id='a' style='width:50px;height:50px;background:#f00'></div></body></html>",
                200, 120, FontResolver.FALLBACK);
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(spec(200, 120), view, null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            io.github.bulixengine.web.Document doc = view.document();
            io.github.bulixengine.web.Window page = doc.getDefaultView();
            List<String> heard = new ArrayList<>();
            doc.addEventListener("visibilitychange", e -> heard.add(doc.getVisibilityState()));
            int[] frames = {0}, ticks = {0};
            page.requestAnimationFrame(new io.github.bulixengine.web.FrameRequestCallback() {
                @Override public void call(double t) {
                    frames[0]++;
                    page.requestAnimationFrame(this);
                }
            });
            page.setInterval(() -> ticks[0]++, 100);
            for (int i = 0; i < 5; i++) app.step();
            assertTrue(frames[0] > 0);
            w.osDisplayState(DisplayState.MINIMIZED);
            app.step();
            assertEquals(List.of("hidden"), heard);
            w.ready(false);
            int framesWas = frames[0], ticksWas = ticks[0], presents = w.presents();
            doc.getElementById("a").setAttribute("style", "width:50px;height:50px;background:#00f");
            long until = clock.millis() + 5000;
            int rounds = 0;
            while (clock.millis() < until) {
                app.step();
                system.waitEvents(app.idleWaitMs());
                rounds++;
            }
            assertEquals(framesWas, frames[0], "rAF は止まる");
            assertEquals(presents, w.presents(), "描かない");
            assertTrue(ticks[0] - ticksWas >= 4 && ticks[0] - ticksWas <= 6, "タイマーは 1 秒に 1 度: " + (ticks[0] - ticksWas));
            assertTrue(rounds <= 30, "回り続けない: " + rounds);
            w.ready(true);
            w.osDisplayState(DisplayState.NORMAL);
            app.step();
            assertEquals(List.of("hidden", "visible"), heard);
            assertEquals(0x0000FF, w.pixel(10, 10));
            assertTrue(frames[0] > framesWas);
        }
    }
}
