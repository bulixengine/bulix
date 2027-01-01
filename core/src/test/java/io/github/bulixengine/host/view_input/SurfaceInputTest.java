package io.github.bulixengine.host.view_input;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.platform.window.Clipboard;

import io.github.bulixengine.host.KeyMods;

import io.github.bulixengine.host.MouseButton;

import io.github.bulixengine.test_support.Inputs;
import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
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
        Inputs.move(s, x, y);
        s.frame(t, false);
        Inputs.button(s, b, true);
        Inputs.button(s, b, false);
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
            Inputs.move(s, 10, 10);
            s.frame(1, false);
            Inputs.button(s, true);
            Inputs.button(s, false);
            assertTrue(log.contains("click:0"), log.toString());
        }
    }

    @Test
    void anotherButtonPressedWhileOneIsHeldIsIgnored() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            Inputs.move(s, 10, 10);
            s.frame(1, false);
            Inputs.button(s, MouseButton.RIGHT, true);
            Inputs.button(s, MouseButton.MIDDLE, true);
            Inputs.button(s, MouseButton.MIDDLE, false);
            Inputs.button(s, MouseButton.RIGHT, false);
            assertEquals(List.of("mousedown:2", "mouseup:2", "contextmenu:2", "auxclick:2"), log);
        }
    }

    @Test
    void releaseWithoutAPressIsIgnored() {
        try (View s = surface()) {
            List<String> log = record(s, "b");
            s.frame(0, true);
            Inputs.move(s, 10, 10);
            Inputs.button(s, MouseButton.RIGHT, false);
            assertTrue(log.isEmpty(), log.toString());
        }
    }

    @Test
    void onlyTheLeftButtonMovesFocus() {
        try (View s = surface()) {
            s.frame(0, true);
            click(s, MouseButton.RIGHT, 20, 60, 10);
            assertNull(Inputs.focusedId(s), "右クリックではフォーカスしない");
            click(s, MouseButton.LEFT, 20, 60, 20);
            assertEquals("i", Inputs.focusedId(s));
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
    void nullButtonIsRejectedAndButtonsUseDomNumbers() {
        try (View s = surface()) {
            assertThrows(NullPointerException.class, () -> Inputs.button(s, null, true));
        }
        assertEquals(0, MouseButton.LEFT.button());
        assertEquals(1, MouseButton.MIDDLE.button(), "DOM の MouseEvent#button: 補助（中）は 1");
        assertEquals(2, MouseButton.RIGHT.button(), "副（右）は 2");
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
            Inputs.keyDown(s, "a", "KeyA", KeyMods.CONTROL | KeyMods.SHIFT);
            Inputs.keyDown(s, "a", "KeyA", KeyMods.ALT | KeyMods.META);
            assertEquals(2, log.size(), log.toString());
            assertTrue(log.get(0).endsWith(":truetruefalsefalse"), log.get(0));
            assertTrue(log.get(1).endsWith(":falsefalsetruetrue"), log.get(1));
        }
    }

    @Test
    void keyModConstantsMatchTheEngineValues() {
        assertEquals(KeyCodes.MOD_SHIFT, KeyMods.SHIFT);
        assertEquals(KeyCodes.MOD_CONTROL, KeyMods.CONTROL);
        assertEquals(KeyCodes.MOD_ALT, KeyMods.ALT);
        assertEquals(KeyCodes.MOD_SUPER, KeyMods.META);
    }

    @Test
    void customClipboardIsUsedByCopyCutAndPaste() {
        try (View s = surface()) {
            List<String> writes = new ArrayList<>();
            String[] held = {"pasted"};
            s.input().setClipboard(new Clipboard() {
                @Override public String get() { return held[0]; }
                @Override public void set(String text) { writes.add(text); held[0] = text; }
            });
            s.frame(0, true);
            click(s, MouseButton.LEFT, 20, 60, 10);
            assertEquals("i", Inputs.focusedId(s));
            Inputs.type(s, "a");
            Inputs.type(s, "b");
            Inputs.keyDown(s, "a", "KeyA", KeyMods.CONTROL);
            Inputs.keyDown(s, "c", "KeyC", KeyMods.CONTROL);
            assertEquals(List.of("ab"), writes, "コピーはホストのクリップボードへ");
            held[0] = "zz";
            Inputs.keyDown(s, "v", "KeyV", KeyMods.CONTROL);
            Inputs.keyDown(s, "a", "KeyA", KeyMods.CONTROL);
            Inputs.keyDown(s, "x", "KeyX", KeyMods.CONTROL);
            assertEquals(List.of("ab", "zz"), writes, "貼り付けはホストの値を入れ、切り取りで書き戻す");
        }
    }

    @Test
    void clipboardCanBeResetAndNullReadsAreEmpty() {
        try (View s = surface()) {
            s.input().setClipboard(new Clipboard() {
                @Override public String get() { return null; }
                @Override public void set(String text) {}
            });
            s.frame(0, true);
            click(s, MouseButton.LEFT, 20, 60, 10);
            assertDoesNotThrow(() -> Inputs.keyDown(s, "v", "KeyV", KeyMods.CONTROL));
            s.input().setClipboard(null);
            assertDoesNotThrow(() -> Inputs.keyDown(s, "v", "KeyV", KeyMods.CONTROL));
        }
    }

    // ---- 台帳（BX-359）の利用例: BX-362 で view.input() へ移すとき、この試験も移す ----

    @Test
    void keyUpFollowsKeyDownWithTheSameModifiers() {
        try (View s = surface()) {
            List<String> log = new ArrayList<>();
            for (String type : List.of("keydown", "keyup")) {
                s.window().getDocument().addEventListener(type, ev -> log.add(type + ":" + ((KeyboardEvent) ev).isShiftKey()));
            }
            s.frame(0, true);
            Inputs.keyDown(s, "a", "KeyA", KeyMods.SHIFT);
            Inputs.keyUp(s, "a", "KeyA", KeyMods.SHIFT);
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
            Inputs.move(s, 10, 10);
            s.frame(10, false);
            assertTrue(button.matches(":hover"), "ポインターの下の要素は :hover");
            Inputs.leave(s);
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
            Inputs.move(s, 20, 20);
            s.frame(10, false);
            assertTrue(Inputs.wheel(s, 0, -1), "文書が受け取ったホイール");
            for (long t = 20; t <= 1000; t += 16) s.frame(t, false);
            assertEquals(List.of("wheel"), log);
            assertTrue(box.getScrollTop() > 0, "ポインターの下の箱が下へスクロールする: " + box.getScrollTop());
        }
    }
}
