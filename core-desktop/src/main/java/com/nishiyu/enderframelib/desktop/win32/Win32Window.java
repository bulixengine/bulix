package com.nishiyu.enderframelib.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Win32 の窓 1 つ（FFM。計画書 §3.8 M6c ②）: 窓の手続きを upcall で受け、マウス・ホイール・キー・文字・大きさ・閉じる求めを
 * {@link Events} へ写し（座標は窓の中の画素、キーは {@link Win32Keys}）、画素を {@code SetDIBitsToDevice} で窓へ出す。
 * {@code WM_PAINT}・{@code WM_PRINTCLIENT} は最後に出した画素で描き直す（窓の移動・大きさの変更の間も {@link Events#resized} の中で描ける）。
 *
 * <p>作ったスレッドだけが触る（窓・メッセージ・upcall の面はそのスレッドのもの）。upcall の中の例外は JVM を落とすので、受けて
 * {@link #pollEvents()} が投げ直す。</p>
 */
public final class Win32Window implements AutoCloseable {
    /** 窓の出来事（窓のスレッドで呼ぶ）。 */
    public interface Events {
        default void mouseMoved(int x, int y) {}
        default void mouseLeft() {}
        /** {@code button} は GLFW の番号（0 左・1 右・2 中）。 */
        default void mouseButton(int button, boolean down) {}
        /** ホイール（上・左へ回すと正。1 ノッチが 1。GLFW と同じ向き）。 */
        default void wheel(double dx, double dy) {}
        /** キーの押下（押しっぱなしの繰り返しを含む）と解放。{@code key} は {@link com.nishiyu.enderframelib.common.Keys} の値。 */
        default void key(int key, int mods, boolean down) {}
        /** 文字（Unicode のコードポイント。制御文字は送らない）。 */
        default void character(int codePoint) {}
        /** 窓の中の大きさが変わった（最小化の 0 は送らない）。 */
        default void resized(int width, int height) {}
        /** 閉じるよう求められた（窓は {@link #close()} まで残る）。 */
        default void closeRequested() {}
    }

    /** 窓の手続きの形（upcall の的。この窓の {@link #windowProc} に結ぶ）。 */
    @FunctionalInterface
    private interface Procedure {
        long call(long hWnd, int message, long wParam, long lParam);
    }

    private final Arena arena = Arena.ofConfined();
    private final Events events;
    private final MemorySegment className;
    private final long instance;
    private final MemorySegment msg = arena.allocate(Win32.MSG_SIZE, 8);
    private final MemorySegment paint = arena.allocate(Win32.PAINTSTRUCT_SIZE, 8);
    private final MemorySegment rect = arena.allocate(Win32.RECT_SIZE, 8);
    private final MemorySegment bitmapInfo = arena.allocate(Win32.BITMAPINFO_SIZE, 8);
    private final MemorySegment track = arena.allocate(Win32.TRACKMOUSEEVENT_SIZE, 8);
    private MemorySegment bits = MemorySegment.NULL;
    private int[] lastPixels;
    private int lastW, lastH;
    private long hwnd;
    private boolean tracking;
    private int buttonsDown;
    private char highSurrogate;
    private boolean closeRequested;
    private Throwable failure;

    /** この OS で Win32 の窓を開けるか（64 ビットの Windows）。ネイティブを引かないので、どの OS でも呼べる。 */
    public static boolean available() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")
                && "64".equals(System.getProperty("sun.arch.data.model", "64"));
    }

    /** 窓の中が {@code width × height} 画素の窓を作る（{@code visible} なら見せる）。 */
    public Win32Window(String title, int width, int height, boolean resizable, boolean visible, Events events) {
        if (!available()) throw new UnsupportedOperationException("Win32 の窓は 64 ビットの Windows だけ");
        this.events = events;
        this.className = Win32.wide(arena, "EnderFrameWin32@" + Integer.toHexString(System.identityHashCode(this)));
        try {
            this.instance = (long) Win32.GetModuleHandleW.invokeExact(0L);
            Procedure procedure = this::windowProc;
            MethodHandle target = MethodHandles.lookup().findVirtual(Procedure.class, "call",
                    MethodType.methodType(long.class, long.class, int.class, long.class, long.class)).bindTo(procedure);
            MemorySegment proc = Linker.nativeLinker().upcallStub(target,
                    FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG), arena);
            MemorySegment wc = arena.allocate(Win32.WNDCLASSEXW_SIZE, 8);
            wc.set(JAVA_INT, 0, Win32.WNDCLASSEXW_SIZE);
            wc.set(JAVA_INT, 4, Win32.CS_HREDRAW | Win32.CS_VREDRAW | Win32.CS_OWNDC);
            wc.set(JAVA_LONG, 8, proc.address());
            wc.set(JAVA_LONG, 24, instance);
            wc.set(JAVA_LONG, 40, (long) Win32.LoadCursorW.invokeExact(0L, Win32.IDC_ARROW));
            wc.set(JAVA_LONG, 64, className.address());
            if ((short) Win32.RegisterClassExW.invokeExact(wc.address()) == 0) throw new IllegalStateException("窓の種類を登録できない");
            int style = resizable ? Win32.WS_OVERLAPPEDWINDOW : Win32.WS_FIXED;
            rect.set(JAVA_INT, 0, 0);
            rect.set(JAVA_INT, 4, 0);
            rect.set(JAVA_INT, 8, Math.max(1, width));
            rect.set(JAVA_INT, 12, Math.max(1, height));
            int ok = (int) Win32.AdjustWindowRectEx.invokeExact(rect.address(), style, 0, 0);
            int outerW = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0), outerH = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);
            hwnd = (long) Win32.CreateWindowExW.invokeExact(0, className.address(), Win32.wide(arena, title == null ? "EnderFrame" : title).address(),
                    style, Win32.CW_USEDEFAULT, Win32.CW_USEDEFAULT, ok != 0 ? outerW : width, ok != 0 ? outerH : height, 0L, 0L, instance, 0L);
            if (hwnd == 0L) throw new IllegalStateException("窓を作れない");
            if (visible) {
                int shown = (int) Win32.ShowWindow.invokeExact(hwnd, Win32.SW_SHOW);
            }
        } catch (Throwable t) {
            close();
            throw Win32.rethrow(t);
        }
        rethrowFailure();
    }

    /** 窓の番号（{@code HWND}）。 */
    public long handle() {
        return hwnd;
    }

    /** 窓の中の画素の大きさ（{@code out[0]} 幅・{@code out[1]} 高さ）。 */
    public void clientSize(int[] out) {
        try {
            int ok = (int) Win32.GetClientRect.invokeExact(hwnd, rect.address());
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        out[0] = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0);
        out[1] = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);
    }

    /** 閉じるよう求められたか。 */
    public boolean shouldClose() {
        return closeRequested;
    }

    /** 溜まったメッセージを全て配る（出来事はこの中で {@link Events} に届く）。 */
    public void pollEvents() {
        try {
            while ((int) Win32.PeekMessageW.invokeExact(msg.address(), 0L, 0, 0, Win32.PM_REMOVE) != 0) {
                int t = (int) Win32.TranslateMessage.invokeExact(msg.address());
                long r = (long) Win32.DispatchMessageW.invokeExact(msg.address());
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        rethrowFailure();
    }

    /** メッセージが来るか {@code timeoutMs} が過ぎるまで待つ（描くものが無い間に CPU を使わない）。 */
    public void waitEvents(int timeoutMs) {
        try {
            int r = (int) Win32.MsgWaitForMultipleObjects.invokeExact(0, 0L, 0, Math.max(0, timeoutMs), Win32.QS_ALLINPUT);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 窓へメッセージを積む（試験と、他の部品から窓のスレッドを起こすため）。 */
    public void post(int message, long wParam, long lParam) {
        try {
            int ok = (int) Win32.PostMessageW.invokeExact(hwnd, message, wParam, lParam);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /**
     * 事前乗算の ARGB の画素（{@code width × height}。行は上から）を窓の左上へ出す。不透明の背景で描いた画素を前提にする
     * （GDI は 32 ビットの画素のアルファを読まない）。窓の描き直しは最後に出した画素で行う。
     */
    public void present(int[] argb, int width, int height) {
        lastPixels = argb;
        lastW = width;
        lastH = height;
        try {
            long dc = (long) Win32.GetDC.invokeExact(hwnd);
            try {
                blit(dc);
            } finally {
                int r = (int) Win32.ReleaseDC.invokeExact(hwnd, dc);
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 最後に出した画素を {@code dc} へ描く。 */
    private void blit(long dc) throws Throwable {
        if (lastPixels == null || lastW <= 0 || lastH <= 0) return;
        long bytes = 4L * lastW * lastH;
        if (bits.byteSize() < bytes) bits = arena.allocate(bytes, 16);
        MemorySegment.copy(lastPixels, 0, bits, JAVA_INT, 0, lastW * lastH);
        Win32.topDownBitmapInfo(bitmapInfo, lastW, lastH);
        int lines = (int) Win32.SetDIBitsToDevice.invokeExact(dc, 0, 0, lastW, lastH, 0, 0, 0, lastH,
                bits.address(), bitmapInfo.address(), Win32.DIB_RGB_COLORS);
    }

    /** 窓の手続き（upcall）。 */
    private long windowProc(long hWnd, int message, long wParam, long lParam) {
        try {
            switch (message) {
                case Win32.WM_CLOSE -> {
                    closeRequested = true;
                    events.closeRequested();
                    return 0;
                }
                case Win32.WM_ERASEBKGND -> {
                    return 1; // 背景は画素で塗るので消さない（ちらつかない）
                }
                case Win32.WM_PAINT -> {
                    long dc = (long) Win32.BeginPaint.invokeExact(hWnd, paint.address());
                    try {
                        blit(dc);
                    } finally {
                        int r = (int) Win32.EndPaint.invokeExact(hWnd, paint.address());
                    }
                    return 0;
                }
                case Win32.WM_PRINTCLIENT -> {
                    blit(wParam);
                    return 0;
                }
                case Win32.WM_SIZE -> {
                    int w = (int) (lParam & 0xFFFF), h = (int) ((lParam >>> 16) & 0xFFFF);
                    if (w > 0 && h > 0) events.resized(w, h);
                    return 0;
                }
                case Win32.WM_MOUSEMOVE -> {
                    if (!tracking) {
                        track.set(JAVA_INT, 0, Win32.TRACKMOUSEEVENT_SIZE);
                        track.set(JAVA_INT, 4, Win32.TME_LEAVE);
                        track.set(JAVA_LONG, 8, hWnd);
                        tracking = (int) Win32.TrackMouseEvent.invokeExact(track.address()) != 0;
                    }
                    events.mouseMoved((short) (lParam & 0xFFFF), (short) ((lParam >>> 16) & 0xFFFF));
                    return 0;
                }
                case Win32.WM_MOUSELEAVE -> {
                    tracking = false;
                    events.mouseLeft();
                    return 0;
                }
                case Win32.WM_LBUTTONDOWN, Win32.WM_LBUTTONUP, Win32.WM_RBUTTONDOWN, Win32.WM_RBUTTONUP,
                     Win32.WM_MBUTTONDOWN, Win32.WM_MBUTTONUP -> {
                    boolean down = message == Win32.WM_LBUTTONDOWN || message == Win32.WM_RBUTTONDOWN || message == Win32.WM_MBUTTONDOWN;
                    int button = message <= Win32.WM_LBUTTONUP ? 0 : message <= Win32.WM_RBUTTONUP ? 1 : 2;
                    capture(hWnd, down);
                    events.mouseButton(button, down);
                    return 0;
                }
                case Win32.WM_MOUSEWHEEL -> {
                    events.wheel(0, (short) ((wParam >>> 16) & 0xFFFF) / 120.0);
                    return 0;
                }
                case Win32.WM_MOUSEHWHEEL -> {
                    events.wheel(-(short) ((wParam >>> 16) & 0xFFFF) / 120.0, 0); // 横は右へ傾けると正で届く
                    return 0;
                }
                case Win32.WM_KEYDOWN, Win32.WM_SYSKEYDOWN, Win32.WM_KEYUP, Win32.WM_SYSKEYUP -> {
                    int key = Win32Keys.toKey((int) wParam, ((lParam >>> 24) & 1) != 0);
                    if (key >= 0) events.key(key, Win32Keys.mods(), message == Win32.WM_KEYDOWN || message == Win32.WM_SYSKEYDOWN);
                    if (message == Win32.WM_SYSKEYDOWN || message == Win32.WM_SYSKEYUP) break; // Alt+F4 ほかは OS に任せる
                    return 0;
                }
                case Win32.WM_CHAR -> {
                    character((char) wParam);
                    return 0;
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            if (failure == null) failure = t;
        }
        try {
            return (long) Win32.DefWindowProcW.invokeExact(hWnd, message, wParam, lParam);
        } catch (Throwable t) {
            if (failure == null) failure = t;
            return 0;
        }
    }

    private void capture(long hWnd, boolean down) throws Throwable {
        if (down) {
            if (buttonsDown++ == 0) {
                long prev = (long) Win32.SetCapture.invokeExact(hWnd);
            }
        } else if (buttonsDown > 0 && --buttonsDown == 0) {
            int r = (int) Win32.ReleaseCapture.invokeExact();
        }
    }

    /** UTF-16 の単位を組んで送る（サロゲートの組は 2 つ目で 1 つのコードポイントにする）。 */
    private void character(char c) {
        if (Character.isHighSurrogate(c)) {
            highSurrogate = c;
            return;
        }
        int cp = c;
        if (Character.isLowSurrogate(c)) {
            if (highSurrogate == 0) return;
            cp = Character.toCodePoint(highSurrogate, c);
        }
        highSurrogate = 0;
        if (cp < 0x20 || cp == 0x7F) return; // 制御文字（Enter・Tab・Backspace はキーで届く）
        events.character(cp);
    }

    private void rethrowFailure() {
        Throwable t = failure;
        if (t == null) return;
        failure = null;
        throw Win32.rethrow(t);
    }

    @Override
    public void close() {
        try {
            if (hwnd != 0L) {
                long h = hwnd;
                hwnd = 0L;
                int r = (int) Win32.DestroyWindow.invokeExact(h);
            }
            int r = (int) Win32.UnregisterClassW.invokeExact(className.address(), instance);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        } finally {
            if (arena.scope().isAlive()) arena.close();
        }
    }
}
