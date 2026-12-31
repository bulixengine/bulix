package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.platform.window.WindowEvents;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;

/**
 * Win32 の窓 1 つの IME（IMM32。計画書 §3.8 BX-259 ②）: 未確定の文字列は頁が欄の中に描くので、OS の未確定の窓は出さず
 * （{@code WM_IME_SETCONTEXT} で消す）、{@code WM_IME_*} を窓の口の {@link WindowEvents#compositionStart}・{@code Update}・{@code End}
 * へ写す。確定は {@code GCS_RESULTSTR} で受け、{@code WM_IME_COMPOSITION} を OS に渡さない（渡すと {@code WM_CHAR} で同じ文字が
 * もう一度届く）。文字を打てる欄にフォーカスが無い間は窓から IME を外し（{@link #area}）、ある間は候補の窓をキャレットの下へ出す。
 *
 * <p>窓のスレッドだけが触る。文字列の読み方は {@link Reader}（試験は OS の IME なしで差し替える）。</p>
 */
final class Win32Ime {
    /** IME の文字列の読み方（{@code ImmGetCompositionStringW}）。 */
    interface Reader {
        /** {@code index}（{@code GCS_COMPSTR}・{@code GCS_RESULTSTR}）の文字列（無ければ空）。 */
        String text(long hwnd, int index);

        /** 未確定の文字列の中のキャレットの位置（UTF-16 の単位）。 */
        int cursor(long hwnd);
    }

