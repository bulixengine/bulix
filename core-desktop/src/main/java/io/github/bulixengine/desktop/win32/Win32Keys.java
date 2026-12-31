package io.github.bulixengine.desktop.win32;
import io.github.bulixengine.platform.window.KeyCodes;

import java.util.function.IntFunction;

/**
 * Windows の仮想キーと、エンジンのキーコード（{@link Keys}。GLFW と同じ値）の写し（計画書 §3.8 BX-259 ②）。英字・数字・空白は同じ値で、
 * 特殊キーと記号のキーを写す。写せないキーは {@code -1}（窓は送らない）。
 */
final class Win32Keys {
    private Win32Keys() {}

    /** GLFW の値で、{@link Keys} に名前の無いキー。 */
    static final int INSERT = 260, F1 = 290, LEFT_SHIFT = 340, LEFT_CONTROL = 341, LEFT_ALT = 342, LEFT_SUPER = 343;

    private static final int VK_BACK = 0x08, VK_TAB = 0x09, VK_RETURN = 0x0D, VK_SHIFT = 0x10, VK_CONTROL = 0x11, VK_MENU = 0x12,
            VK_ESCAPE = 0x1B, VK_SPACE = 0x20, VK_PRIOR = 0x21, VK_NEXT = 0x22, VK_END = 0x23, VK_HOME = 0x24, VK_LEFT = 0x25,
            VK_UP = 0x26, VK_RIGHT = 0x27, VK_DOWN = 0x28, VK_INSERT = 0x2D, VK_DELETE = 0x2E, VK_LWIN = 0x5B, VK_RWIN = 0x5C,
            VK_F1 = 0x70, VK_F12 = 0x7B;

    /** 記号のキー（{@code VK_OEM_*}）とその GLFW の値（US の配列の位置の名前）。 */
    private static final int[][] OEM = {
            {0xBA, 59}, {0xBB, 61}, {0xBC, 44}, {0xBD, 45}, {0xBE, 46}, {0xBF, 47}, {0xC0, 96},
            {0xDB, 91}, {0xDC, 92}, {0xDD, 93}, {0xDE, 39}};

    /** 仮想キー {@code vk} のキーコード（{@code extended} はテンキーの Enter を分ける {@code lParam} の 24 ビット目）。 */
    static int toKey(int vk, boolean extended) {
        if ((vk >= 'A' && vk <= 'Z') || (vk >= '0' && vk <= '9')) return vk;
        if (vk >= VK_F1 && vk <= VK_F12) return F1 + (vk - VK_F1);
        for (int[] o : OEM) if (o[0] == vk) return o[1];
        return switch (vk) {
            case VK_SPACE -> KeyCodes.SPACE;
            case VK_RETURN -> extended ? KeyCodes.KP_ENTER : KeyCodes.ENTER;
            case VK_ESCAPE -> KeyCodes.ESCAPE;
            case VK_TAB -> KeyCodes.TAB;
            case VK_BACK -> KeyCodes.BACKSPACE;
            case VK_DELETE -> KeyCodes.DELETE;
            case VK_INSERT -> INSERT;
            case VK_LEFT -> KeyCodes.LEFT;
            case VK_RIGHT -> KeyCodes.RIGHT;
            case VK_UP -> KeyCodes.UP;
            case VK_DOWN -> KeyCodes.DOWN;
            case VK_PRIOR -> KeyCodes.PAGE_UP;
            case VK_NEXT -> KeyCodes.PAGE_DOWN;
            case VK_HOME -> KeyCodes.HOME;
            case VK_END -> KeyCodes.END;
            case VK_SHIFT -> LEFT_SHIFT;
            case VK_CONTROL -> LEFT_CONTROL;
            case VK_MENU -> LEFT_ALT;
            case VK_LWIN, VK_RWIN -> LEFT_SUPER;
            default -> -1;
        };
    }

    /** キーコード {@code key} の仮想キー（英字・数字・記号だけ。他は {@code -1}）。 */
    static int toVirtualKey(int key) {
        if ((key >= 'A' && key <= 'Z') || (key >= '0' && key <= '9')) return key;
        for (int[] o : OEM) if (o[1] == key) return o[0];
        return -1;
    }

    /** 押されている修飾キー（{@code GetKeyState} の最上位ビット）の {@link Keys#MOD_SHIFT} ほか。 */
    static int mods() {
        int m = 0;
        if (down(VK_SHIFT)) m |= KeyCodes.MOD_SHIFT;
        if (down(VK_CONTROL)) m |= KeyCodes.MOD_CONTROL;
        if (down(VK_MENU)) m |= KeyCodes.MOD_ALT;
        if (down(VK_LWIN) || down(VK_RWIN)) m |= KeyCodes.MOD_SUPER;
        return m;
    }

    /**
     * 窓の中のポインタのメッセージの {@code wParam} の修飾キー。Shift と Ctrl はメッセージが運ぶ（溜まったメッセージを後で読んでも、起きたときの
     * 状態）。Alt と Windows キーは運ばないので今の状態を読む。
     */
    static int pointerMods(long wParam) {
        return ((wParam & Win32.MK_SHIFT) != 0 ? KeyCodes.MOD_SHIFT : 0) | ((wParam & Win32.MK_CONTROL) != 0 ? KeyCodes.MOD_CONTROL : 0)
                | mods() & (KeyCodes.MOD_ALT | KeyCodes.MOD_SUPER);
    }

    private static boolean down(int vk) {
        try {
            return (short) Win32.GetKeyState.invokeExact(vk) < 0;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /**
     * 印字キーの表示名の不変の表（今のキーボードの配列で、修飾なしに打つ文字。英字は小文字）。{@code MapVirtualKeyW} に聞く。
     * 窓のスレッドで 1 度だけ作り、論理のスレッドはその表を読む。
     */
    static IntFunction<String> printableNames() {
        String[] names = new String[128];
        for (int key = 0; key < names.length; key++) {
            int vk = toVirtualKey(key);
            if (vk < 0) continue;
            int ch;
            try {
                ch = (int) Win32.MapVirtualKeyW.invokeExact(vk, Win32.MAPVK_VK_TO_CHAR);
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
            ch &= 0x7FFF_FFFF; // 最上位ビットはデッドキーの印
            if (ch >= 0x20) names[key] = Character.toString(Character.toLowerCase(ch));
        }
        return code -> code >= 0 && code < names.length ? names[code] : null;
    }
}
