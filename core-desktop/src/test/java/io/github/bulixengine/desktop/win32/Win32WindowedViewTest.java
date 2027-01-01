package io.github.bulixengine.desktop.win32;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowSystem;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.api.dom.Window;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓を窓の口で通しで確かめる（BX-259 ①②）: 窓のメッセージがビューの入力になり（クリック・文字・キーの DOM の名前）、描いたフレームが
 * 窓に出て（窓の描き直しの経路で写す）、窓の大きさの変更で描画先とビューが追い、閉じる求めで回しが終わる。窓の系はクラスパスから選ぶと
 * Windows では Win32 になる。見えない窓・論理は呼び出し元のスレッドで行う。
 */
class Win32WindowedViewTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<input id='field' type='text' style='position:absolute;left:0;top:50px;width:120px;height:20px'>"
            + "</body></html>";

    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
    }

    private static WindowSpec spec() {
        // 窓の描き直しの経路（WM_PRINTCLIENT）で写すので CPU の描画先。GPU の描画先は Win32GlTest
        return WindowSpec.of("test", 160, 100).visible(false).render(WindowSpec.Render.SOFTWARE);
    }

    @Test
    void windowsPicksTheWin32WindowSystem() {
        assertEquals("win32", WindowSystem.load(null).name(), "Windows では OS の素の窓を先に選ぶ");
    }

    @Test
    void framesReachTheWindowAndInputReachesTheDocument() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            assertTrue(app.step(), "最初のフレームを描く");
            Win32Window w = (Win32Window) win.window();
            float s = w.contentScale(); // 窓は CSS px に画面の倍率を掛けた画素（画面の DPI に依らない試験）
            int pw = w.pixelWidth();
            int[] px = Win32Capture.client(w, pw, w.pixelHeight());
            assertEquals(0xFF0000, px[Math.round(10 * s) * pw + Math.round(10 * s)], "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, px[Math.round(10 * s) * pw + Math.round(100 * s)], "地は白");

            StandaloneHost view = win.view();
            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((io.github.bulixengine.api.event.KeyboardEvent) e).getKey()));
            long at = Win32Capture.point(Math.round(10 * s), Math.round(60 * s));
            w.post(Win32.WM_MOUSEMOVE, 0, at);
            w.post(Win32.WM_LBUTTONDOWN, 1, at);
            w.post(Win32.WM_LBUTTONUP, 0, at);
            w.post(Win32.WM_CHAR, 'h', 1);
            w.post(Win32.WM_CHAR, 0x3042, 1); // あ
            w.post(Win32.WM_KEYDOWN, 0x25, 1); // ←
            app.step();
            assertEquals("field", view.focusedId(), "クリックで入力欄にフォーカスが移る");
            assertEquals("hあ", view.root().getNodeById("field").getAttribute("value"), "文字が入力欄に入る");
            assertEquals(List.of("ArrowLeft"), keys, "キーは DOM の名前で届く");

            w.post(Win32.WM_CLOSE, 0, 0);
            app.run(); // 閉じる求めで窓を閉じ、最後の窓なので戻る
            assertTrue(app.windows().isEmpty());
            assertEquals(0L, w.handle(), "窓を消した");
        }
    }

    /** 窓のメッセージが運ぶ Ctrl と Shift が、文書のマウスのイベントまで届く（BX-373）。 */
    @Test
    void theModifiersOfAMouseMessageReachTheDocument() {
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            assertTrue(app.step());
            Win32Window w = (Win32Window) win.window();
            float s = w.contentScale();
            List<String> log = new ArrayList<>();
            for (String type : List.of("mousedown", "click", "wheel")) {
                win.view().document().addEventListener(type, e -> {
                    var m = (io.github.bulixengine.api.event.MouseEvent) e;
                    log.add(e.getType() + (m.isCtrlKey() ? " ctrl" : "") + (m.isShiftKey() ? " shift" : ""));
                });
            }
            long at = Win32Capture.point(Math.round(10 * s), Math.round(10 * s));
            w.post(Win32.WM_MOUSEMOVE, Win32.MK_CONTROL, at);
            w.post(Win32.WM_LBUTTONDOWN, 1 | Win32.MK_CONTROL, at);
            w.post(Win32.WM_LBUTTONUP, Win32.MK_CONTROL, at);
            w.post(Win32.WM_MOUSEWHEEL, (long) (120 & 0xFFFF) << 16 | Win32.MK_CONTROL | Win32.MK_SHIFT, 0);
            w.post(Win32.WM_LBUTTONDOWN, 1, at);
            app.step();
            assertEquals(List.of("mousedown ctrl", "click ctrl", "wheel ctrl shift", "mousedown"), log);
        }
    }

    @Test
    void resizingTheWindowResizesTheTargetAndTheView() {
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            Win32Window w = (Win32Window) win.window();
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            app.system().pollEvents();
            float scale = w.contentScale(); // 窓の画素の大きさ ÷ 倍率が CSS px（画面の DPI に依らない試験）
            assertEquals(300, TestWindowRenderer.backendOf(win).pixmap().width(), 1, "描画器を窓の大きさで作り直す");
            assertEquals(200, TestWindowRenderer.backendOf(win).pixmap().height(), 1);
            assertEquals(Math.round(300 / scale), win.view().width(), "ビューも窓の大きさを追う");
            assertEquals(Math.round(200 / scale), win.view().height());
        }
    }

    /** OS が最小化した窓の文書は見えなくなり、{@code requestAnimationFrame} が止まる。元に戻すと、溜まった変化を描く（BX-376）。 */
    @Test
    void aMinimizedWindowHidesItsDocument() {
        Clock.Manual clock = new Clock.Manual();
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), clock)) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            Win32Window w = (Win32Window) win.window();
            Document doc = win.view().document();
            Window page = doc.getDefaultView();
            List<String> heard = new ArrayList<>();
            doc.addEventListener("visibilitychange", e -> heard.add(doc.getVisibilityState()));
            int[] frames = {0};
            page.requestAnimationFrame(new FrameRequestCallback() {
                @Override
                public void call(double now) {
                    frames[0]++;
                    page.requestAnimationFrame(this);
                }
            });
            steps(app, clock);
            assertTrue(frames[0] > 0);
            w.perform(PlatformWindow.Command.MINIMIZE);
            steps(app, clock);
            assertEquals(List.of("hidden"), heard);
            int before = frames[0];
            doc.getElementById("red").setAttribute("style", "width:40px;height:40px;background:#00f");
            steps(app, clock);
            assertEquals(before, frames[0], "最小化の間は呼ばない");
            w.perform(PlatformWindow.Command.RESTORE);
            steps(app, clock);
            assertEquals(List.of("hidden", "visible"), heard);
            assertTrue(frames[0] > before);
            int at = Math.round(10 * w.contentScale());
            assertEquals(0x0000FF, Win32Capture.client(w, w.pixelWidth(), w.pixelHeight())[at * w.pixelWidth() + at], "最小化の間の変化が窓に出る");
        }
    }

    private static void steps(WindowApp app, Clock.Manual clock) {
        for (int i = 0; i < 4; i++) {
            app.step();
            clock.advanceMillis(16);
        }
    }
}
