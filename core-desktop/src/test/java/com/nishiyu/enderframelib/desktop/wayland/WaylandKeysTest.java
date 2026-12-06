package com.nishiyu.enderframelib.desktop.wayland;

import com.nishiyu.enderframelib.common.Keys;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** evdev の番号 → エンジンのキー（M6j ①。GLFW の Wayland の窓と同じ対応。ネイティブを使わない）。 */
class WaylandKeysTest {
    @Test
    void mapsPhysicalKeysToEngineKeys() {
        assertEquals('A', WaylandKeys.toKey(30), "KEY_A");
        assertEquals('Z', WaylandKeys.toKey(44), "KEY_Z");
        assertEquals('Q', WaylandKeys.toKey(16), "KEY_Q");
        assertEquals('0', WaylandKeys.toKey(11), "KEY_0");
        assertEquals('1', WaylandKeys.toKey(2), "KEY_1");
        assertEquals(Keys.ENTER, WaylandKeys.toKey(28));
        assertEquals(Keys.KP_ENTER, WaylandKeys.toKey(96));
        assertEquals(Keys.ESCAPE, WaylandKeys.toKey(1));
        assertEquals(Keys.BACKSPACE, WaylandKeys.toKey(14));
        assertEquals(Keys.TAB, WaylandKeys.toKey(15));
        assertEquals(Keys.SPACE, WaylandKeys.toKey(57));
        assertEquals(Keys.LEFT, WaylandKeys.toKey(105));
        assertEquals(Keys.RIGHT, WaylandKeys.toKey(106));
        assertEquals(Keys.UP, WaylandKeys.toKey(103));
        assertEquals(Keys.DOWN, WaylandKeys.toKey(108));
        assertEquals(Keys.HOME, WaylandKeys.toKey(102));
        assertEquals(Keys.END, WaylandKeys.toKey(107));
        assertEquals(Keys.PAGE_UP, WaylandKeys.toKey(104));
        assertEquals(Keys.PAGE_DOWN, WaylandKeys.toKey(109));
        assertEquals(Keys.DELETE, WaylandKeys.toKey(111));
        assertEquals(Keys.F12, WaylandKeys.toKey(88));
        assertEquals(290, WaylandKeys.toKey(59), "F1");
        assertEquals(320, WaylandKeys.toKey(82), "KP_0");
        assertEquals(-1, WaylandKeys.toKey(0));
        assertEquals(-1, WaylandKeys.toKey(9999));
    }

    @Test
    void everyPrintableKeyHasAnEvdevCode() {
        for (int key = 'A'; key <= 'Z'; key++) assertTrue(WaylandKeys.toEvdev(key) > 0, "キー " + (char) key);
        for (int key = '0'; key <= '9'; key++) assertEquals(key, WaylandKeys.toKey(WaylandKeys.toEvdev(key)));
        assertTrue(WaylandKeys.printable('A'));
        assertFalse(WaylandKeys.printable(Keys.ENTER));
    }
}