    /** OS の IME から読む。 */
    static final Reader IMM = new Reader() {
        @Override
        public String text(long hwnd, int index) {
            try (Arena a = Arena.ofConfined()) {
                long imc = (long) Win32.ImmGetContext.invokeExact(hwnd);
                if (imc == 0L) return "";
                try {
                    int bytes = (int) Win32.ImmGetCompositionStringW.invokeExact(imc, index, 0L, 0);
                    if (bytes <= 0) return "";
                    MemorySegment buf = a.allocate(bytes, 2);
                    int got = (int) Win32.ImmGetCompositionStringW.invokeExact(imc, index, buf.address(), bytes);
                    return got <= 0 ? "" : new String(buf.asSlice(0, got).toArray(java.lang.foreign.ValueLayout.JAVA_BYTE), StandardCharsets.UTF_16LE);
                } finally {
                    int r = (int) Win32.ImmReleaseContext.invokeExact(hwnd, imc);
                }
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
        }

        @Override
        public int cursor(long hwnd) {
            try {
                long imc = (long) Win32.ImmGetContext.invokeExact(hwnd);
                if (imc == 0L) return -1;
                try {
                    return (int) Win32.ImmGetCompositionStringW.invokeExact(imc, Win32.GCS_CURSORPOS, 0L, 0);
                } finally {
                    int r = (int) Win32.ImmReleaseContext.invokeExact(hwnd, imc);
                }
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
        }
    };

    private final WindowEvents events;
    private final MemorySegment compositionForm, candidateForm;
    private Reader reader = IMM;
    private boolean composing;
    /** 窓に IME を付けているか（初めは OS の既定で付いている）。 */
    private boolean attached = true;

    Win32Ime(WindowEvents events, Arena arena) {
        this.events = events;
        this.compositionForm = arena.allocate(Win32.COMPOSITIONFORM_SIZE, 8);
        this.candidateForm = arena.allocate(Win32.CANDIDATEFORM_SIZE, 8);
    }

    /** 文字列の読み方を差し替える（試験）。 */
    void reader(Reader r) {
        this.reader = r;
    }

    /** 未確定の入力の途中か（試験と診断用）。 */
    boolean composing() {
        return composing;
    }

    /** 窓に IME が付いているか（試験と診断用）。 */
    boolean attached() {
        return attached;
    }

    /** {@code WM_IME_SETCONTEXT}: OS の未確定の窓を出さない（頁が欄の中に描く）。候補の窓は出す。 */
    long setContext(long hwnd, long wParam, long lParam) throws Throwable {
        return (long) Win32.DefWindowProcW.invokeExact(hwnd, Win32.WM_IME_SETCONTEXT, wParam, lParam & ~Win32.ISC_SHOWUICOMPOSITIONWINDOW);
    }

    /** {@code WM_IME_STARTCOMPOSITION}（OS に渡さない: 渡すと OS の未確定の窓が出る）。 */
    void start() {
        if (composing) return;
        composing = true;
        events.compositionStart();
    }

    /** {@code WM_IME_COMPOSITION}: 確定があれば先に確定し、続く未確定の文字列があれば新しい入力として送る。 */
    void composition(long hwnd, long flags) {
        if ((flags & Win32.GCS_RESULTSTR) != 0) {
            String committed = reader.text(hwnd, Win32.GCS_RESULTSTR);
            if (!composing) events.compositionStart();
            composing = false;
            events.compositionEnd(committed);
        }
        if ((flags & Win32.GCS_COMPSTR) != 0) {
            String text = reader.text(hwnd, Win32.GCS_COMPSTR);
            if (text.isEmpty() && !composing) return; // 確定の後に空の未確定が続いた
            int cursor = (flags & Win32.GCS_CURSORPOS) != 0 ? reader.cursor(hwnd) : text.length();
            start();
            events.compositionUpdate(text, Math.max(0, Math.min(text.length(), cursor)));
        } else if ((flags & Win32.GCS_RESULTSTR) == 0 && composing) {
            events.compositionUpdate("", 0); // 未確定の文字列を消した（全て消すと IME は印の無い知らせを送る）
        }
    }

    /** {@code WM_IME_ENDCOMPOSITION}: 確定せずに終わった入力は取り消す。 */
    void end() {
        if (!composing) return;
        composing = false;
        events.compositionEnd("");
    }

    /**
     * 文字を打てる欄のキャレット {x, y, w, h}（窓の中の画素）。null なら窓から IME を外す（途中の入力は取り消す）。ある間は IME を付け、
     * 未確定の位置をキャレットに、候補の窓をキャレットを避けた下に置く。
     */
    void area(long hwnd, float[] caret) {
        try {
            if (caret == null) {
                if (!attached) return;
                end();
                attached = false;
                int r = (int) Win32.ImmAssociateContextEx.invokeExact(hwnd, 0L, 0); // 0: 窓の IME を外す
                return;
            }
            if (!attached) {
                attached = true;
                int r = (int) Win32.ImmAssociateContextEx.invokeExact(hwnd, 0L, Win32.IACE_DEFAULT);
            }
            int x = Math.round(caret[0]), y = Math.round(caret[1]);
            int right = Math.round(caret[0] + Math.max(1f, caret[2])), bottom = Math.round(caret[1] + caret[3]);
            long imc = (long) Win32.ImmGetContext.invokeExact(hwnd);
            if (imc == 0L) return;
            try {
                compositionForm.set(JAVA_INT, 0, Win32.CFS_FORCE_POSITION);
                compositionForm.set(JAVA_INT, 4, x);
                compositionForm.set(JAVA_INT, 8, y);
                int r = (int) Win32.ImmSetCompositionWindow.invokeExact(imc, compositionForm.address());
                candidateForm.set(JAVA_INT, 0, 0);
                candidateForm.set(JAVA_INT, 4, Win32.CFS_EXCLUDE);
                candidateForm.set(JAVA_INT, 8, x);
                candidateForm.set(JAVA_INT, 12, bottom);
                candidateForm.set(JAVA_INT, 16, x);
                candidateForm.set(JAVA_INT, 20, y);
                candidateForm.set(JAVA_INT, 24, right);
                candidateForm.set(JAVA_INT, 28, bottom);
                r = (int) Win32.ImmSetCandidateWindow.invokeExact(imc, candidateForm.address());
            } finally {
                int r = (int) Win32.ImmReleaseContext.invokeExact(hwnd, imc);
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }
}
