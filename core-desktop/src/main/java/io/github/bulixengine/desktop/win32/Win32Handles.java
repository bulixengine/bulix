package io.github.bulixengine.desktop.win32;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;

/**
 * Win32 の呼び出しのうち、開いて閉じる物（窓・窓の種類・DC・GL のコンテキスト・OLE・合図・メモリ）と、利用者のカーソル・クリップボードに触る物の口
 * （BX-389。失敗を注入する試験は、継いで数え・偽物にする）。作る関数は、作れなければ 0（偽）を返す。消す関数は、消せなければ投げる。
 */
class Win32Handles {
    static final Win32Handles SHARED = new Win32Handles();

    Win32Handles() { }

    /** 作ったスレッドだけが触る、ネイティブのメモリと受け口の区画。 */
    Arena arena() { return Arena.ofConfined(); }

    /** 別のスレッドで作って窓のスレッドで使う区画（後からつなぐ GL のコンテキストの口。BX-407C）。 */
    Arena sharedArena() { return Arena.ofShared(); }

    // ------------------------------------------------------------------ OLE・合図

    /** このスレッドの OLE（STA）を始める（始められたら {@link #oleUninitialize} で終える）。 */
    boolean oleInitialize() {
        try {
            int hr = (int) Win32Ole.OleInitialize.invokeExact(0L);
            return hr == Win32Ole.S_OK || hr == Win32Ole.S_FALSE;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    void oleUninitialize() {
        try {
            Win32Ole.OleUninitialize.invokeExact();
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 自動で戻る・初めは立っていない合図。 */
    long createEvent() {
        try {
            return (long) Win32.CreateEventW.invokeExact(0L, 0, 0, 0L);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    void closeHandle(long handle) { done("CloseHandle", call(Win32.CloseHandle, handle)); }

    boolean registerDragDrop(long hwnd, long target) { return call(Win32Ole.RegisterDragDrop, hwnd, target) == Win32Ole.S_OK; }

    void revokeDragDrop(long hwnd) { done("RevokeDragDrop", call(Win32Ole.RevokeDragDrop, hwnd) == Win32Ole.S_OK ? 1 : 0); }

    // ------------------------------------------------------------------ 窓

    boolean registerClass(long wndClass) {
        try {
            return (short) Win32.RegisterClassExW.invokeExact(wndClass) != 0;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    void unregisterClass(long name, long instance) { done("UnregisterClassW", call(Win32.UnregisterClassW, name, instance)); }

    long createWindow(long className, long title, int style, int width, int height, long instance) {
        try {
            return (long) Win32.CreateWindowExW.invokeExact(0, className, title, style, Win32.CW_USEDEFAULT, Win32.CW_USEDEFAULT,
                    width, height, 0L, 0L, instance, 0L);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 見えない 1 画素の窓（OS に元からある種類。作ったスレッドが消す）。GL のコンテキストを、見せる窓に触らずに作るため（BX-407C）。 */
    long createHiddenWindow() {
        try (Arena a = Arena.ofConfined()) {
            return createWindow(Win32.wide(a, "STATIC").address(), 0L, Win32.WS_POPUP, 1, 1, 0L);
        }
    }

    void destroyWindow(long hwnd) { done("DestroyWindow", call(Win32.DestroyWindow, hwnd)); }

    /** {@code hwnd} の窓がまだあるか。 */
    boolean isWindow(long hwnd) { return call(Win32.IsWindow, hwnd) != 0; }

    // ------------------------------------------------------------------ DC・GL のコンテキスト

    long getDC(long hwnd) { return get(Win32.GetDC, hwnd); }

    void releaseDC(long hwnd, long dc) { done("ReleaseDC", call(Win32.ReleaseDC, hwnd, dc)); }

    long createContext(long dc) { return get(Wgl.wglCreateContext, dc); }

    /** {@code wglCreateContextAttribsARB}（番地 {@code create}）で作るコンテキスト。 */
    long createContext(MemorySegment create, long dc, long attribs) {
        try {
            return (long) Wgl.bind(create, Wgl.CREATE_CONTEXT_ATTRIBS).invokeExact(dc, 0L, attribs);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    void deleteContext(long context) { done("wglDeleteContext", call(Wgl.wglDeleteContext, context)); }

    boolean makeCurrent(long dc, long context) { return call(Wgl.wglMakeCurrent, dc, context) != 0; }

    long currentContext() { return get(Wgl.wglGetCurrentContext); }

    long currentDC() { return get(Wgl.wglGetCurrentDC); }

    // ------------------------------------------------------------------ 利用者のカーソル

    /** カーソルの位置を {@code point} に書く。 */
    boolean cursorPosition(long point) { return call(Win32.GetCursorPos, point) != 0; }

    /** カーソルを {@code rect} の中に閉じ込める（0 なら放す）。画面がロックされている間は効かない（失敗として扱わない）。 */
    void clipCursor(long rect) { call(Win32.ClipCursor, rect); }

    void moveCursor(int x, int y) {
        try {
            int ok = (int) Win32.SetCursorPos.invokeExact(x, y); // 同上
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    // ------------------------------------------------------------------ クリップボード・渡すメモリ

    boolean openClipboard(long owner) { return call(Win32.OpenClipboard, owner) != 0; }

    void closeClipboard() {
        try {
            int ok = (int) Win32.CloseClipboard.invokeExact();
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    void emptyClipboard() {
        try {
            int ok = (int) Win32.EmptyClipboard.invokeExact();
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 渡せたら真（メモリ {@code global} は OS のものになる）。 */
    boolean setClipboardText(long global) {
        try {
            return (long) Win32.SetClipboardData.invokeExact(Win32.CF_UNICODETEXT, global) != 0L;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    long globalAlloc(long bytes) {
        try {
            return (long) Win32.GlobalAlloc.invokeExact(Win32.GMEM_MOVEABLE, bytes);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    long globalLock(long global) { return get(Win32.GlobalLock, global); }

    void globalUnlock(long global) { call(Win32.GlobalUnlock, global); } // 0 は「もう誰も止めていない」

    void globalFree(long global) { done("GlobalFree", get(Win32.GlobalFree, global) == 0L ? 1 : 0); }

    // ------------------------------------------------------------------

    private static void done(String name, int ok) {
        if (ok == 0) throw new IllegalStateException(name + " に失敗した");
    }

    private static int call(MethodHandle fn, long a) {
        try {
            return (int) fn.invokeExact(a);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    private static int call(MethodHandle fn, long a, long b) {
        try {
            return (int) fn.invokeExact(a, b);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    private static long get(MethodHandle fn) {
        try {
            return (long) fn.invokeExact();
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    private static long get(MethodHandle fn, long a) {
        try {
            return (long) fn.invokeExact(a);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }
}
