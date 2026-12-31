package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;

/**
 * Win32 の呼び出しの部品（FFM。計画書 §3.8 BX-259 ②）: 窓のホストが使う user32・gdi32・kernel32 の関数と、構造体の大きさと位置。
 * 64 ビットの Windows だけ（ハンドル・ポインタ・{@code WPARAM}・{@code LPARAM} は 64 ビットの整数で渡す。整数の引数と同じレジスタ）。
 * 関数の口は不変で、このクラスを初期化する（関数を引く）のは Windows の上だけ（{@link Win32Window#available()} で確かめてから。
 * 他の OS では初期化が落ちる）。定数はコンパイル時の値なので、どの OS でも初期化せずに読める。
 */
final class Win32 {
    private Win32() {}

    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup USER32 = SymbolLookup.libraryLookup("user32", Arena.global());
    private static final SymbolLookup GDI32 = SymbolLookup.libraryLookup("gdi32", Arena.global());
    private static final SymbolLookup KERNEL32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
    private static final SymbolLookup IMM32 = SymbolLookup.libraryLookup("imm32", Arena.global());

    static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor d) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), d);
    }

    static FunctionDescriptor j(MemoryLayout... args) { return FunctionDescriptor.of(JAVA_LONG, args); }
    static FunctionDescriptor i(MemoryLayout... args) { return FunctionDescriptor.of(JAVA_INT, args); }

    // ---- kernel32
    static final MethodHandle GetModuleHandleW = fn(KERNEL32, "GetModuleHandleW", j(JAVA_LONG));
    static final MethodHandle GlobalAlloc = fn(KERNEL32, "GlobalAlloc", j(JAVA_INT, JAVA_LONG));
    static final MethodHandle GlobalLock = fn(KERNEL32, "GlobalLock", j(JAVA_LONG));
    static final MethodHandle GlobalUnlock = fn(KERNEL32, "GlobalUnlock", i(JAVA_LONG));
    static final MethodHandle GlobalFree = fn(KERNEL32, "GlobalFree", j(JAVA_LONG));
    static final MethodHandle CreateEventW = fn(KERNEL32, "CreateEventW", j(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    static final MethodHandle SetEvent = fn(KERNEL32, "SetEvent", i(JAVA_LONG));
    static final MethodHandle CloseHandle = fn(KERNEL32, "CloseHandle", i(JAVA_LONG));

    // ---- user32: 窓
    static final MethodHandle RegisterClassExW = fn(USER32, "RegisterClassExW", FunctionDescriptor.of(JAVA_SHORT, JAVA_LONG));
    static final MethodHandle UnregisterClassW = fn(USER32, "UnregisterClassW", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle CreateWindowExW = fn(USER32, "CreateWindowExW", j(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT,
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle DestroyWindow = fn(USER32, "DestroyWindow", i(JAVA_LONG));
    static final MethodHandle IsWindow = fn(USER32, "IsWindow", i(JAVA_LONG));
    static final MethodHandle ShowWindow = fn(USER32, "ShowWindow", i(JAVA_LONG, JAVA_INT));
    static final MethodHandle DefWindowProcW = fn(USER32, "DefWindowProcW", j(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle AdjustWindowRectEx = fn(USER32, "AdjustWindowRectEx", i(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle GetClientRect = fn(USER32, "GetClientRect", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle LoadCursorW = fn(USER32, "LoadCursorW", j(JAVA_LONG, JAVA_LONG));
    static final MethodHandle SetCursor = fn(USER32, "SetCursor", j(JAVA_LONG));
    static final MethodHandle GetCursor = fn(USER32, "GetCursor", j());
    static final MethodHandle SetWindowPos = fn(USER32, "SetWindowPos", i(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle GetWindowRect = fn(USER32, "GetWindowRect", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle ScreenToClient = fn(USER32, "ScreenToClient", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle ClientToScreen = fn(USER32, "ClientToScreen", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle IsZoomed = fn(USER32, "IsZoomed", i(JAVA_LONG));
    static final MethodHandle IsIconic = fn(USER32, "IsIconic", i(JAVA_LONG));
    static final MethodHandle SendMessageW = fn(USER32, "SendMessageW", j(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));

    // ---- user32: DPI（Windows 10 1703 以降。JDK 25 の動く Windows には全てある）
    static final MethodHandle SetThreadDpiAwarenessContext = fn(USER32, "SetThreadDpiAwarenessContext", j(JAVA_LONG));
    static final MethodHandle GetDpiForWindow = fn(USER32, "GetDpiForWindow", i(JAVA_LONG));
    static final MethodHandle AdjustWindowRectExForDpi = fn(USER32, "AdjustWindowRectExForDpi", i(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle GetSystemMetricsForDpi = fn(USER32, "GetSystemMetricsForDpi", i(JAVA_INT, JAVA_INT));

    // ---- imm32: IME
    static final MethodHandle ImmGetContext = fn(IMM32, "ImmGetContext", j(JAVA_LONG));
    static final MethodHandle ImmReleaseContext = fn(IMM32, "ImmReleaseContext", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle ImmGetCompositionStringW = fn(IMM32, "ImmGetCompositionStringW", i(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT));
    static final MethodHandle ImmSetCompositionWindow = fn(IMM32, "ImmSetCompositionWindow", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle ImmSetCandidateWindow = fn(IMM32, "ImmSetCandidateWindow", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle ImmAssociateContextEx = fn(IMM32, "ImmAssociateContextEx", i(JAVA_LONG, JAVA_LONG, JAVA_INT));

    // ---- user32: メッセージ
    static final MethodHandle PeekMessageW = fn(USER32, "PeekMessageW", i(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle TranslateMessage = fn(USER32, "TranslateMessage", i(JAVA_LONG));
    static final MethodHandle DispatchMessageW = fn(USER32, "DispatchMessageW", j(JAVA_LONG));
    static final MethodHandle PostMessageW = fn(USER32, "PostMessageW", i(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle MsgWaitForMultipleObjects = fn(USER32, "MsgWaitForMultipleObjects", i(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle SetTimer = fn(USER32, "SetTimer", j(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG));
    static final MethodHandle KillTimer = fn(USER32, "KillTimer", i(JAVA_LONG, JAVA_LONG));

    // ---- user32: 入力
    static final MethodHandle TrackMouseEvent = fn(USER32, "TrackMouseEvent", i(JAVA_LONG));
    static final MethodHandle SetCapture = fn(USER32, "SetCapture", j(JAVA_LONG));
    static final MethodHandle ReleaseCapture = fn(USER32, "ReleaseCapture", i());
    static final MethodHandle GetForegroundWindow = fn(USER32, "GetForegroundWindow", j());
    static final MethodHandle GetCursorPos = fn(USER32, "GetCursorPos", i(JAVA_LONG));
    static final MethodHandle SetCursorPos = fn(USER32, "SetCursorPos", i(JAVA_INT, JAVA_INT));
    static final MethodHandle ClipCursor = fn(USER32, "ClipCursor", i(JAVA_LONG));
    static final MethodHandle GetKeyState = fn(USER32, "GetKeyState", FunctionDescriptor.of(JAVA_SHORT, JAVA_INT));
    static final MethodHandle MapVirtualKeyW = fn(USER32, "MapVirtualKeyW", i(JAVA_INT, JAVA_INT));

    // ---- user32: クリップボード
    static final MethodHandle OpenClipboard = fn(USER32, "OpenClipboard", i(JAVA_LONG));
    static final MethodHandle CloseClipboard = fn(USER32, "CloseClipboard", i());
    static final MethodHandle EmptyClipboard = fn(USER32, "EmptyClipboard", i());
    static final MethodHandle GetClipboardData = fn(USER32, "GetClipboardData", j(JAVA_INT));
    static final MethodHandle SetClipboardData = fn(USER32, "SetClipboardData", j(JAVA_INT, JAVA_LONG));

    // ---- user32・gdi32: 描く
    static final MethodHandle GetDC = fn(USER32, "GetDC", j(JAVA_LONG));
    static final MethodHandle ReleaseDC = fn(USER32, "ReleaseDC", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle BeginPaint = fn(USER32, "BeginPaint", j(JAVA_LONG, JAVA_LONG));
    static final MethodHandle EndPaint = fn(USER32, "EndPaint", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle SetDIBitsToDevice = fn(GDI32, "SetDIBitsToDevice", i(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT,
            JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    static final MethodHandle CreateCompatibleDC = fn(GDI32, "CreateCompatibleDC", j(JAVA_LONG));
    static final MethodHandle CreateDIBSection = fn(GDI32, "CreateDIBSection", j(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    static final MethodHandle SelectObject = fn(GDI32, "SelectObject", j(JAVA_LONG, JAVA_LONG));
    static final MethodHandle DeleteObject = fn(GDI32, "DeleteObject", i(JAVA_LONG));
    static final MethodHandle DeleteDC = fn(GDI32, "DeleteDC", i(JAVA_LONG));

    // ---- gdi32: GL の画素の形と表示（opengl32 を読み込んでから呼ぶ。Wgl）
    static final MethodHandle ChoosePixelFormat = fn(GDI32, "ChoosePixelFormat", i(JAVA_LONG, JAVA_LONG));
    static final MethodHandle SetPixelFormat = fn(GDI32, "SetPixelFormat", i(JAVA_LONG, JAVA_INT, JAVA_LONG));
    static final MethodHandle SwapBuffers = fn(GDI32, "SwapBuffers", i(JAVA_LONG));

    // ---- 窓のメッセージ
    static final int WM_DESTROY = 0x0002, WM_MOVE = 0x0003, WM_SIZE = 0x0005, WM_PAINT = 0x000F, WM_CLOSE = 0x0010, WM_ERASEBKGND = 0x0014;
    static final int WM_KEYDOWN = 0x0100, WM_KEYUP = 0x0101, WM_CHAR = 0x0102, WM_SYSKEYDOWN = 0x0104, WM_SYSKEYUP = 0x0105;
    static final int WM_MOUSEMOVE = 0x0200, WM_LBUTTONDOWN = 0x0201, WM_LBUTTONUP = 0x0202, WM_RBUTTONDOWN = 0x0204,
            WM_RBUTTONUP = 0x0205, WM_MBUTTONDOWN = 0x0207, WM_MBUTTONUP = 0x0208, WM_MOUSEWHEEL = 0x020A, WM_MOUSEHWHEEL = 0x020E;
    /** ポインタのメッセージの {@code wParam} の修飾キー。 */
    static final int MK_SHIFT = 0x0004, MK_CONTROL = 0x0008;
    static final int WM_MOUSELEAVE = 0x02A3, WM_PRINTCLIENT = 0x0318;
    static final int WM_NCLBUTTONDOWN = 0x00A1, WM_SYSCOMMAND = 0x0112, WM_TIMER = 0x0113;
    static final int WM_ACTIVATE = 0x0006, WM_NCMOUSEMOVE = 0x00A0, WM_NCLBUTTONUP = 0x00A2, WM_NCLBUTTONDBLCLK = 0x00A3,
            WM_NCMOUSELEAVE = 0x02A2;
    /** {@code WM_SIZE} の {@code wParam}。 */
    static final int SIZE_RESTORED = 0, SIZE_MINIMIZED = 1, SIZE_MAXIMIZED = 2;
    /** {@code WM_SYSCOMMAND} の {@code wParam}。 */
    static final int SC_MINIMIZE = 0xF020, SC_MAXIMIZE = 0xF030, SC_CLOSE = 0xF060, SC_RESTORE = 0xF120;
    static final int WM_ENTERMENULOOP = 0x0211, WM_EXITMENULOOP = 0x0212, WM_ENTERSIZEMOVE = 0x0231, WM_EXITSIZEMOVE = 0x0232;
    static final int SC_KEYMENU = 0xF100;
    static final int WM_SETCURSOR = 0x0020, WM_NCCALCSIZE = 0x0083, WM_NCHITTEST = 0x0084, WM_DPICHANGED = 0x02E0, WM_GETDPISCALEDSIZE = 0x02E4;
    static final int WM_IME_STARTCOMPOSITION = 0x010D, WM_IME_ENDCOMPOSITION = 0x010E, WM_IME_COMPOSITION = 0x010F, WM_IME_SETCONTEXT = 0x0281;
    /** {@code WM_NCHITTEST} の答え。 */
    static final int HTCLIENT = 1, HTCAPTION = 2, HTMAXBUTTON = 9, HTLEFT = 10, HTRIGHT = 11, HTTOP = 12, HTTOPLEFT = 13, HTTOPRIGHT = 14,
            HTBOTTOM = 15, HTBOTTOMLEFT = 16, HTBOTTOMRIGHT = 17;
    /** {@code DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2}。 */
    static final long DPI_PER_MONITOR_AWARE_V2 = -4L;
    static final int USER_DEFAULT_DPI = 96;
    static final int SM_CXSIZEFRAME = 32, SM_CYSIZEFRAME = 33, SM_CXPADDEDBORDER = 92;
    static final int SWP_NOSIZE = 0x1, SWP_NOMOVE = 0x2, SWP_NOZORDER = 0x4, SWP_NOACTIVATE = 0x10, SWP_FRAMECHANGED = 0x20;
    static final int GCS_COMPSTR = 0x8, GCS_CURSORPOS = 0x80, GCS_RESULTSTR = 0x800;
    static final long ISC_SHOWUICOMPOSITIONWINDOW = 0x80000000L;
    static final int IACE_DEFAULT = 0x10;
    static final int CFS_POINT = 0x2, CFS_FORCE_POSITION = 0x20, CFS_EXCLUDE = 0x80;
    static final int VK_ESCAPE = 0x1B;
    /** {@code SetTimer} の最短の間隔（ms。{@code USER_TIMER_MINIMUM}）。 */
    static final int USER_TIMER_MINIMUM = 10;
    static final int PRF_CLIENT = 0x4;

    // ---- 窓の形
    static final int WS_OVERLAPPEDWINDOW = 0x00CF0000, WS_FIXED = 0x00CA0000; // 枠のドラッグと最大化の無い窓（題・閉じる・最小化）
    /** 枠なしの窓は題と枠の形のまま {@code WS_POPUP} を足し、{@code WM_NCCALCSIZE} で全面を中にする（スナップ・最小化の動き・影は OS のまま）。 */
    static final int WS_POPUP = 0x80000000;
    static final int CW_USEDEFAULT = 0x80000000;
    static final int SW_HIDE = 0, SW_SHOW = 5;
    static final int PM_REMOVE = 1;
    static final int CS_HREDRAW = 2, CS_VREDRAW = 1, CS_OWNDC = 0x20;
    static final long IDC_ARROW = 32512;
    static final int TME_LEAVE = 2, TME_NONCLIENT = 0x10;
    static final int QS_ALLINPUT = 0x04FF;
    static final int CF_UNICODETEXT = 13;
    static final int GMEM_MOVEABLE = 2;
    static final int MAPVK_VK_TO_CHAR = 2;
    static final int DIB_RGB_COLORS = 0;

    // ---- 構造体（x64）
    /** {@code WNDCLASSEXW}: cbSize 0・style 4・lpfnWndProc 8・hInstance 24・hCursor 40・lpszClassName 64。 */
    static final int WNDCLASSEXW_SIZE = 80;
    /** {@code MSG}。 */
    static final int MSG_SIZE = 48;
    /** {@code PAINTSTRUCT}（hdc は先頭）。 */
    static final int PAINTSTRUCT_SIZE = 72;
    /** {@code RECT}（left・top・right・bottom）。 */
    static final int RECT_SIZE = 16;
    /** {@code BITMAPINFO}（{@code BITMAPINFOHEADER} 40 バイト＋色の表 1 つ）。 */
    static final int BITMAPINFO_SIZE = 44;
    /** {@code TRACKMOUSEEVENT}: cbSize 0・dwFlags 4・hwndTrack 8・dwHoverTime 16。 */
    static final int TRACKMOUSEEVENT_SIZE = 24;
    /** {@code COMPOSITIONFORM}: dwStyle 0・ptCurrentPos 4・rcArea 12。 */
    static final int COMPOSITIONFORM_SIZE = 28;
    /** {@code CANDIDATEFORM}: dwIndex 0・dwStyle 4・ptCurrentPos 8・rcArea 16。 */
    static final int CANDIDATEFORM_SIZE = 32;

    /** 0 で終わる UTF-16 の文字列を {@code arena} に置く。 */
    static MemorySegment wide(Arena arena, String s) {
        byte[] b = (s + "\0").getBytes(StandardCharsets.UTF_16LE);
        MemorySegment m = arena.allocate(b.length, 2);
        MemorySegment.copy(b, 0, m, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, b.length);
        return m;
    }

    /** 上から下へ並んだ 32 ビットの {@code BITMAPINFO}（ARGB の int の並びは B・G・R・A のバイトの並びで、そのまま読める）。 */
    static void topDownBitmapInfo(MemorySegment bmi, int width, int height) {
        bmi.fill((byte) 0);
        bmi.set(JAVA_INT, 0, 40);          // biSize
        bmi.set(JAVA_INT, 4, width);       // biWidth
        bmi.set(JAVA_INT, 8, -height);     // biHeight（負で上から下）
        bmi.set(JAVA_SHORT, 12, (short) 1); // biPlanes
        bmi.set(JAVA_SHORT, 14, (short) 32); // biBitCount
    }

    /** {@code MethodHandle} の呼び出しの検査例外を実行時の例外にする。 */
    static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }
}
