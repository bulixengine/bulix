package com.nishiyu.enderframelib.common;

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

    /** キーコードの DOM の {@code code}（配列に依らない物理の位置の名前）。 */
    public static String domCode(int keyCode) {
        return switch (keyCode) {
            case ENTER -> "Enter"; case KP_ENTER -> "NumpadEnter";
            case ESCAPE -> "Escape"; case BACKSPACE -> "Backspace";
            case TAB -> "Tab"; case SPACE -> "Space";
            case UP -> "ArrowUp"; case DOWN -> "ArrowDown";
            case LEFT -> "ArrowLeft"; case RIGHT -> "ArrowRight";
            case PAGE_UP -> "PageUp"; case PAGE_DOWN -> "PageDown";
            case HOME -> "Home"; case END -> "End";
            case DELETE -> "Delete";
            default -> "Key" + keyCode;
        };
    }
}
