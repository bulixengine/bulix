package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.spi.window.WindowEvents;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Win32 の窓 1 つの枠（計画書 §3.8 BX-259 ②）: DPI（Per-Monitor DPI v2）と窓の外の大きさ、枠なしの窓（{@code WM_NCCALCSIZE} で全面を中に
 * する）、OS の当たり判定（{@code WM_NCHITTEST}。頁の {@code app-region: drag} を題の棒に、Java から示した最大化のボタンを {@code HTMAXBUTTON}
 * にし、枠なしは縁で大きさを変えさせる）を持つ。
 * 別の DPI の画面へ移ると、{@code WM_GETDPISCALEDSIZE} で窓の中の CSS px が変わらない大きさを答え、{@code WM_DPICHANGED} で OS の勧める
 * 矩形へ動かす。窓のスレッドだけが触る。
 */
final class Win32Frame {
    private final boolean decorated, resizable;
    private final WindowEvents events;
    private final MemorySegment rect, point;
    /** 窓のある画面の DPI（96 で等倍）。 */
    private int dpi = Win32.USER_DEFAULT_DPI;

    Win32Frame(boolean decorated, boolean resizable, WindowEvents events, Arena arena) {
        this.decorated = decorated;
        this.resizable = resizable;
        this.events = events;
        this.rect = arena.allocate(Win32.RECT_SIZE, 8);
        this.point = arena.allocate(8, 4);
    }

    /** 窓の形（枠なしは題と枠の形のまま {@code WS_POPUP} を足す。スナップ・最小化の動き・影は OS のまま）。 */
    int style() {
        return (resizable ? Win32.WS_OVERLAPPEDWINDOW : Win32.WS_FIXED) | (decorated ? 0 : Win32.WS_POPUP);
    }

    /** 1 CSS px が何画素か。 */
    float scale() {
        return dpi / (float) Win32.USER_DEFAULT_DPI;
    }

    /**
     * 作ったばかりの窓 {@code hwnd} の DPI を読み、窓の中が {@code cssW × cssH} CSS px になる大きさにする（このスレッドは窓を作る前に
     * {@link #awareThread()} を呼んでおく）。
     */
    void fit(long hwnd, int cssW, int cssH) throws Throwable {
        int d = (int) Win32.GetDpiForWindow.invokeExact(hwnd);
        dpi = d > 0 ? d : Win32.USER_DEFAULT_DPI;
        int[] outer = new int[2];
        outerSize(Math.max(1, Math.round(cssW * scale())), Math.max(1, Math.round(cssH * scale())), dpi, outer);
        int ok = (int) Win32.SetWindowPos.invokeExact(hwnd, 0L, 0, 0, outer[0], outer[1],
                Win32.SWP_NOMOVE | Win32.SWP_NOZORDER | Win32.SWP_NOACTIVATE | Win32.SWP_FRAMECHANGED);
    }

    /** このスレッドが作る窓を Per-Monitor DPI v2 にする（スレッドの設定。プロセスの設定は変えない。古い Windows では等倍のまま）。 */
    static void awareThread() {
        try {
            long previous = (long) Win32.SetThreadDpiAwarenessContext.invokeExact(Win32.DPI_PER_MONITOR_AWARE_V2);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 窓の中が {@code clientW × clientH} 画素になる、DPI {@code d} での窓の外の大きさ（枠なしは同じ大きさ）。 */
    private void outerSize(int clientW, int clientH, int d, int[] out) throws Throwable {
        out[0] = clientW;
        out[1] = clientH;
        if (!decorated) return;
        rect.set(JAVA_INT, 0, 0);
        rect.set(JAVA_INT, 4, 0);
        rect.set(JAVA_INT, 8, clientW);
        rect.set(JAVA_INT, 12, clientH);
        int style = resizable ? Win32.WS_OVERLAPPEDWINDOW : Win32.WS_FIXED;
        if ((int) Win32.AdjustWindowRectExForDpi.invokeExact(rect.address(), style, 0, 0, d) == 0) return;
        out[0] = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0);
        out[1] = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);
    }

    /** 大きさを変える縁の太さ（画素）。 */
    private int resizeBorder() throws Throwable {
        return (int) Win32.GetSystemMetricsForDpi.invokeExact(Win32.SM_CXSIZEFRAME, dpi)
                + (int) Win32.GetSystemMetricsForDpi.invokeExact(Win32.SM_CXPADDEDBORDER, dpi);
    }

