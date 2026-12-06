package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.WindowApp;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.common.WindowSystem;
import com.nishiyu.enderframelib.common.WindowedView;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓を窓の口で通しで確かめる（M6c ①②）: 窓のメッセージがビューの入力になり（クリック・文字・キーの DOM の名前）、描いたフレームが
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
        return WindowSpec.of("test", 160, 100).visible(false).images(ImageProvider.web()).render(WindowSpec.Render.SOFTWARE);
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
            int[] px = Win32Capture.client(w, 160, 100);
            assertEquals(0xFF0000, px[10 * 160 + 10], "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, px[10 * 160 + 100], "地は白");

            StandaloneHost view = win.view();
            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((com.nishiyu.enderframelib.api.event.UIEvents.Keyboard) e).getKey()));
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(10, 60));
            w.post(Win32.WM_LBUTTONDOWN, 1, Win32Capture.point(10, 60));
            w.post(Win32.WM_LBUTTONUP, 0, Win32Capture.point(10, 60));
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

    @Test
    void resizingTheWindowResizesTheTargetAndTheView() {
        try (WindowApp app = new WindowApp(new Win32WindowSystem(), new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            Win32Window w = (Win32Window) win.window();
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            app.system().pollEvents();
            assertEquals(300, w.target().backend().pixmap().width(), "描画先を窓の大きさで作り直す");
            assertEquals(200, w.target().backend().pixmap().height());
            assertEquals(300, win.view().width(), "ビューも窓の大きさを追う");
            assertEquals(200, win.view().height());
        }
    }
}
