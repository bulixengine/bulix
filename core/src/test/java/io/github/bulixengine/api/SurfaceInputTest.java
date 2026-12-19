package io.github.bulixengine.api;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.Keys;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** View の入力: 左・右・中ボタン、修飾キー、キーの離し、ポインターの退出、ホイール、クリップボード。 */
class SurfaceInputTest {

    private static final String PAGE =
            "<html><body style=\"margin:0\">"
                    + "<button id=\"b\" style=\"display:block;width:80px;height:30px\">x</button>"
                    + "<input id=\"i\" style=\"position:absolute;left:0px;top:50px;width:100px;height:24px\">"
                    + "</body></html>";

    private static View surface() {
        return BulixEngine.html(PAGE).size(160, 100).build();
    }

    /** 全種類のマウスイベントを 1 つのログへ。"type:button" の形。 */
    private static List<String> record(View s, String id) {
        List<String> log = new ArrayList<>();
        for (String type : List.of("mousedown", "mouseup", "click", "dblclick", "contextmenu", "auxclick")) {
            s.window().getDocument().getElementById(id).addEventListener(type, ev -> {
                short b = ev instanceof MouseEvent m ? m.getButton() : -9;
                log.add(type + ":" + b);
            });
        }
        return log;
    }

    private static void click(View s, MouseButton b, double x, double y, long t) {
        s.mouseMove(x, y);
        s.frame(t, false);
        s.mouseButton(b, true);
        s.mouseButton(b, false);
        s.frame(t + 1, false);
    }

