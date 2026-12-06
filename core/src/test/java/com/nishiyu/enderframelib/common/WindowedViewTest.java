package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.event.UIEvents;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 窓の口と、ビューを窓に出す部品（計画書 §3.8 M6c ①）を、OS の窓なしで確かめる: 試験の窓の系 {@link FakeWindowSystem} と
 * {@link Clock.Manual} で、入力・大きさ・倍率（DPI）の変化・OS の描き直しの求め・OS がループを握る間の拍・複数の窓・眠り方を決定的に回す。論理は呼び出し元の
 * スレッドで動かす（{@link StandaloneHost} の既定）。
 */
class WindowedViewTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<input id='field' type='text' style='position:absolute;left:0;top:50px;width:120px;height:20px'>"
            + "</body></html>";

    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);

    private WindowApp app() {
        return new WindowApp(system, clock);
    }

    private static WindowSpec spec(int w, int h) {
        return WindowSpec.of("test", w, h).visible(false);
    }

    @Test
    void framesReachTheWindowAndInputReachesTheDocument() {
        system.keyNames = code -> code == Keys.A ? "q" : null; // AZERTY の配列の窓
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertTrue(app.step(), "最初のフレームを描く");
            assertEquals(0xFF0000, w.pixel(10, 10), "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, w.pixel(100, 10), "地は白");

            StandaloneHost view = win.view();
            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((UIEvents.Keyboard) e).getKey()));
            w.click(10, 60);
            w.type("hあ");
            w.key(Keys.A, true);
            w.key(Keys.LEFT, true);
            app.step();
            assertEquals("field", view.focusedId(), "クリックで入力欄にフォーカスが移る");
            assertEquals("hあ", view.root().getNodeById("field").getAttribute("value"), "文字が入力欄に入る");
            assertEquals(List.of("q", "ArrowLeft"), keys, "キーは DOM の名前で届き、印字キーの名前は窓の表から引く");
        }
    }

    @Test
    void resizingTheWindowResizesTheTargetAndTheViewAndDrawsAtOnce() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            int before = w.presents;
            w.resizeTo(300, 200);
            system.pollEvents(); // 大きさの変更の出来事の中で描く（OS がメッセージの回しを握っている間も絵が追う）
            assertEquals(before + 1, w.presents, "大きさの出来事の中で 1 フレーム出す");
            assertEquals(300, w.lastW, "描画先を窓の大きさで作り直す");
            assertEquals(200, w.lastH);
            assertEquals(300, win.view().width(), "ビューも窓の大きさを追う");
            assertEquals(200, win.view().height());
        }
    }

    @Test
    void movingToAHigherDpiScreenKeepsCssSizeAndScalesPixelsAndInput() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            w.moveToScreen(2f);
            system.pollEvents();
            assertEquals(2f, win.scale());
            assertEquals(2f, w.target().backend().devicePixelRatio(), "描画先の倍率が画面に合う");
            assertEquals(160, win.view().width(), "CSS px の大きさは変わらない");
            assertEquals(100, win.view().height());
            assertEquals(320, w.lastW, "窓へ出す画素は倍率を掛けた大きさ");
            assertEquals(200, w.lastH);
            assertEquals(0xFF0000, w.pixel(70, 70), "40 CSS px の箱が 80 画素に描かれる");
            assertEquals(0xFFFFFF, w.pixel(90, 30));

            w.click(20, 120); // 画素 (20, 120) = CSS px (10, 60): 入力欄
            app.step();
            assertEquals("field", win.view().focusedId(), "窓の画素の座標を倍率で割ってビューへ渡す");
        }
    }

    @Test
    void openingOnAHighDpiScreenDrawsTheRequestedCssSize() {
        system.screenScale = 1.5f;
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertEquals(160, win.cssWidth(), "開く途中の大きさの出来事は捨て、開いた後の窓の大きさと倍率で合わせる");
            assertEquals(100, win.cssHeight());
            assertEquals(240, w.lastW);
            assertEquals(150, w.lastH);
        }
    }

    @Test
    void osRefreshDrawsWhileTheOsHoldsTheLoopButNotMoreThanOncePerInterval() {
        try (WindowApp app = app()) {
            app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            int before = w.presents;
            w.osRefresh();
            w.osRefresh();
            system.pollEvents();
            assertEquals(before + 1, w.presents, "同じ時刻の求めは 1 度だけ描く");
            clock.advanceMillis(WindowApp.IDLE_WAIT_MS);
            w.osRefresh();
            system.pollEvents();
            assertEquals(before + 2, w.presents, "間隔が過ぎれば次の求めで描く");
        }
    }

    @Test
    void osPulseAdvancesFramesLikeTheMainLoopWhileTheOsHoldsIt() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertTrue(app.step());
            for (int i = 0; i < 3; i++) app.step(); // 読み込みの後の後始末のフレームが落ち着くまで
            int before = w.presents;
            w.osPulse();
            system.pollEvents();
            assertEquals(before, w.presents, "変化が無ければ拍でも描かない（主ループの 1 回りと同じ）");
            win.view().root().getNodeById("red").setAttribute("style",
                    "position:absolute;left:0;top:0;width:40px;height:40px;background:#00f");
            clock.advanceMillis(16);
            w.osPulse();
            system.pollEvents(); // 主ループは回らず、拍だけが届く
            assertEquals(before + 1, w.presents, "変化があれば拍の中で描いて出す");
            assertEquals(0x0000FF, w.pixel(10, 10));
        }
    }

    @Test
    void idleWindowsSleepInsteadOfDrawing() {
        try (WindowApp app = app()) {
            app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertTrue(app.step());
            for (int i = 0; i < 3; i++) app.step(); // 読み込みの後の後始末のフレームが落ち着くまで
            int before = w.presents;
            assertFalse(app.step(), "変化が無ければ描かない");
            assertEquals(before, w.presents);
            w.click(10, 60);
            assertTrue(app.step(), "入力が来れば描く");
        }
    }

    @Test
    void severalWindowsRunUntilTheLastIsClosed() {
        system.keyNames = code -> code == Keys.A ? "a1" : null;
        try (WindowApp app = app()) {
            WindowedView first = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            system.keyNames = code -> code == Keys.A ? "a2" : null;
            WindowedView second = app.open(spec(120, 80), new StandaloneHost(PAGE, 120, 80), null);
            FakeWindowSystem.FakeWindow w1 = system.opened.get(0), w2 = system.opened.get(1);
            app.step();
            assertTrue(w1.presents > 0 && w2.presents > 0, "どの窓も描く");

            List<String> k1 = new ArrayList<>(), k2 = new ArrayList<>();
            first.view().document().addEventListener("keydown", e -> k1.add(((UIEvents.Keyboard) e).getKey()));
            second.view().document().addEventListener("keydown", e -> k2.add(((UIEvents.Keyboard) e).getKey()));
            w1.key(Keys.A, true);
            w2.key(Keys.A, true);
            app.step();
            assertEquals(List.of("a1"), k1, "キーの名前は窓ごと（プロセスの static に置かない）");
            assertEquals(List.of("a2"), k2);

            w1.requestClose();
            app.step();
            assertTrue(w1.closed, "閉じるよう求められた窓を閉じる");
            assertFalse(w2.closed, "他の窓は残る");
            assertEquals(List.of(second), app.windows());

            w2.requestClose();
            app.run(); // 最後の窓が閉じたら戻る
            assertTrue(w2.closed);
            assertTrue(app.windows().isEmpty());
        }
    }

    @Test
    void runSleepsOnTheWindowSystemWhenIdleAndTimeComesFromTheClock() {
        try (WindowApp app = app()) {
            app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            system.onWait = () -> {
                if (system.waits.size() == 3) w.requestClose(); // 3 回眠ったら利用者が閉じる
            };
            app.run(); // 最後の窓が閉じたら戻る
            assertTrue(w.closed);
            assertEquals(List.of(WindowApp.IDLE_WAIT_MS, WindowApp.IDLE_WAIT_MS, WindowApp.IDLE_WAIT_MS), system.waits,
                    "描くものが無いときは回し続けず、次のフレームの頃まで窓の系で眠る");
            assertEquals(3 * WindowApp.IDLE_WAIT_MS, clock.millis(), "時刻は注入した時計から（実時間を待たない）");
        }
    }

    @Test
    void chooseTakesTheNamedOrTheHighestPriorityAvailableSystem() {
        WindowSystem low = named("glfw", true, 0), high = named("win32", true, 10), off = named("wayland", false, 20);
        assertSame(high, WindowSystem.choose(List.of(low, high, off), null), "使えるもののうち順の大きいもの");
        assertSame(low, WindowSystem.choose(List.of(low, high, off), "GLFW"), "名前で選べる（大文字小文字を問わない）");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> WindowSystem.choose(List.of(low, off), "wayland"));
        assertTrue(e.getMessage().contains("wayland"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> WindowSystem.choose(List.of(off), null), "使えるものが無ければ投げる");
    }

    private static WindowSystem named(String name, boolean available, int priority) {
        return new WindowSystem() {
            @Override public String name() { return name; }
            @Override public boolean available() { return available; }
            @Override public int priority() { return priority; }
            @Override public PlatformWindow open(WindowSpec s, WindowEvents e) { throw new UnsupportedOperationException(); }
            @Override public void pollEvents() {}
            @Override public void waitEvents(long ms) {}
        };
    }

    @Test
    void failingToOpenClosesWhatWasHandedOver() {
        WindowSystem broken = named("broken", true, 0);
        StandaloneHost view = new StandaloneHost(PAGE, 160, 100, SystemFonts.system(), LogicLoop.worker("test-logic"));
        assertThrows(UnsupportedOperationException.class, () -> new WindowedView(broken, spec(160, 100), view, null, clock));
        assertThrows(RejectedExecutionException.class, () -> view.post(() -> {}), "開けなければ受け取ったビューを閉じる（論理のワーカーは止まっている）");
    }
}
