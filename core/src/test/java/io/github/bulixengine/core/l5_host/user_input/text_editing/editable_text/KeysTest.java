package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.KeyCodes;

import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link Keys} の値が GLFW と一致し続けること（GLFW を使うウィンドウがコードをそのまま渡せる前提）。 */
class KeysTest {
    @Test
    void valuesMatchGlfw() {
        assertEquals(GLFW.GLFW_KEY_SPACE, KeyCodes.SPACE);
        assertEquals(GLFW.GLFW_KEY_A, KeyCodes.A);
        assertEquals(GLFW.GLFW_KEY_C, KeyCodes.C);
        assertEquals(GLFW.GLFW_KEY_V, KeyCodes.V);
        assertEquals(GLFW.GLFW_KEY_X, KeyCodes.X);
        assertEquals(GLFW.GLFW_KEY_ESCAPE, KeyCodes.ESCAPE);
        assertEquals(GLFW.GLFW_KEY_ENTER, KeyCodes.ENTER);
        assertEquals(GLFW.GLFW_KEY_TAB, KeyCodes.TAB);
        assertEquals(GLFW.GLFW_KEY_BACKSPACE, KeyCodes.BACKSPACE);
        assertEquals(GLFW.GLFW_KEY_DELETE, KeyCodes.DELETE);
        assertEquals(GLFW.GLFW_KEY_RIGHT, KeyCodes.RIGHT);
        assertEquals(GLFW.GLFW_KEY_LEFT, KeyCodes.LEFT);
        assertEquals(GLFW.GLFW_KEY_DOWN, KeyCodes.DOWN);
        assertEquals(GLFW.GLFW_KEY_UP, KeyCodes.UP);
        assertEquals(GLFW.GLFW_KEY_PAGE_UP, KeyCodes.PAGE_UP);
        assertEquals(GLFW.GLFW_KEY_PAGE_DOWN, KeyCodes.PAGE_DOWN);
        assertEquals(GLFW.GLFW_KEY_HOME, KeyCodes.HOME);
        assertEquals(GLFW.GLFW_KEY_END, KeyCodes.END);
        assertEquals(GLFW.GLFW_KEY_KP_ENTER, KeyCodes.KP_ENTER);
        assertEquals(GLFW.GLFW_MOD_SHIFT, KeyCodes.MOD_SHIFT);
        assertEquals(GLFW.GLFW_MOD_CONTROL, KeyCodes.MOD_CONTROL);
        assertEquals(GLFW.GLFW_MOD_ALT, KeyCodes.MOD_ALT);
        assertEquals(GLFW.GLFW_MOD_SUPER, KeyCodes.MOD_SUPER);
    }

    @Test
    void printableKeyNameComesFromTheGivenNames() {
        assertEquals("Unidentified", Keys.domKey(KeyCodes.A, code -> null));
        assertEquals("a", Keys.domKey(KeyCodes.A, code -> code == KeyCodes.A ? "a" : null));
        assertEquals("Enter", Keys.domKey(KeyCodes.ENTER, code -> "x"), "特殊キーは名前の表に聞かない");
    }

    /** 印字キーの名前は入力の部品（ビュー）ごとに持ち、ほかのビューへ漏れない（計画書 §3.8 BX-259 ①。旧 {@code Keys.nameProvider} の static）。 */
    @Test
    void printableKeyNamesBelongToOneView() {
        StandaloneHost a = new StandaloneHost("<p>a</p>", 100, 40);
        StandaloneHost b = new StandaloneHost("<p>b</p>", 100, 40);
        try {
            a.device().keyNames(code -> code == KeyCodes.A ? "q" : null);
            java.util.List<String> keysA = new java.util.ArrayList<>(), keysB = new java.util.ArrayList<>();
            a.document().addEventListener("keydown", e -> keysA.add(((io.github.bulixengine.web.KeyboardEvent) e).getKey()));
            b.document().addEventListener("keydown", e -> keysB.add(((io.github.bulixengine.web.KeyboardEvent) e).getKey()));
            a.keyDown(KeyCodes.A, 0);
            b.keyDown(KeyCodes.A, 0);
            assertEquals(java.util.List.of("q"), keysA);
            assertEquals(java.util.List.of("Unidentified"), keysB, "もう 1 つのビューは名前の表を持たない");
        } finally {
            a.close();
            b.close();
        }
    }
}
