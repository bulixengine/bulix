package io.github.bulixengine.desktop.wayland.keyboard;
import io.github.bulixengine.platform.window.KeyCodes;


/**
 * Wayland のキー（Linux の evdev の番号。{@code wl_keyboard.key}）→ エンジンのキー（{@link Keys}。GLFW と同じ番号）の表
 * （計画書 §3.8 BX-258）。物理の位置で写す（配列に依る文字は xkb の {@link Xkb} が出す）。表は GLFW の Wayland の窓と同じ対応。
 */
public final class WaylandKeys {
    private WaylandKeys() {}

    private static final int[] TABLE = new int[256];

    static {
        java.util.Arrays.fill(TABLE, -1);
        int[][] pairs = {
                {1, KeyCodes.ESCAPE}, {14, KeyCodes.BACKSPACE}, {15, KeyCodes.TAB}, {28, KeyCodes.ENTER}, {57, KeyCodes.SPACE},
                {12, 45 /* - */}, {13, 61 /* = */}, {26, 91 /* [ */}, {27, 93 /* ] */}, {39, 59 /* ; */}, {40, 39 /* ' */},
                {41, 96 /* ` */}, {43, 92 /* \ */}, {51, 44 /* , */}, {52, 46 /* . */}, {53, 47 /* / */}, {86, 162 /* WORLD_2 */},
                {29, 341 /* LEFT_CONTROL */}, {42, 340 /* LEFT_SHIFT */}, {54, 344 /* RIGHT_SHIFT */}, {56, 342 /* LEFT_ALT */},
                {97, 345 /* RIGHT_CONTROL */}, {100, 346 /* RIGHT_ALT */}, {125, 343 /* LEFT_SUPER */}, {126, 347 /* RIGHT_SUPER */},
                {127, 348 /* MENU */}, {58, 280 /* CAPS_LOCK */}, {69, 282 /* NUM_LOCK */}, {70, 281 /* SCROLL_LOCK */},
                {99, 283 /* PRINT_SCREEN */}, {119, 284 /* PAUSE */},
                {102, KeyCodes.HOME}, {103, KeyCodes.UP}, {104, KeyCodes.PAGE_UP}, {105, KeyCodes.LEFT}, {106, KeyCodes.RIGHT}, {107, KeyCodes.END},
                {108, KeyCodes.DOWN}, {109, KeyCodes.PAGE_DOWN}, {110, 260 /* INSERT */}, {111, KeyCodes.DELETE},
                {87, 300 /* F11 */}, {88, KeyCodes.F12},
                {71, 327}, {72, 328}, {73, 329}, {75, 324}, {76, 325}, {77, 326}, {79, 321}, {80, 322}, {81, 323}, {82, 320}, // テンキーの数字
                {83, 330 /* KP_DECIMAL */}, {98, 331 /* KP_DIVIDE */}, {55, 332 /* KP_MULTIPLY */}, {74, 333 /* KP_SUBTRACT */},
                {78, 334 /* KP_ADD */}, {96, KeyCodes.KP_ENTER}, {117, 336 /* KP_EQUAL */}};
        for (int[] p : pairs) TABLE[p[0]] = p[1];
        int[] digits = {11, 2, 3, 4, 5, 6, 7, 8, 9, 10}; // KEY_0, KEY_1..KEY_9
        for (int d = 0; d < 10; d++) TABLE[digits[d]] = '0' + d;
        int[] letters = {30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49, 24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44}; // A..Z
        for (int l = 0; l < 26; l++) TABLE[letters[l]] = 'A' + l;
        for (int f = 0; f < 10; f++) TABLE[59 + f] = 290 + f; // F1..F10
        for (int f = 0; f < 12; f++) TABLE[183 + f] = 302 + f; // F13..F24
    }

    /** evdev の番号のキー（無ければ -1）。 */
    public static int toKey(int evdev) {
        return evdev >= 0 && evdev < TABLE.length ? TABLE[evdev] : -1;
    }

    /** エンジンのキーの evdev の番号（無ければ -1。印字キーの名前の表を作るとき）。 */
    static int toEvdev(int key) {
        for (int i = 0; i < TABLE.length; i++) {
            if (TABLE[i] == key) return i;
        }
        return -1;
    }

    /** 印字キー（名前を配列から引くキー）か: 空白〜`・WORLD_1/2・テンキー（GLFW の {@code glfwGetKeyName} と同じ範囲）。 */
    static boolean printable(int key) {
        return (key >= 32 && key <= 96) || key == 161 || key == 162 || (key >= 320 && key <= 336);
    }
}
