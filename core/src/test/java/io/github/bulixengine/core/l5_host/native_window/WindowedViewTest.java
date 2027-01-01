package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 窓の口と、ビューを窓に出す部品（計画書 §3.8 BX-259 ①）を、OS の窓なしで確かめる: 試験の窓の系 {@link FakeWindowSystem} と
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
        system.keyNames = code -> code == KeyCodes.A ? "q" : null; // AZERTY の配列の窓
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertTrue(app.step(), "最初のフレームを描く");
            assertEquals(0xFF0000, w.pixel(10, 10), "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, w.pixel(100, 10), "地は白");

            StandaloneHost view = win.view();
            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((KeyboardEvent) e).getKey()));
            w.click(10, 60);
            w.type("hあ");
            w.key(KeyCodes.A, true);
            w.key(KeyCodes.LEFT, true);
            app.step();
            assertEquals("field", view.focusedId(), "クリックで入力欄にフォーカスが移る");
            assertEquals("hあ", view.root().getNodeById("field").getAttribute("value"), "文字が入力欄に入る");
            assertEquals(List.of("q", "ArrowLeft"), keys, "キーは DOM の名前で届き、印字キーの名前は窓の表から引く");
        }
    }

    /** 窓の系が渡した修飾キーが、移動・押下・クリック・ホイールのイベントまで届く（BX-373）。 */
    @Test
    void theModifiersOfTheWindowReachTheMouseEvents() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            List<String> log = new ArrayList<>();
            for (String type : List.of("mousemove", "mousedown", "click", "wheel")) {
                win.view().document().addEventListener(type, e -> {
                    var m = (io.github.bulixengine.web.MouseEvent) e;
                    log.add(type + (m.isCtrlKey() ? " ctrl" : "") + (m.isAltKey() ? " alt" : ""));
                });
            }
            w.mods(KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT);
            w.click(10, 10);
            w.mods(KeyCodes.MOD_CONTROL);
            w.wheel(0, 1);
            w.mods(0);
            w.wheel(0, 1);
            app.step();
            assertEquals(List.of("mousemove ctrl alt", "mousedown ctrl alt", "click ctrl alt", "wheel ctrl", "wheel"), log);
        }
    }

    @Test
    void resizingTheWindowResizesTheTargetAndTheViewAndDrawsAtOnce() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            int before = w.presents();
            w.resizeTo(300, 200);
            system.pollEvents(); // 大きさの変更の出来事の中で描く（OS がメッセージの回しを握っている間も絵が追う）
            assertEquals(before + 1, w.presents(), "大きさの出来事の中で 1 フレーム出す");
            assertEquals(300, w.lastW(), "描画先を窓の大きさで作り直す");
            assertEquals(200, w.lastH());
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
            assertEquals(160, win.view().width(), "CSS px の大きさは変わらない");
            assertEquals(100, win.view().height());
            assertEquals(320, w.lastW(), "窓へ出す画素は倍率を掛けた大きさ");
            assertEquals(200, w.lastH());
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
            assertEquals(240, w.lastW());
            assertEquals(150, w.lastH());
        }
    }

    @Test
    void osRefreshDrawsWhileTheOsHoldsTheLoopButNotMoreThanOncePerInterval() {
        try (WindowApp app = app()) {
            app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            int before = w.presents();
            w.osRefresh();
            w.osRefresh();
            system.pollEvents();
            assertEquals(before + 1, w.presents(), "同じ時刻の求めは 1 度だけ描く");
            clock.advanceMillis(WindowApp.IDLE_WAIT_MS);
            w.osRefresh();
            system.pollEvents();
            assertEquals(before + 2, w.presents(), "間隔が過ぎれば次の求めで描く");
        }
    }

    @Test
    void osPulseAdvancesFramesLikeTheMainLoopWhileTheOsHoldsIt() {
        try (WindowApp app = app()) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            assertTrue(app.step());
            for (int i = 0; i < 3; i++) app.step(); // 読み込みの後の後始末のフレームが落ち着くまで
            int before = w.presents();
            w.osPulse();
            system.pollEvents();
            assertEquals(before, w.presents(), "変化が無ければ拍でも描かない（主ループの 1 回りと同じ）");
            win.view().root().getNodeById("red").setAttribute("style",
                    "position:absolute;left:0;top:0;width:40px;height:40px;background:#00f");
            clock.advanceMillis(16);
            w.osPulse();
            system.pollEvents(); // 主ループは回らず、拍だけが届く
            assertEquals(before + 1, w.presents(), "変化があれば拍の中で描いて出す");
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
            int before = w.presents();
            assertFalse(app.step(), "変化が無ければ描かない");
            assertEquals(before, w.presents());
            w.click(10, 60);
            assertTrue(app.step(), "入力が来れば描く");
        }
    }

    @Test
    void severalWindowsRunUntilTheLastIsClosed() {
        system.keyNames = code -> code == KeyCodes.A ? "a1" : null;
        try (WindowApp app = app()) {
            WindowedView first = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            system.keyNames = code -> code == KeyCodes.A ? "a2" : null;
            WindowedView second = app.open(spec(120, 80), new StandaloneHost(PAGE, 120, 80), null);
            FakeWindowSystem.FakeWindow w1 = system.opened.get(0), w2 = system.opened.get(1);
            app.step();
            assertTrue(w1.presents() > 0 && w2.presents() > 0, "どの窓も描く");

            List<String> k1 = new ArrayList<>(), k2 = new ArrayList<>();
            first.view().document().addEventListener("keydown", e -> k1.add(((KeyboardEvent) e).getKey()));
            second.view().document().addEventListener("keydown", e -> k2.add(((KeyboardEvent) e).getKey()));
            w1.key(KeyCodes.A, true);
            w2.key(KeyCodes.A, true);
            app.step();
            assertEquals(List.of("a1"), k1, "キーの名前は窓ごと（プロセスの static に置かない）");
            assertEquals(List.of("a2"), k2);

            w1.requestClose();
            app.step();
            assertTrue(w1.closed(), "閉じるよう求められた窓を閉じる");
            assertFalse(w2.closed(), "他の窓は残る");
            assertEquals(List.of(second), app.windows());

            w2.requestClose();
            app.run(); // 最後の窓が閉じたら戻る
            assertTrue(w2.closed());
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
            assertTrue(w.closed());
            assertEquals(List.of(WindowApp.IDLE_CAP_MS, WindowApp.IDLE_CAP_MS, WindowApp.IDLE_CAP_MS), system.waits,
                    "描くものもタイマーも無いときは回し続けず、出来事か知らせが来るまで窓の系で眠る（BX-338。上限は保険）");
            assertEquals(3 * WindowApp.IDLE_CAP_MS, clock.millis(), "時刻は注入した時計から（実時間を待たない）");
        }
    }

    /** 落ち着くまで回す（描かなくなるまで。最大 10 回）。 */
    private static void calm(WindowApp app) {
        for (int i = 0; i < 10 && app.step(); i++) { }
        for (int i = 0; i < 3; i++) app.step();
        assertFalse(app.step(), "落ち着いた");
    }

    @Test
    void aPageTimerSleepsExactlyUntilItsDeadlineAndFiresThenNotBefore() {
        try (WindowApp app = app()) {
            WindowedView v = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100), null);
            calm(app);
            List<Long> fired = new ArrayList<>();
            v.view().post(() -> v.view().timers().setTimeout(() -> fired.add(clock.millis()), 250));
            long start = clock.millis();
            assertFalse(app.step(), "期限の前は描かない");
            assertEquals(250, app.idleWaitMs(), "タイマーの期限まで眠る（BX-338。次のフレームの頃ごとに起きない）");
            clock.advanceMillis(249);
            app.step();
            assertEquals(List.of(), fired, "期限の前に動かない");
            assertEquals(1, app.idleWaitMs());
            system.waitEvents(app.idleWaitMs());
            app.step();
            assertEquals(List.of(start + 250), fired, "期限に起きて 1 回だけ動く");
            calm(app);
            assertEquals(WindowApp.IDLE_CAP_MS, app.idleWaitMs(), "動いた後は知らせが来るまで眠る");
        }
    }

    @Test
    void aWorkerPageWakesTheWindowOnlyWhenItHasWork() throws Exception {
        LogicLoop loop = LogicLoop.worker("windowed-wake-test");
        try (WindowApp app = app()) {
            WindowedView v = app.open(spec(160, 100), new StandaloneHost(PAGE, 160, 100, SystemFonts.system(), loop), null);
            for (int i = 0; i < 200 && (system.wakes.get() == 0 || app.step() || v.view().needsFrame()); i++) {
                java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
                v.view().post(() -> done.complete(null));
                done.get(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            assertFalse(v.view().needsFrame(), "落ち着いた");
            // 落ち着かせる間に入れた仕事の知らせ（afterDrain）は仕事を終えた後に来る。busy は知らせを出し終えてから下りるので、
            // それを待ってから数える（待たないと、遅れて届いた前の知らせを静止した窓への知らせと数える）
            long settle = System.nanoTime() + 10_000_000_000L;
            while (loop.busy() && System.nanoTime() < settle) Thread.onSpinWait();
            assertFalse(loop.busy(), "論理のスレッドが片付け終えた");
            int before = system.wakes.get();
            long processed = loop.stats().processed();
            for (int i = 0; i < 100; i++) assertFalse(app.step(), "静止した窓は描かない");
            assertEquals(processed, loop.stats().processed(), "静止した窓は論理のスレッドに仕事を入れない（フレームの頼みも照会も）");
            assertEquals(before, system.wakes.get(), "静止した窓は起こされない");
            Thread other = new Thread(() -> v.view().post(() -> v.view().root().getNodeById("red").setAttribute("style",
                    "position:absolute;left:0;top:0;width:40px;height:40px;background:#00f")));
            other.start();
            other.join();
            long deadline = System.nanoTime() + 10_000_000_000L; // 知らせは仕事を片付けた後に来る（実時間を眠らず、来るまで回して待つ）
            while (system.wakes.get() == before && System.nanoTime() < deadline) Thread.onSpinWait();
            assertTrue(system.wakes.get() > before, "ほかのスレッドの仕事は片付けたときに窓の系を起こす");
            assertTrue(v.view().needsFrame(), "起きた窓には変更が見える");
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
        WindowSystem b = named("b", true, 5), a = named("a", true, 5);
        assertSame(a, WindowSystem.choose(List.of(b, a), null), "同じ順なら名前順（ServiceLoader の見つかる順に依らない。GpuBackendProvider と同じ）");
        assertSame(a, WindowSystem.choose(List.of(a, b), null));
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