    @Test
    void leftClickDeliversClickButSwallowsNoOtherButtons() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            click(s, MouseButton.LEFT, 10, 10, 10);
            assertEquals(List.of("mousedown:0", "mouseup:0", "click:0"), log);
        }
    }

    @Test
    void rightClickDeliversContextmenuAndAuxclick() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            click(s, MouseButton.RIGHT, 10, 10, 10);
            assertEquals(List.of("mousedown:2", "mouseup:2", "contextmenu:2", "auxclick:2"), log);
        }
    }

    @Test
    void middleClickDeliversAuxclickOnly() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            click(s, MouseButton.MIDDLE, 10, 10, 10);
            assertEquals(List.of("mousedown:1", "mouseup:1", "auxclick:1"), log);
        }
    }

    @Test
    void defaultMouseButtonOverloadIsTheLeftButton() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            s.mouseMove(10, 10);
            s.frame(1, false);
            s.mouseButton(true);
            s.mouseButton(false);
            assertTrue(log.contains("click:0"), log.toString());
        }
    }

    @Test
    void anotherButtonPressedWhileOneIsHeldIsIgnored() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            s.mouseMove(10, 10);
            s.frame(1, false);
            s.mouseButton(MouseButton.RIGHT, true);
            s.mouseButton(MouseButton.MIDDLE, true);
            s.mouseButton(MouseButton.MIDDLE, false);
            s.mouseButton(MouseButton.RIGHT, false);
            assertEquals(List.of("mousedown:2", "mouseup:2", "contextmenu:2", "auxclick:2"), log);
        }
    }

    @Test
    void releaseWithoutAPressIsIgnored() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            s.mouseMove(10, 10);
            s.mouseButton(MouseButton.RIGHT, false);
            assertTrue(log.isEmpty(), log.toString());
        }
    }

    @Test
    void onlyTheLeftButtonMovesFocus() {
        try (View s = surface()) {
            s.frame(0, true);
            click(s, MouseButton.RIGHT, 20, 60, 10);
            assertNull(s.focusedId(), "右クリックではフォーカスしない");
            click(s, MouseButton.LEFT, 20, 60, 20);
            assertEquals("i", s.focusedId());
        }
    }

    @Test
    void rightClickOutsideAnyInteractiveElementDoesNotThrow() {
        try (View s = surface()) {
            s.frame(0, true);
            assertDoesNotThrow(() -> click(s, MouseButton.RIGHT, 150, 95, 10));
        }
    }

    @Test
    void nullButtonIsRejectedAndGlfwNumbersMap() {
        try (View s = surface()) {
            assertThrows(NullPointerException.class, () -> s.mouseButton(null, true));
        }
        assertEquals(MouseButton.LEFT, MouseButton.fromGlfw(0));
        assertEquals(MouseButton.RIGHT, MouseButton.fromGlfw(1));
        assertEquals(MouseButton.MIDDLE, MouseButton.fromGlfw(2));
        assertNull(MouseButton.fromGlfw(3));
        assertNull(MouseButton.fromGlfw(-1));
        assertEquals(1, MouseButton.RIGHT.glfwButton());
    }

    @Test
    void keyModifiersReachTheDomEvent() {
        try (View s = surface()) {
            List<String> log = new ArrayList<>();
            s.window().getDocument().addEventListener("keydown", ev -> {
                KeyboardEvent k = (KeyboardEvent) ev;
                log.add(k.getKey() + ":" + k.isCtrlKey() + k.isShiftKey() + k.isAltKey() + k.isMetaKey());
            });
            s.frame(0, true);
            s.keyDown(Keys.A, KeyMods.CONTROL | KeyMods.SHIFT);
            s.keyDown(Keys.A, KeyMods.ALT | KeyMods.SUPER);
            assertEquals(2, log.size(), log.toString());
            assertTrue(log.get(0).endsWith(":truetruefalsefalse"), log.get(0));
            assertTrue(log.get(1).endsWith(":falsefalsetruetrue"), log.get(1));
        }
    }

    @Test
    void keyModConstantsMatchTheEngineValues() {
        assertEquals(Keys.MOD_SHIFT, KeyMods.SHIFT);
        assertEquals(Keys.MOD_CONTROL, KeyMods.CONTROL);
        assertEquals(Keys.MOD_ALT, KeyMods.ALT);
        assertEquals(Keys.MOD_SUPER, KeyMods.SUPER);
    }

    @Test
    void customClipboardIsUsedByCopyCutAndPaste() {
        try (View s = surface()) {
            List<String> writes = new ArrayList<>();
            String[] held = {"pasted"};
            s.setClipboard(new SurfaceClipboard() {
                @Override public String get() { return held[0]; }
                @Override public void set(String text) { writes.add(text); held[0] = text; }
            });
            s.frame(0, true);
            click(s, MouseButton.LEFT, 20, 60, 10);
            assertEquals("i", s.focusedId());
            s.charTyped('a');
            s.charTyped('b');
            s.keyDown(Keys.A, KeyMods.CONTROL);
            s.keyDown(Keys.C, KeyMods.CONTROL);
            assertEquals(List.of("ab"), writes, "コピーはホストのクリップボードへ");
            held[0] = "zz";
            s.keyDown(Keys.V, KeyMods.CONTROL);
            s.keyDown(Keys.A, KeyMods.CONTROL);
            s.keyDown(Keys.X, KeyMods.CONTROL);
            assertEquals(List.of("ab", "zz"), writes, "貼り付けはホストの値を入れ、切り取りで書き戻す");
        }
    }

    @Test
    void clipboardCanBeResetAndNullReadsAreEmpty() {
        try (View s = surface()) {
            s.setClipboard(new SurfaceClipboard() {
                @Override public String get() { return null; }
                @Override public void set(String text) {}
            });
            s.frame(0, true);
            click(s, MouseButton.LEFT, 20, 60, 10);
            assertDoesNotThrow(() -> s.keyDown(Keys.V, KeyMods.CONTROL));
            s.setClipboard(null);
            assertDoesNotThrow(() -> s.keyDown(Keys.V, KeyMods.CONTROL));
        }
    }

    // ---- 台帳（M6f-1）の利用例: M6f-4 で view.input() へ移すとき、この試験も移す ----

    @Test
    void keyUpFollowsKeyDownWithTheSameModifiers() {
        try (View s = surface()) {
            List<String> log = new ArrayList<>();
            for (String type : List.of("keydown", "keyup")) {
                s.window().getDocument().addEventListener(type, ev -> log.add(type + ":" + ((KeyboardEvent) ev).isShiftKey()));
            }
            s.frame(0, true);
            s.keyDown(Keys.A, KeyMods.SHIFT);
            s.keyUp(Keys.A, KeyMods.SHIFT);
            assertEquals(List.of("keydown:true", "keyup:true"), log);
        }
    }

    @Test
    void mouseLeaveEndsTheHoverAndFiresLeaveEvents() {
        try (View s = surface()) {
            var button = s.window().getDocument().getElementById("b");
            List<String> log = new ArrayList<>();
            for (String type : List.of("mouseout", "mouseleave")) button.addEventListener(type, ev -> log.add(type));
            s.frame(0, true);
            s.mouseMove(10, 10);
            s.frame(10, false);
            assertTrue(button.matches(":hover"), "ポインターの下の要素は :hover");
            s.mouseLeave();
            s.frame(20, false);
            assertFalse(button.matches(":hover"), "面から出たら :hover が外れる");
            assertEquals(List.of("mouseout", "mouseleave"), log);
        }
    }

    @Test
    void wheelReachesTheDocumentAndScrollsTheBoxUnderThePointer() {
        String page = "<html><body style=\"margin:0\"><div id=\"sc\" style=\"overflow:auto;width:100px;height:50px\">"
                + "<div style=\"height:400px\"></div></div></body></html>";
        try (View s = BulixEngine.html(page).size(160, 100).build()) {
            var box = s.window().getDocument().getElementById("sc");
            List<String> log = new ArrayList<>();
            box.addEventListener("wheel", ev -> log.add(ev.getType()));
            s.frame(0, true);
            s.mouseMove(20, 20);
            s.frame(10, false);
            assertTrue(s.scroll(0, -1), "文書が受け取ったホイール");
            for (long t = 20; t <= 1000; t += 16) s.frame(t, false);
            assertEquals(List.of("wheel"), log);
            assertTrue(box.getScrollTop() > 0, "ポインターの下の箱が下へスクロールする: " + box.getScrollTop());
        }
    }
}
