package com.nishiyu.enderframelib.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import com.nishiyu.enderframelib.common.CursorShape;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.WindowApp;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.common.WindowedView;
import com.nishiyu.enderframelib.core.kernel.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓の M6c ② を確かめる: Per-Monitor DPI v2（別の DPI の画面へ移したときの大きさと倍率。{@code WM_DPICHANGED} を窓へ送って
 * 真似る）、{@code WM_NCHITTEST} の答え（頁の {@code app-region}・枠なしの縁）、枠なしの窓の全面が中であること、ポインタの形
 * （{@code WM_SETCURSOR}）、IME のメッセージの写し（文字列の読み方を差し替えて OS の IME なしで）と窓から IME を外すこと。見えない窓で行う。
 */
class Win32WindowChromeTest {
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

    static int dpiOf(Win32Window w) {
        try {
            return (int) Win32.GetDpiForWindow.invokeExact(w.handle());
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 窓の外側の矩形 {left, top, right, bottom}（画面の画素）。 */
    private static int[] windowRect(Win32Window w) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment r = a.allocate(Win32.RECT_SIZE, 8);
            int ok = (int) Win32.GetWindowRect.invokeExact(w.handle(), r.address());
            return new int[] {r.get(JAVA_INT, 0), r.get(JAVA_INT, 4), r.get(JAVA_INT, 8), r.get(JAVA_INT, 12)};
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    private Win32Window open(WindowSpec spec, WindowEvents events) {
        return system.open(spec.visible(false).render(WindowSpec.Render.SOFTWARE), events);
    }

    /** 届いた出来事を文字にして並べる。 */
    private static class Recorder implements WindowEvents {
        final List<String> log = new ArrayList<>();
        @Override public void character(int cp) { log.add("char " + Integer.toHexString(cp)); }
        @Override public void scaleChanged(float s) { log.add("scale " + s); }
        @Override public void compositionStart() { log.add("start"); }
        @Override public void compositionUpdate(String text, int cursor) { log.add("update " + text + " " + cursor); }
        @Override public void compositionEnd(String committed) { log.add("end " + committed); }
    }

    @Test
    void movingToAnotherDpiFollowsTheSuggestedRectAndReportsTheScale() throws Throwable {
        Recorder r = new Recorder();
        try (Win32Window w = open(WindowSpec.of("dpi", 200, 100), r); Arena a = Arena.ofConfined()) {
            int from = dpiOf(w), to = from * 3 / 2;
            int[] before = windowRect(w);
            MemorySegment size = a.allocate(8, 4);
            assertEquals(1L, w.send(Win32.WM_GETDPISCALEDSIZE, to, size.address()), "窓の大きさを自分で答える");
            int outerW = size.get(JAVA_INT, 0), outerH = size.get(JAVA_INT, 4);
            MemorySegment expect = a.allocate(Win32.RECT_SIZE, 8);
            expect.set(JAVA_INT, 8, Math.round(w.pixelWidth() * 1.5f));
            expect.set(JAVA_INT, 12, Math.round(w.pixelHeight() * 1.5f));
            int ok = (int) Win32.AdjustWindowRectExForDpi.invokeExact(expect.address(), Win32.WS_OVERLAPPEDWINDOW, 0, 0, to);
            assertEquals(expect.get(JAVA_INT, 8) - expect.get(JAVA_INT, 0), outerW, "窓の中を 1.5 倍にし、新しい DPI の枠を足した外の大きさ");
            assertEquals(expect.get(JAVA_INT, 12) - expect.get(JAVA_INT, 4), outerH);

            MemorySegment rect = a.allocate(Win32.RECT_SIZE, 8);
            rect.set(JAVA_INT, 0, before[0]);
            rect.set(JAVA_INT, 4, before[1]);
            rect.set(JAVA_INT, 8, before[0] + outerW);
            rect.set(JAVA_INT, 12, before[1] + outerH);
            w.send(Win32.WM_DPICHANGED, ((long) to << 16) | to, rect.address());
            assertEquals(to / 96f, w.contentScale(), "倍率は新しい DPI ÷ 96");
            assertEquals(List.of("scale " + (to / 96f)), r.log, "倍率の変化を知らせる");
            assertArrayEquals(new int[] {before[0], before[1], before[0] + outerW, before[1] + outerH}, windowRect(w), "OS の勧める矩形へ動かす");
        }
    }

    @Test
    void framelessWindowsAreAllClientAndResizeFromTheirEdges() {
        WindowEvents dragLeftHalf = new WindowEvents() {
            @Override public boolean dragRegionAt(double x, double y) { return y < 30; }
        };
        try (Win32Window w = open(WindowSpec.of("frameless", 200, 120).decorated(false), dragLeftHalf)) {
            int[] r = windowRect(w);
            assertEquals(r[2] - r[0], w.pixelWidth(), "枠なしの窓は全面が中");
            assertEquals(r[3] - r[1], w.pixelHeight());
            int wpx = w.pixelWidth(), hpx = w.pixelHeight();
            assertEquals(Win32.HTTOPLEFT, hit(w, 1, 1), "縁は大きさを変える所");
            assertEquals(Win32.HTTOP, hit(w, wpx / 2, 1));
            assertEquals(Win32.HTRIGHT, hit(w, wpx - 1, hpx / 2));
            assertEquals(Win32.HTBOTTOMRIGHT, hit(w, wpx - 1, hpx - 1));
            assertEquals(Win32.HTCAPTION, hit(w, wpx / 2, 20), "頁の app-region: drag は題の棒");
            assertEquals(Win32.HTCLIENT, hit(w, wpx / 2, 60), "ほかは頁の中");
        }
        try (Win32Window w = open(WindowSpec.of("fixed", 200, 120).decorated(false).resizable(false), dragLeftHalf)) {
            assertEquals(Win32.HTCAPTION, hit(w, 1, 1), "大きさを変えられない窓に縁は無い");
            assertEquals(Win32.HTCLIENT, hit(w, 1, 60));
        }
    }

    @Test
    void decoratedWindowsKeepTheOsFrameAndAddThePageDragRegions() {
        WindowEvents dragLeft = new WindowEvents() {
            @Override public boolean dragRegionAt(double x, double y) { return x < 50; }
        };
        try (Win32Window w = open(WindowSpec.of("framed", 200, 120), dragLeft)) {
            assertEquals(Win32.HTCAPTION, hit(w, 10, 10), "頁の app-region: drag は題の棒");
            assertEquals(Win32.HTCLIENT, hit(w, 100, 10));
            assertNotEquals(Win32.HTCLIENT, hit(w, 100, -5), "OS の枠と題の棒は OS の答えのまま");
        }
    }

    /** 窓の中の点（画素）で {@code WM_NCHITTEST} を送った答え。 */
    private static long hit(Win32Window w, int x, int y) {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment p = a.allocate(8, 4);
            p.set(JAVA_INT, 0, x);
            p.set(JAVA_INT, 4, y);
            int ok = (int) Win32.ClientToScreen.invokeExact(w.handle(), p.address());
            return w.send(Win32.WM_NCHITTEST, 0, Win32Capture.point(p.get(JAVA_INT, 0), p.get(JAVA_INT, 4)));
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 窓の中にポインタがあるときの {@code WM_SETCURSOR} を送り、出た形のハンドル。 */
    private static long cursorAfterSetCursor(Win32Window w) throws Throwable {
        assertEquals(1L, w.send(Win32.WM_SETCURSOR, w.handle(), Win32.HTCLIENT | ((long) Win32.WM_MOUSEMOVE << 16)), "窓の中は自分で出す");
        return (long) Win32.GetCursor.invokeExact();
    }

    private static long systemCursor(long id) throws Throwable {
        return (long) Win32.LoadCursorW.invokeExact(0L, id);
    }

    @Test
    void theCursorShapeIsSetInsideTheClientArea() throws Throwable {
        try (Win32Window w = open(WindowSpec.of("cursor", 100, 60), new WindowEvents() {})) {
            w.cursor(CursorShape.POINTER);
            assertEquals(systemCursor(32649L), cursorAfterSetCursor(w), "cursor: pointer は手の形");
            w.cursor(CursorShape.EW_RESIZE);
            assertEquals(systemCursor(32644L), cursorAfterSetCursor(w), "ew-resize は左右の矢印");
            w.cursor(CursorShape.DEFAULT);
            assertEquals(systemCursor(Win32.IDC_ARROW), cursorAfterSetCursor(w));
        }
        Win32Cursors cursors = new Win32Cursors();
        for (CursorShape s : CursorShape.values()) {
            if (s == CursorShape.NONE) assertEquals(0L, cursors.handle(s), "none は形を出さない");
            else assertNotEquals(0L, cursors.handle(s), "どの形も OS の標準の形に写す: " + s);
        }
    }

    /** 試験の IME の文字列（OS の IME なしで {@code WM_IME_COMPOSITION} を写す）。 */
    private static final class FakeImm implements Win32Ime.Reader {
        String composition = "", result = "";
        int cursor;
        @Override public String text(long hwnd, int index) { return index == Win32.GCS_RESULTSTR ? result : composition; }
        @Override public int cursor(long hwnd) { return cursor; }
    }

    @Test
    void imeMessagesBecomeCompositionEventsWithoutDuplicateCharacters() {
        Recorder r = new Recorder();
        FakeImm imm = new FakeImm();
        try (Win32Window w = open(WindowSpec.of("ime", 100, 60), r)) {
            w.ime().reader(imm);
            system.pollEvents();
            r.log.clear();
            w.send(Win32.WM_IME_STARTCOMPOSITION, 0, 0);
            imm.composition = "にほ";
            imm.cursor = 1;
            assertEquals(0L, w.send(Win32.WM_IME_COMPOSITION, 0, Win32.GCS_COMPSTR | Win32.GCS_CURSORPOS));
            imm.result = "日本";
            imm.composition = "";
            assertEquals(0L, w.send(Win32.WM_IME_COMPOSITION, 0, Win32.GCS_RESULTSTR), "確定は OS に渡さない（WM_CHAR が重ならない）");
            w.send(Win32.WM_IME_ENDCOMPOSITION, 0, 0);
            // 確定と次の未確定が 1 つの知らせで届く
            w.send(Win32.WM_IME_STARTCOMPOSITION, 0, 0);
            imm.result = "語";
            imm.composition = "x";
            w.send(Win32.WM_IME_COMPOSITION, 0, Win32.GCS_RESULTSTR | Win32.GCS_COMPSTR);
            imm.composition = "";
            w.send(Win32.WM_IME_COMPOSITION, 0, 0); // 未確定を全て消した
            w.send(Win32.WM_IME_ENDCOMPOSITION, 0, 0); // 確定せずに終わった
            system.pollEvents();
            assertEquals(List.of("start", "update にほ 1", "end 日本", "start", "end 語", "start", "update x 1", "update  0", "end "),
                    r.log, "WM_IME_* は入力の始まり・未確定・確定（取り消しは空）になり、文字の出来事は重ならない");
        }
    }

    @Test
    void theImeIsDetachedWhileNoTextFieldIsFocused() throws Throwable {
        try (Win32Window w = open(WindowSpec.of("ime", 100, 60), new WindowEvents() {})) {
            assertTrue(w.ime().attached());
            w.textInputRect(null);
            assertFalse(w.ime().attached(), "打てる欄が無ければ窓から IME を外す");
            long imc = (long) Win32.ImmGetContext.invokeExact(w.handle());
            assertEquals(0L, imc, "外した窓には IME の文脈が無い");
            w.textInputRect(new float[] {10, 20, 1, 16});
            assertTrue(w.ime().attached(), "欄にフォーカスが来たら付け直す");
            imc = (long) Win32.ImmGetContext.invokeExact(w.handle());
            try {
                assertNotEquals(0L, imc, "付け直した窓には既定の IME の文脈がある");
            } finally {
                if (imc != 0L) {
                    int released = (int) Win32.ImmReleaseContext.invokeExact(w.handle(), imc);
                }
            }
        }
    }

    private static final String TITLE_BAR = "<html><body style='margin:0;background:#fff'>"
            + "<header style='position:absolute;left:0;top:0;width:160px;height:30px;app-region:drag;background:#333'>"
            + "<button style='position:absolute;left:120px;top:0;width:40px;height:30px;app-region:no-drag;cursor:pointer'>x</button>"
            + "</header></body></html>";

    @Test
    void thePageTitleBarDragsTheWindowAndItsButtonsStayClickable() throws Throwable {
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowSpec spec = WindowSpec.of("title", 160, 100).visible(false).decorated(false).resizable(false)
                    .render(WindowSpec.Render.SOFTWARE);
            WindowedView win = app.open(spec, new StandaloneHost(TITLE_BAR, 160, 100), null);
            app.step();
            Win32Window w = (Win32Window) win.window();
            float s = w.contentScale();
            assertEquals(Win32.HTCAPTION, hit(w, Math.round(40 * s), Math.round(15 * s)), "頁の題の棒を掴むと窓が動く");
            assertEquals(Win32.HTCLIENT, hit(w, Math.round(140 * s), Math.round(15 * s)), "no-drag のボタンは押せる");
            assertEquals(Win32.HTCLIENT, hit(w, Math.round(40 * s), Math.round(60 * s)));

            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(Math.round(140 * s), Math.round(15 * s)));
            app.system().pollEvents();
            assertEquals(systemCursor(32649L), cursorAfterSetCursor(w), "ボタンの cursor: pointer が窓の形になる");
        }
    }
}
