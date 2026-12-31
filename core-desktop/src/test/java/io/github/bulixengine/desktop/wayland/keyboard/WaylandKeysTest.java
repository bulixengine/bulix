package io.github.bulixengine.desktop.wayland.keyboard;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** evdev の番号 → エンジンのキー（BX-258 ①。GLFW の Wayland の窓と同じ対応。ネイティブを使わない）。 */
class WaylandKeysTest {
    @Test
    void mapsPhysicalKeysToEngineKeys() {
        assertEquals('A', WaylandKeys.toKey(30), "KEY_A");
        assertEquals('Z', WaylandKeys.toKey(44), "KEY_Z");
        assertEquals('Q', WaylandKeys.toKey(16), "KEY_Q");
        assertEquals('0', WaylandKeys.toKey(11), "KEY_0");
        assertEquals('1', WaylandKeys.toKey(2), "KEY_1");
        assertEquals(KeyCodes.ENTER, WaylandKeys.toKey(28));
        assertEquals(KeyCodes.KP_ENTER, WaylandKeys.toKey(96));
        assertEquals(KeyCodes.ESCAPE, WaylandKeys.toKey(1));
        assertEquals(KeyCodes.BACKSPACE, WaylandKeys.toKey(14));
        assertEquals(KeyCodes.TAB, WaylandKeys.toKey(15));
        assertEquals(KeyCodes.SPACE, WaylandKeys.toKey(57));
        assertEquals(KeyCodes.LEFT, WaylandKeys.toKey(105));
        assertEquals(KeyCodes.RIGHT, WaylandKeys.toKey(106));
        assertEquals(KeyCodes.UP, WaylandKeys.toKey(103));
        assertEquals(KeyCodes.DOWN, WaylandKeys.toKey(108));
        assertEquals(KeyCodes.HOME, WaylandKeys.toKey(102));
        assertEquals(KeyCodes.END, WaylandKeys.toKey(107));
        assertEquals(KeyCodes.PAGE_UP, WaylandKeys.toKey(104));
        assertEquals(KeyCodes.PAGE_DOWN, WaylandKeys.toKey(109));
        assertEquals(KeyCodes.DELETE, WaylandKeys.toKey(111));
        assertEquals(KeyCodes.F12, WaylandKeys.toKey(88));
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
        assertFalse(WaylandKeys.printable(KeyCodes.ENTER));
    }
}
