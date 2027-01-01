package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.desktop.FaultyArena;
import io.github.bulixengine.test_support.Faults;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * 失敗を注入できる Win32 の口（BX-389）: 数えてから実物の Win32 を呼ぶ。利用者のカーソルとクリップボードに触る呼び出しだけは、覚えるだけの偽物にする。
 */
final class FaultyWin32 extends Win32Handles {
    final Faults faults;
    /** 種類と実物の番号 → 数えるための番号。 */
    private final Map<String, Integer> ids = new HashMap<>();
    /** 偽のカーソルの位置と、閉じ込めているか。 */
    int cursorX = 11, cursorY = 22;
    boolean clipped, clipboardOpen;
    /** GL の無い機械のふり（コンテキストを作れない）。 */
    boolean noGl;
    /** 偽のクリップボードに渡ったメモリ（OS のもの）。 */
    long given;

    FaultyWin32(Faults faults) { this.faults = faults; }

    /** 番号を返す作る呼び出し（失敗は 0）。 */
    private long made(String kind, LongSupplier make) {
        if (faults.fails("作る " + kind)) return 0L;
        long handle = make.getAsLong();
        if (handle != 0L) ids.put(kind + handle, faults.made(kind));
        return handle;
    }

    private void gone(String kind, long handle, Runnable does) {
        faults.step("消す " + kind, false, () -> {
            does.run();
            faults.gone(kind, ids.getOrDefault(kind + handle, -1));
        });
    }

    private boolean on(String kind, BooleanSupplier make) { return made(kind, () -> make.getAsBoolean() ? 1L : 0L) != 0L; }

    @Override Arena arena() { return new FaultyArena(faults); }
    @Override Arena sharedArena() { return new FaultyArena(faults, true); }
    @Override boolean oleInitialize() { return on("OLE", super::oleInitialize); }
    @Override void oleUninitialize() { gone("OLE", 1, super::oleUninitialize); }
    @Override long createEvent() { return made("合図", super::createEvent); }
    @Override void closeHandle(long h) { gone("合図", h, () -> super.closeHandle(h)); }
    @Override boolean registerDragDrop(long hwnd, long target) { return made("受け手", () -> super.registerDragDrop(hwnd, target) ? hwnd : 0L) != 0L; }
    @Override void revokeDragDrop(long hwnd) { gone("受け手", hwnd, () -> super.revokeDragDrop(hwnd)); }

    private long lastClass;

    @Override
    boolean registerClass(long wc) {
        lastClass = MemorySegment.ofAddress(wc).reinterpret(72).get(java.lang.foreign.ValueLayout.JAVA_LONG, 64);
        return made("種類", () -> super.registerClass(wc) ? lastClass : 0L) != 0L;
    }

    @Override void unregisterClass(long name, long instance) { gone("種類", name, () -> super.unregisterClass(name, instance)); }

    @Override
    long createWindow(long className, long title, int style, int width, int height, long instance) {
        return made("窓", () -> super.createWindow(className, title, style, width, height, instance));
    }

    @Override void destroyWindow(long hwnd) { gone("窓", hwnd, () -> super.destroyWindow(hwnd)); }

    @Override
    long getDC(long hwnd) {
        if (faults.fails("getDC")) return 0L;
        long dc = super.getDC(hwnd);
        ids.merge("dc" + dc, 1, Integer::sum);
        return dc;
    }

    @Override
    void releaseDC(long hwnd, long dc) {
        faults.step("releaseDC", false, () -> {
            super.releaseDC(hwnd, dc);
            ids.merge("dc" + dc, -1, Integer::sum);
        });
    }

    /** 返していない DC の数。 */
    int heldDCs() { return ids.entrySet().stream().filter(e -> e.getKey().startsWith("dc")).mapToInt(Map.Entry::getValue).sum(); }

    @Override long createContext(long dc) { return made("コンテキスト", () -> noGl ? 0L : super.createContext(dc)); }
    @Override long createContext(MemorySegment create, long dc, long attribs) { return made("コンテキスト", () -> super.createContext(create, dc, attribs)); }

    @Override
    void deleteContext(long context) {
        if (super.currentContext() == context && !"makeCurrent".equals(faults.failed)) faults.misuse("現在のコンテキストを消した"); // 外せなかったときは OS が外す
        gone("コンテキスト", context, () -> super.deleteContext(context));
    }

    @Override
    boolean makeCurrent(long dc, long context) {
        if (faults.fails("makeCurrent")) return false;
        return super.makeCurrent(dc, context);
    }

    @Override boolean cursorPosition(long point) {
        if (faults.fails("cursorPosition")) return false;
        MemorySegment p = MemorySegment.ofAddress(point).reinterpret(8);
        p.set(java.lang.foreign.ValueLayout.JAVA_INT, 0, cursorX);
        p.set(java.lang.foreign.ValueLayout.JAVA_INT, 4, cursorY);
        return true;
    }

    @Override void clipCursor(long rect) { faults.step("clipCursor", false, () -> clipped = rect != 0L); }

    @Override
    void moveCursor(int x, int y) {
        faults.step("moveCursor", false, () -> {
            cursorX = x;
            cursorY = y;
        });
    }

    @Override boolean openClipboard(long owner) { return !faults.fails("openClipboard") && (clipboardOpen = true); }
    @Override void closeClipboard() { faults.step("closeClipboard", false, () -> clipboardOpen = false); }
    @Override void emptyClipboard() { faults.step("emptyClipboard"); }

    @Override
    boolean setClipboardText(long global) {
        if (faults.fails("setClipboardText")) return false;
        given = global;
        return true;
    }

    @Override long globalAlloc(long bytes) { return made("メモリ", () -> super.globalAlloc(bytes)); }
    @Override long globalLock(long global) { return faults.fails("globalLock") ? 0L : super.globalLock(global); }
    @Override void globalUnlock(long global) { faults.step("globalUnlock", false, () -> super.globalUnlock(global)); }
    @Override void globalFree(long global) { gone("メモリ", global, () -> super.globalFree(global)); }

    /** 偽の OS が、渡ったメモリを放す（呼び出しは数えない）。 */
    void osFreesGiven() {
        if (given == 0L) return;
        super.globalFree(given);
        faults.gone("メモリ", ids.get("メモリ" + given));
        given = 0L;
    }
}
