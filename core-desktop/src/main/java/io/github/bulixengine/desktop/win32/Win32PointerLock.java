package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.WindowEvents;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Win32 の窓のポインタの捕捉（機能拡張の P6c。{@code PlatformWindow#pointerLock}）: カーソルを窓の中に閉じ込め、動くたびに窓の中央へ戻して、中央からの
 * ずれを相対の移動として送る（OS の加速の掛かった量。ブラウザの既定と同じ）。放すとカーソルを捕捉の前の所へ戻す。窓のスレッドだけが
 * 触る。
 */
final class Win32PointerLock {
    private final Win32Handles handles;
    private final MemorySegment point, clip;
    private boolean on;
    /** 捕捉する前のカーソル（画面の座標）と、窓の中央（窓の中の座標と画面の座標）。 */
    private int homeX, homeY, centerX, centerY, screenX, screenY;

    Win32PointerLock(Win32Handles handles, Arena arena) {
        this.handles = handles;
        this.point = arena.allocate(8, 4);
        this.clip = arena.allocate(Win32.RECT_SIZE, 8);
    }

    boolean on() { return on; }

    /** 窓 {@code hwnd}（中の大きさ {@code size}）で捕捉を始める・放す。捕捉しているか。 */
    boolean set(long hwnd, int[] size, boolean next) {
        if (next == on) return on;
        if (!next) {
            release().close();
            return false;
        }
        if (!handles.cursorPosition(point.address())) return false;
        homeX = point.get(JAVA_INT, 0);
        homeY = point.get(JAVA_INT, 4);
        on = true;
        try {
            confine(hwnd, size);
        } catch (Throwable t) { // 途中で失敗したら、カーソルを閉じ込めたままにしない
            release().closeAfter(t);
            throw Win32.rethrow(t);
        }
        return true;
    }

    /** 捕捉をやめる手順（放してから元の所へ戻す。片方が投げても、もう片方は行う）。 */
    private OwnedResources release() {
        on = false;
        OwnedResources steps = new OwnedResources();
        steps.own(() -> handles.moveCursor(homeX, homeY));
        steps.own(() -> handles.clipCursor(0L));
        return steps;
    }

    /** 捕捉の間、窓が動いた・大きさが変わった: 閉じ込める所と中央を求め直す。 */
    void confine(long hwnd, int[] size) throws Throwable {
        if (!on) return;
        point.set(JAVA_INT, 0, 0);
        point.set(JAVA_INT, 4, 0);
        int a = (int) Win32.ClientToScreen.invokeExact(hwnd, point.address());
        int x = point.get(JAVA_INT, 0), y = point.get(JAVA_INT, 4);
        centerX = size[0] / 2;
        centerY = size[1] / 2;
        screenX = x + centerX;
        screenY = y + centerY;
        clip.set(JAVA_INT, 0, x);
        clip.set(JAVA_INT, 4, y);
        clip.set(JAVA_INT, 8, x + size[0]);
        clip.set(JAVA_INT, 12, y + size[1]);
        handles.clipCursor(clip.address());
        handles.moveCursor(screenX, screenY);
    }

    /** カーソルが窓の中の {@code (x, y)} へ動いた。捕捉していれば中央からのずれを送って中央へ戻し、真。 */
    boolean moved(int x, int y, int mods, WindowEvents events) {
        if (!on) return false;
        int dx = x - centerX, dy = y - centerY;
        if (dx == 0 && dy == 0) return true; // 中央へ戻した知らせ
        handles.moveCursor(screenX, screenY);
        events.mouseMovedBy(dx, dy, mods);
        return true;
    }
}
