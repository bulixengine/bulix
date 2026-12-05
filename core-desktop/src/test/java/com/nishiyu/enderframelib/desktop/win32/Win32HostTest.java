package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 のホスト（M6c ②）を通しで確かめる: 窓のメッセージがビューの入力になり（クリック・文字・キーの DOM の名前）、描いたフレームが
 * 窓に出て（窓の描き直しの経路で写す）、窓の大きさの変更で描画先とビューが追う。見えない窓・論理は呼び出し元のスレッドで行う。
 */
class Win32HostTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<input id='field' type='text' style='position:absolute;left:0;top:50px;width:120px;height:20px'>"
            + "</body></html>";

    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
    }

    @Test
    void framesReachTheWindowAndInputReachesTheDocument() {
        long[] now = {0};
        try (StandaloneHost view = new StandaloneHost(PAGE, 160, 100);
             Win32Host host = new Win32Host(view, ImageProvider.web(), "test", true, false, () -> now[0])) {
            assertTrue(host.frame(0, true));
            int[] px = Win32Capture.client(host.window(), 160, 100);
            assertEquals(0xFF0000, px[10 * 160 + 10], "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, px[10 * 160 + 100], "地は白");

            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((com.nishiyu.enderframelib.api.event.UIEvents.Keyboard) e).getKey()));
            Win32Window w = host.window();
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(10, 60));
            w.post(Win32.WM_LBUTTONDOWN, 1, Win32Capture.point(10, 60));
            w.post(Win32.WM_LBUTTONUP, 0, Win32Capture.point(10, 60));
            w.post(Win32.WM_CHAR, 'h', 1);
            w.post(Win32.WM_CHAR, 0x3042, 1); // あ
            w.post(Win32.WM_KEYDOWN, 0x25, 1); // ←
            w.pollEvents();
            assertEquals("field", view.focusedId(), "クリックで入力欄にフォーカスが移る");
            assertEquals("hあ", view.root().getNodeById("field").getAttribute("value"), "文字が入力欄に入る");
            assertEquals(List.of("ArrowLeft"), keys, "キーは DOM の名前で届く");
        }
    }

    @Test
    void resizingTheWindowResizesTheTargetAndTheView() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 160, 100);
             Win32Host host = new Win32Host(view, ImageProvider.web(), "test", true, false, () -> 0L)) {
            host.frame(0, true);
            host.window().post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            host.window().pollEvents();
            assertEquals(300, host.backend().pixmap().width(), "描画先を窓の大きさで作り直す");
            assertEquals(200, host.backend().pixmap().height());
            assertEquals(300, view.width(), "ビューも窓の大きさを追う");
            assertEquals(200, view.height());
        }
    }
}
