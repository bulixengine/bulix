package io.github.bulixengine.common;

import java.util.function.IntFunction;

/**
 * 入力キーと修飾キーの、ウィンドウ API に依存しない定数。
 *
 * <p>値は GLFW / USB HID 風の事実上の標準（英字・数字は ASCII の大文字、特殊キーは 256 以降、修飾は 1 / 2 / 4 / 8 のビット）に
 * 意図して揃えてある。GLFW を使うウィンドウ（OpenGL でも Vulkan でも）は受け取ったコードをそのまま渡せ、
 * それ以外の環境（Swing・SDL・ゲームエンジン）はこの表へ変換して {@code StandaloneHost.keyDown} に渡す。
 * コア（L0）は GLFW を import しない。</p>
 */
public final class Keys {
    private Keys() {}

    public static final int SPACE = 32;
    public static final int A = 65, C = 67, V = 86, X = 88;
    public static final int ESCAPE = 256, ENTER = 257, TAB = 258, BACKSPACE = 259, DELETE = 261;
    public static final int RIGHT = 262, LEFT = 263, DOWN = 264, UP = 265;
    public static final int PAGE_UP = 266, PAGE_DOWN = 267, HOME = 268, END = 269;
    public static final int KP_ENTER = 335;
    public static final int F12 = 301;

    public static final int MOD_SHIFT = 1, MOD_CONTROL = 2, MOD_ALT = 4, MOD_SUPER = 8;

    /** キーコードの DOM の {@code key}。印字キーは {@code printableNames} に聞き、無ければ {@code Unidentified}。 */
    public static String domKey(int keyCode, IntFunction<String> printableNames) {
        return switch (keyCode) {
            case ENTER, KP_ENTER -> "Enter";
            case ESCAPE -> "Escape";
            case BACKSPACE -> "Backspace";
            case TAB -> "Tab";
            case SPACE -> " ";
            case UP -> "ArrowUp"; case DOWN -> "ArrowDown";
            case LEFT -> "ArrowLeft"; case RIGHT -> "ArrowRight";
            case PAGE_UP -> "PageUp"; case PAGE_DOWN -> "PageDown";
            case HOME -> "Home"; case END -> "End";
            case DELETE -> "Delete";
            default -> { String name = printableNames.apply(keyCode); yield (name != null && !name.isEmpty()) ? name : "Unidentified"; }
        };
    }

    /** キーコードの DOM の {@code code}（UI Events KeyboardEvent code の値。配列に依らない物理の位置の名前。知らないキーは {@code Unidentified}）。 */
    public static String domCode(int keyCode) {
        if (keyCode >= 'A' && keyCode <= 'Z') return "Key" + (char) keyCode;
        if (keyCode >= '0' && keyCode <= '9') return "Digit" + (char) keyCode;
        if (keyCode >= 290 && keyCode <= 314) return "F" + (keyCode - 289);
        if (keyCode >= 320 && keyCode <= 329) return "Numpad" + (keyCode - 320);
        return switch (keyCode) {
            case ENTER -> "Enter"; case KP_ENTER -> "NumpadEnter";
            case ESCAPE -> "Escape"; case BACKSPACE -> "Backspace";
            case TAB -> "Tab"; case SPACE -> "Space";
            case UP -> "ArrowUp"; case DOWN -> "ArrowDown";
            case LEFT -> "ArrowLeft"; case RIGHT -> "ArrowRight";
            case PAGE_UP -> "PageUp"; case PAGE_DOWN -> "PageDown";
            case HOME -> "Home"; case END -> "End";
            case DELETE -> "Delete"; case 260 -> "Insert";
            case 39 -> "Quote"; case 44 -> "Comma"; case 45 -> "Minus"; case 46 -> "Period"; case 47 -> "Slash";
            case 59 -> "Semicolon"; case 61 -> "Equal"; case 91 -> "BracketLeft"; case 92 -> "Backslash";
            case 93 -> "BracketRight"; case 96 -> "Backquote";
            case 280 -> "CapsLock"; case 281 -> "ScrollLock"; case 282 -> "NumLock"; case 283 -> "PrintScreen"; case 284 -> "Pause";
            case 330 -> "NumpadDecimal"; case 331 -> "NumpadDivide"; case 332 -> "NumpadMultiply";
            case 333 -> "NumpadSubtract"; case 334 -> "NumpadAdd"; case 336 -> "NumpadEqual";
            case 340 -> "ShiftLeft"; case 341 -> "ControlLeft"; case 342 -> "AltLeft"; case 343 -> "MetaLeft";
            case 344 -> "ShiftRight"; case 345 -> "ControlRight"; case 346 -> "AltRight"; case 347 -> "MetaRight";
            case 348 -> "ContextMenu";
            default -> "Unidentified";
        };
    }

    /** キーコードの DOM の {@code location}（UI Events §5.6: 0 標準・1 左・2 右・3 テンキー）。 */
    public static int domLocation(int keyCode) {
        if (keyCode >= 320 && keyCode <= 336) return 3;
        if (keyCode >= 340 && keyCode <= 343) return 1;
        if (keyCode >= 344 && keyCode <= 347) return 2;
        return 0;
    }
}
