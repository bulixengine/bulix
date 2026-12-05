package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.Keys;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Windows の仮想キーとエンジンのキーコード（GLFW の値）の写しを確かめる（M6c ②）。表の部分は OS に依らない。 */
class Win32KeysTest {
    @Test
    void lettersDigitsAndSpecialKeysMapToTheEngineCodes() {
        assertEquals('A', Win32Keys.toKey('A', false), "英字は同じ値");
        assertEquals('7', Win32Keys.toKey('7', false), "数字は同じ値");
        assertEquals(Keys.SPACE, Win32Keys.toKey(0x20, false));
        assertEquals(Keys.ENTER, Win32Keys.toKey(0x0D, false));
        assertEquals(Keys.KP_ENTER, Win32Keys.toKey(0x0D, true), "拡張の Enter はテンキー");
        assertEquals(Keys.TAB, Win32Keys.toKey(0x09, false));
        assertEquals(Keys.BACKSPACE, Win32Keys.toKey(0x08, false));
        assertEquals(Keys.ESCAPE, Win32Keys.toKey(0x1B, false));
        assertEquals(Keys.LEFT, Win32Keys.toKey(0x25, false));
        assertEquals(Keys.DOWN, Win32Keys.toKey(0x28, false));
        assertEquals(Keys.PAGE_UP, Win32Keys.toKey(0x21, false));
        assertEquals(Keys.END, Win32Keys.toKey(0x23, false));
        assertEquals(Keys.DELETE, Win32Keys.toKey(0x2E, false));
        assertEquals(Win32Keys.F1 + 11, Win32Keys.toKey(0x7B, false), "F12");
        assertEquals(Win32Keys.LEFT_SHIFT, Win32Keys.toKey(0x10, false));
        assertEquals(-1, Win32Keys.toKey(0xFF, false), "写せないキーは -1");
    }

    @Test
    void symbolKeysRoundTripAndDomNamesFollow() {
        for (int vk : new int[] {0xBA, 0xBB, 0xBC, 0xBD, 0xBE, 0xBF, 0xC0, 0xDB, 0xDC, 0xDD, 0xDE}) {
            int key = Win32Keys.toKey(vk, false);
            assertTrue(key > 0, "記号のキー " + Integer.toHexString(vk));
            assertEquals(vk, Win32Keys.toVirtualKey(key), "記号のキーは往復する");
        }
        assertEquals(-1, Win32Keys.toVirtualKey(Keys.ENTER), "印字しないキーは仮想キーを引かない");
        assertEquals("NumpadEnter", Keys.domCode(Win32Keys.toKey(0x0D, true)), "テンキーの Enter は位置で分かれる");
        assertEquals("Enter", Keys.domKey(Win32Keys.toKey(0x0D, false), c -> null));
    }

    @Test
    void printableNamesComeFromTheKeyboardLayout() {
        assumeTrue(Win32Window.available(), "Windows だけ");
        var names = Win32Keys.printableNames();
        assertEquals("a", names.apply('A'), "英字は小文字");
        assertEquals("1", names.apply('1'));
        assertNull(names.apply(Keys.ENTER), "印字しないキーは名前が無い");
        assertNull(names.apply(-1));
        assertEquals(0, Win32Keys.mods() & ~(Keys.MOD_SHIFT | Keys.MOD_CONTROL | Keys.MOD_ALT | Keys.MOD_SUPER));
    }
}
