package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓（FFM。M6c ①②）を確かめる: 窓へ積んだメッセージが窓の口の出来事に写ること（座標・ボタン・ホイールの向き・キー・
 * サロゲートの組・大きさ・移動の描き直し）と閉じる求めの印、出した画素が窓に出ること（窓の描き直しの経路で写す）、描画先が CPU であること、
 * クリップボードの往復、窓の系が配る・投げ直すこと。見えない窓で行う。
 */
class Win32WindowTest {
    private Win32WindowSystem system;

    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
        system = new Win32WindowSystem();
    }

    @AfterEach
    void closeSystem() {
        if (system != null) system.close();
    }

    private Win32Window open(int w, int h, boolean resizable, WindowEvents events) {
        // 窓のメッセージの写しを見る試験なので CPU の描画先（GL のコンテキストを作らない。GPU の描画先は Win32GlTest）
        return system.open(WindowSpec.of("test", w, h).resizable(resizable).visible(false).render(WindowSpec.Render.SOFTWARE), events);
    }

    /** 届いた出来事を文字にして並べる（ポインタが窓の外に居ることによる「出た」は除く）。 */
    private static final class Recorder implements WindowEvents {
        final List<String> log = new ArrayList<>();
        @Override public void mouseMoved(double x, double y) { log.add("move " + (int) x + "," + (int) y); }
        @Override public void mouseButton(int button, boolean down) { log.add((down ? "down " : "up ") + button); }
        @Override public void wheel(double dx, double dy) { log.add("wheel " + dx + "," + dy); }
        @Override public void key(int key, int mods, boolean down) { log.add((down ? "key " : "keyup ") + key); }
        @Override public void character(int cp) { log.add("char " + Integer.toHexString(cp)); }
        @Override public void resized(int w, int h) { log.add("size " + w + "x" + h); }
        @Override public void refresh() { log.add("refresh"); }
    }

    @Test
    void postedMessagesBecomeEvents() {
        Recorder r = new Recorder();
        try (Win32Window w = open(200, 100, true, r)) {
            system.pollEvents();
            r.log.clear();
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(-5, 7));
            w.post(Win32.WM_LBUTTONDOWN, 1, Win32Capture.point(30, 40));
            w.post(Win32.WM_LBUTTONUP, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_RBUTTONDOWN, 2, Win32Capture.point(30, 40));
            w.post(Win32.WM_RBUTTONUP, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_MOUSEWHEEL, (long) (120 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_MOUSEWHEEL, (long) (-240 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_MOUSEHWHEEL, (long) (120 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_KEYDOWN, 0x25, 1); // ←（文字にならないキー。TranslateMessage が文字を足さない）
            w.post(Win32.WM_KEYUP, 0x25, 0xC000_0001L);
            w.post(Win32.WM_KEYDOWN, 0xFF, 1); // 写せないキーは送らない
            w.post(Win32.WM_CHAR, 'x', 1);
            w.post(Win32.WM_CHAR, 0xD83D, 1); // 😀 のサロゲートの組
            w.post(Win32.WM_CHAR, 0xDE00, 1);
            w.post(Win32.WM_CHAR, 0x08, 1); // 制御文字は送らない
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(320, 240));
            w.post(Win32.WM_SIZE, 0, 0); // 最小化の 0 は送らない
            w.post(Win32.WM_MOVE, 0, 0);
            assertFalse(w.closeRequested());
            w.post(Win32.WM_CLOSE, 0, 0);
            system.pollEvents();
            assertEquals(List.of("move 30,40", "move -5,7", "down 0", "up 0", "down 1", "up 1",
                    "wheel 0.0,1.0", "wheel 0.0,-2.0", "wheel -1.0,0.0", "key 263", "keyup 263",
                    "char 78", "char 1f600", "size 320x240", "refresh"), r.log);
            assertTrue(w.closeRequested(), "閉じる求めは窓を壊さず印だけ付ける");
            assertNotEquals(0, w.handle());
        }
    }

    @Test
    void clientSizeIsTheRequestedSize() {
        try (Win32Window w = open(321, 123, false, new WindowEvents() {})) {
            assertEquals(321, w.pixelWidth(), "枠を除いた窓の中が求めた大きさ");
            assertEquals(123, w.pixelHeight());
            assertEquals(1f, w.contentScale(), "DPI を知らない窓は等倍（Per-Monitor DPI は M6c ② の残り）");
            assertEquals(PresentTarget.Kind.SOFTWARE, w.target().kind(), "描画先は CPU（GPU は M6c ③ の FFM 版の後）");
            assertEquals(321, w.target().backend().pixmap().width(), "描画先は窓の中の大きさで作る");
        }
    }

    @Test
    void presentedPixelsReachTheWindow() {
        int width = 64, height = 32;
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) argb[y * width + x] = 0xFF000000 | (x < 32 ? 0xFF0000 : 0x0000FF) | (y < 16 ? 0 : 0x00FF00);
        }
        try (Win32Window w = open(width, height, false, new WindowEvents() {})) {
            w.present(argb, width, height);
            int[] got = Win32Capture.client(w, width, height);
            assertEquals(0xFF0000, got[0], "左上");
            assertEquals(0x0000FF, got[40], "右上");
            assertEquals(0xFFFF00, got[20 * width + 5], "左下（上下が逆にならない）");
            assertEquals(0x00FFFF, got[height * width - 1], "右下");
            w.present(new int[] {0xFF123456}, 1, 1);
            assertEquals(0x123456, Win32Capture.client(w, 1, 1)[0], "最後に出した画素で描き直す");
        }
    }

    @Test
    void clipboardRoundTripsUnicodeText() {
        try (Win32Window w = open(10, 10, false, new WindowEvents() {})) {
            var clip = w.clipboard();
            String before = clip.get();
            try {
                clip.set("クリップ😀 board");
                assertEquals("クリップ😀 board", clip.get());
                clip.set("");
                assertEquals("", clip.get());
            } finally {
                clip.set(before); // 作者のクリップボードを戻す
            }
        }
    }

    @Test
    void failuresInTheWindowProcedureAreRethrownByPoll() {
        WindowEvents throwing = new WindowEvents() {
            @Override public void character(int cp) { throw new IllegalStateException("from-callback"); }
        };
        try (Win32Window w = open(10, 10, false, throwing)) {
            w.post(Win32.WM_CHAR, 'q', 1);
            IllegalStateException e = assertThrows(IllegalStateException.class, system::pollEvents);
            assertEquals("from-callback", e.getMessage(), "upcall の中の例外は JVM を落とさず、配る側が投げ直す");
            system.pollEvents(); // 一度だけ投げる
        }
    }

    @Test
    void theSystemDispatchesToEveryWindowAndForgetsClosedOnes() {
        Recorder a = new Recorder(), b = new Recorder();
        Win32Window wa = open(50, 50, false, a), wb = open(60, 60, false, b);
        system.pollEvents();
        a.log.clear();
        b.log.clear();
        wa.post(Win32.WM_CHAR, 'a', 1);
        wb.post(Win32.WM_CHAR, 'b', 1);
        system.pollEvents();
        assertEquals(List.of("char 61"), a.log, "1 度の配りで窓ごとの出来事へ届く");
        assertEquals(List.of("char 62"), b.log);
        assertEquals(2, system.windows().size());
        wa.close();
        assertEquals(List.of(wb), system.windows(), "閉じた窓は系から外れる");
        wa.close(); // 二度閉じてよい
        system.close();
        assertTrue(system.windows().isEmpty(), "系を閉じると残りの窓も閉じる");
    }
}
