package com.nishiyu.enderframelib.desktop.win32;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓（FFM。M6c ②）を確かめる: 窓へ積んだメッセージが出来事に写ること（座標・ボタン・ホイールの向き・キー・サロゲートの組・
 * 大きさ・閉じる求め）、出した画素が窓に出ること（窓の描き直しの経路で写す）、クリップボードの往復。見えない窓で行う。
 */
class Win32WindowTest {
    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
    }

    /** 届いた出来事を文字にして並べる（ポインタが窓の外に居ることによる「出た」は除く）。 */
    private static final class Recorder implements Win32Window.Events {
        final List<String> log = new ArrayList<>();
        @Override public void mouseMoved(int x, int y) { log.add("move " + x + "," + y); }
        @Override public void mouseButton(int button, boolean down) { log.add((down ? "down " : "up ") + button); }
        @Override public void wheel(double dx, double dy) { log.add("wheel " + dx + "," + dy); }
        @Override public void key(int key, int mods, boolean down) { log.add((down ? "key " : "keyup ") + key); }
        @Override public void character(int cp) { log.add("char " + Integer.toHexString(cp)); }
        @Override public void resized(int w, int h) { log.add("size " + w + "x" + h); }
        @Override public void closeRequested() { log.add("close"); }
    }

    @Test
    void postedMessagesBecomeEvents() {
        Recorder r = new Recorder();
        try (Win32Window w = new Win32Window("test", 200, 100, true, false, r)) {
            w.pollEvents();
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
            w.post(Win32.WM_CLOSE, 0, 0);
            w.pollEvents();
            assertEquals(List.of("move 30,40", "move -5,7", "down 0", "up 0", "down 1", "up 1",
                    "wheel 0.0,1.0", "wheel 0.0,-2.0", "wheel -1.0,0.0", "key 263", "keyup 263",
                    "char 78", "char 1f600", "size 320x240", "close"), r.log);
            assertTrue(w.shouldClose(), "閉じる求めは窓を壊さず印だけ付ける");
            assertNotEquals(0, w.handle());
        }
    }

    @Test
    void clientSizeIsTheRequestedSize() {
        try (Win32Window w = new Win32Window("test", 321, 123, false, false, new Win32Window.Events() {})) {
            int[] size = new int[2];
            w.clientSize(size);
            assertArrayEquals(new int[] {321, 123}, size, "枠を除いた窓の中が求めた大きさ");
        }
    }

    @Test
    void presentedPixelsReachTheWindow() {
        int width = 64, height = 32;
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) argb[y * width + x] = 0xFF000000 | (x < 32 ? 0xFF0000 : 0x0000FF) | (y < 16 ? 0 : 0x00FF00);
        }
        try (Win32Window w = new Win32Window("test", width, height, false, false, new Win32Window.Events() {})) {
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
        try (Win32Window w = new Win32Window("test", 10, 10, false, false, new Win32Window.Events() {})) {
            Win32Clipboard clip = new Win32Clipboard(w.handle());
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
        Win32Window.Events throwing = new Win32Window.Events() {
            @Override public void character(int cp) { throw new IllegalStateException("from-callback"); }
        };
        try (Win32Window w = new Win32Window("test", 10, 10, false, false, throwing)) {
            w.post(Win32.WM_CHAR, 'q', 1);
            IllegalStateException e = assertThrows(IllegalStateException.class, w::pollEvents);
            assertEquals("from-callback", e.getMessage(), "upcall の中の例外は JVM を落とさず、配る側が投げ直す");
            w.pollEvents(); // 一度だけ投げる
        }
    }
}