    /** {@code WM_NCCALCSIZE}。OS に任せるなら -1（枠つき・{@code wParam} が 0）。 */
    long calcSize(long hwnd, long wParam, long lParam) throws Throwable {
        if (decorated || wParam == 0) return -1;
        if ((int) Win32.IsZoomed.invokeExact(hwnd) != 0) { // 最大化した窓は縁の分だけ画面の外へはみ出すので、中をその分狭める
            MemorySegment r = MemorySegment.ofAddress(lParam).reinterpret(Win32.RECT_SIZE);
            int b = resizeBorder();
            r.set(JAVA_INT, 0, r.get(JAVA_INT, 0) + b);
            r.set(JAVA_INT, 4, r.get(JAVA_INT, 4) + b);
            r.set(JAVA_INT, 8, r.get(JAVA_INT, 8) - b);
            r.set(JAVA_INT, 12, r.get(JAVA_INT, 12) - b);
        }
        return 0; // 枠なし: 窓の全面を中にする
    }

    /**
     * {@code WM_NCHITTEST}: OS の枠と題の棒は OS の答えのまま、窓の中は頁の {@code app-region: drag} を題の棒、最大化のボタン
     * （{@link WindowRegion#MAXIMIZE_BUTTON}。大きさを変えられる窓だけ）を {@code HTMAXBUTTON}（Windows 11 のスナップの配置）として
     * 答える。枠なしの大きさを変えられる窓は、最大化していなければ縁で大きさを変えさせる。{@code client} は窓の中の大きさ（画素）。
     */
    long hitTest(long hwnd, int message, long wParam, long lParam, int[] client) throws Throwable {
        if (decorated) {
            long def = (long) Win32.DefWindowProcW.invokeExact(hwnd, message, wParam, lParam);
            if (def != Win32.HTCLIENT) return def;
        }
        int[] p = new int[2];
        screenToClient(hwnd, lParam, p);
        int x = p[0], y = p[1];
        if (!decorated && resizable && (int) Win32.IsZoomed.invokeExact(hwnd) == 0) {
            int b = resizeBorder();
            boolean left = x < b, right = x >= client[0] - b, top = y < b, bottom = y >= client[1] - b;
            if (top) return left ? Win32.HTTOPLEFT : right ? Win32.HTTOPRIGHT : Win32.HTTOP;
            if (bottom) return left ? Win32.HTBOTTOMLEFT : right ? Win32.HTBOTTOMRIGHT : Win32.HTBOTTOM;
            if (left) return Win32.HTLEFT;
            if (right) return Win32.HTRIGHT;
        }
        return switch (events.regionAt(x, y)) {
            case CAPTION -> Win32.HTCAPTION;
            case MAXIMIZE_BUTTON -> resizable ? Win32.HTMAXBUTTON : Win32.HTCLIENT;
            case CLIENT -> Win32.HTCLIENT;
        };
    }

    /** 画面の点（{@code lParam} の詰めた x・y）を窓の中の画素にして {@code out} へ書く。 */
    void screenToClient(long hwnd, long lParam, int[] out) throws Throwable {
        point.set(JAVA_INT, 0, (short) (lParam & 0xFFFF));
        point.set(JAVA_INT, 4, (short) ((lParam >>> 16) & 0xFFFF));
        int ok = (int) Win32.ScreenToClient.invokeExact(hwnd, point.address());
        out[0] = point.get(JAVA_INT, 0);
        out[1] = point.get(JAVA_INT, 4);
    }

    /** 大きさを変えられる窓か（できない窓は最大化しない）。 */
    boolean resizable() {
        return resizable;
    }

    /**
     * {@code WM_GETDPISCALEDSIZE}: DPI {@code to} の画面での窓の外の大きさを {@code lParam} の {@code SIZE} に書く（窓の中の CSS px が
     * 変わらない大きさ。OS の勧めは枠も同じ比で拡げる）。{@code client} は今の窓の中の大きさ（画素）。
     */
    long scaledSize(int to, long lParam, int[] client) throws Throwable {
        int[] size = new int[2];
        outerSize(Math.max(1, Math.round(client[0] * (float) to / dpi)), Math.max(1, Math.round(client[1] * (float) to / dpi)), to, size);
        MemorySegment out = MemorySegment.ofAddress(lParam).reinterpret(8);
        out.set(JAVA_INT, 0, size[0]);
        out.set(JAVA_INT, 4, size[1]);
        return 1;
    }

    /**
     * {@code WM_DPICHANGED}: 新しい DPI にし、OS の勧める矩形（{@code lParam}）へ動かして倍率の変化を知らせる。動かす中で新しい倍率の
     * 大きさの出来事（{@code WM_SIZE}）が届き、受け手はそこで倍率も読んで描き直す。
     */
    void dpiChanged(long hwnd, long wParam, long lParam) throws Throwable {
        dpi = (int) (wParam & 0xFFFF);
        MemorySegment r = MemorySegment.ofAddress(lParam).reinterpret(Win32.RECT_SIZE);
        int left = r.get(JAVA_INT, 0), top = r.get(JAVA_INT, 4);
        int ok = (int) Win32.SetWindowPos.invokeExact(hwnd, 0L, left, top, r.get(JAVA_INT, 8) - left, r.get(JAVA_INT, 12) - top,
                Win32.SWP_NOZORDER | Win32.SWP_NOACTIVATE);
        events.scaleChanged(scale());
    }
}
