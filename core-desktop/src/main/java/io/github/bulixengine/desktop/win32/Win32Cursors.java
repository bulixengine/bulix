package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.platform.window.CursorShape;

/**
 * Win32 の窓 1 つのポインタの形（計画書 §3.8 BX-259 ②）: CSS の {@code cursor}（{@link CursorShape}）を OS の標準の形（{@code IDC_*}）に
 * 写し、窓の中では {@code WM_SETCURSOR} でそれを出す（{@link #apply}）。OS に無い形（{@code grab}・{@code zoom-in} ほか）は近い形にする。
 * 標準の形は OS が共有して持つので消さない。窓のスレッドだけが触る。
 */
final class Win32Cursors {
    /** 形ごとの {@code IDC_*}（0 は形を出さない {@code none}）。 */
    static long resource(CursorShape shape) {
        return switch (shape) {
            case NONE -> 0L;
            case POINTER, GRAB, GRABBING -> 32649L;        // IDC_HAND
            case TEXT, VERTICAL_TEXT -> 32513L;            // IDC_IBEAM
            case WAIT -> 32514L;                           // IDC_WAIT
            case PROGRESS -> 32650L;                       // IDC_APPSTARTING
            case CROSSHAIR, CELL -> 32515L;                // IDC_CROSS
            case MOVE, ALL_SCROLL -> 32646L;               // IDC_SIZEALL
            case NOT_ALLOWED, NO_DROP -> 32648L;           // IDC_NO
            case HELP -> 32651L;                           // IDC_HELP
            case EW_RESIZE, COL_RESIZE -> 32644L;          // IDC_SIZEWE
            case NS_RESIZE, ROW_RESIZE -> 32645L;          // IDC_SIZENS
            case NWSE_RESIZE -> 32642L;                    // IDC_SIZENWSE
            case NESW_RESIZE -> 32643L;                    // IDC_SIZENESW
            default -> Win32.IDC_ARROW;                    // DEFAULT・CONTEXT_MENU・ALIAS・COPY・ZOOM_IN・ZOOM_OUT
        };
    }

    private final long[] loaded = new long[CursorShape.values().length];
    private CursorShape shape = CursorShape.DEFAULT;

    /** 形を {@code s} にする。ポインタが窓の中にあれば（{@code inside}）すぐ出す。 */
    void set(CursorShape s, boolean inside) {
        shape = s == null ? CursorShape.DEFAULT : s;
        if (inside) apply();
    }

    /** 今の形を出す（{@code WM_SETCURSOR} で窓の中に居るとき）。 */
    void apply() {
        try {
            long h = handle(shape);
            long prev = (long) Win32.SetCursor.invokeExact(h);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 形の OS のハンドル（読んだら覚える。{@code none} は 0）。 */
    long handle(CursorShape s) throws Throwable {
        long id = resource(s);
        if (id == 0L) return 0L;
        int i = s.ordinal();
        if (loaded[i] == 0L) loaded[i] = (long) Win32.LoadCursorW.invokeExact(0L, id);
        return loaded[i];
    }
}
