package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * 窓の系がエンジンへ渡すキーコードと修飾キーのビット（{@link io.github.bulixengine.spi.window.WindowEvents#key WindowEvents#key}。BX-365A で装置の契約にした）。
 *
 * <p>値は GLFW / USB HID 風の事実上の標準に意図して揃えてある: 英字・数字は ASCII の大文字、特殊キーは 256 以降（F1〜F25 は 290〜314、
 * テンキーは 320〜336、左右の修飾キーは 340〜347）、修飾は 1 / 2 / 4 / 8 のビット。GLFW を使う窓は受け取ったコードをそのまま渡せ、
 * それ以外の窓の系（Win32・Wayland ほか）はこの表へ変換して渡す。ここに名前の無いキーも同じ表の値で渡してよい。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class KeyCodes {
    private KeyCodes() {}

    public static final int SPACE = 32;
    public static final int A = 65, C = 67, V = 86, X = 88;
    public static final int ESCAPE = 256, ENTER = 257, TAB = 258, BACKSPACE = 259, DELETE = 261;
    public static final int RIGHT = 262, LEFT = 263, DOWN = 264, UP = 265;
    public static final int PAGE_UP = 266, PAGE_DOWN = 267, HOME = 268, END = 269;
    public static final int KP_ENTER = 335;
    public static final int F12 = 301;

    public static final int MOD_SHIFT = 1, MOD_CONTROL = 2, MOD_ALT = 4, MOD_SUPER = 8;
}
