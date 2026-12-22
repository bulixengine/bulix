package io.github.bulixengine.web;

import io.github.bulixengine.api.Inputs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.common.input.Keys;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 面への入力から作るイベントの欄（UI Events §3〜5・Pointer Events §4・Input Events §4）: 修飾キー・ボタン・関係する対象・ポインターの寸法と種類・
 * ホイールの量と単位・キーの code と位置・入力の種類（M6f-3A）。
 */
class UiEventFieldsTest {

    private static final String PAGE = "<html><body style='margin:0'>"
            + "<div id='a' style='width:100px;height:50px'></div><div id='b' style='width:100px;height:50px'></div>"
            + "<input id='t' style='width:100px;height:20px'></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(200, 200).build();
    }

    @Test
    void mouseAndPointerEventsCarryButtonsTargetsAndPointerFields() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            List<MouseEvent> downs = new ArrayList<>();
            List<MouseEvent> overs = new ArrayList<>();
            List<PointerEvent> pointers = new ArrayList<>();
            doc.getElementById("a").addEventListener("mousedown", e -> downs.add(assertInstanceOf(MouseEvent.class, e)));
            doc.getElementById("b").addEventListener("mouseover", e -> overs.add((MouseEvent) e));
            doc.getElementById("a").addEventListener("pointerdown", e -> pointers.add(assertInstanceOf(PointerEvent.class, e)));
            s.frame(0, true);
            Inputs.move(s, 10, 10);
            Inputs.button(s, MouseButton.LEFT, true);
            assertEquals(1, downs.size());
            MouseEvent down = downs.get(0);
            assertEquals(1, down.getButtons(), "押している主ボタンは buttons の 1 ビット目");
            assertFalse(down.isAltKey() || down.isCtrlKey() || down.isMetaKey() || down.isShiftKey());
            assertEquals(10, down.getScreenY(), 0.01, "面の座標（画面の座標は面の左上を原点にする）");
            assertEquals(1, down.getDetail(), "1 回目の押下の detail は 1");
            PointerEvent p = pointers.get(0);
            assertEquals("mouse", p.getPointerType());
            assertTrue(p.isPrimary());
            assertEquals(1, p.getPointerId(), "マウスのポインターの番号");
            assertEquals(1, p.getWidth(), 0.01, "マウスは幅・高さ 1");
            assertEquals(1, p.getHeight(), 0.01);
            assertEquals(0.5, p.getPressure(), 0.01, "押している間の圧力は 0.5");
            Inputs.button(s, MouseButton.LEFT, false);

            Inputs.move(s, 10, 70);
            assertEquals(1, overs.size());
            assertSame(doc.getElementById("a"), overs.get(0).getRelatedTarget(), "mouseover の relatedTarget は出た要素");
        }
    }

    @Test
    void wheelEventsCarryDeltasInPixels() {
        try (View s = view()) {
            List<WheelEvent> wheels = new ArrayList<>();
            s.window().getDocument().addEventListener("wheel", e -> wheels.add(assertInstanceOf(WheelEvent.class, e)));
            s.frame(0, true);
            Inputs.move(s, 10, 10);
            Inputs.wheel(s, 0, -1);
            assertEquals(1, wheels.size());
            WheelEvent w = wheels.get(0);
            assertEquals(WheelEvent.DOM_DELTA_PIXEL, w.getDeltaMode());
            assertTrue(w.getDeltaY() > 0, "下へ回すと正");
            assertEquals(0, w.getDeltaX(), 0.0);
            assertEquals(0, w.getDeltaZ(), 0.0);
        }
    }

    @Test
    void keyboardAndInputEventsCarryCodeLocationAndInputType() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            List<KeyboardEvent> keys = new ArrayList<>();
            List<InputEvent> inputs = new ArrayList<>();
            Element t = doc.getElementById("t");
            t.addEventListener("keydown", e -> keys.add(assertInstanceOf(KeyboardEvent.class, e)));
            t.addEventListener("input", e -> inputs.add(assertInstanceOf(InputEvent.class, e)));
            s.frame(0, true);
            t.focus();
            Inputs.keyDown(s, "a", "KeyA", KeyMods.SHIFT);
            Inputs.type(s, "A");
            assertEquals(1, keys.size());
            KeyboardEvent k = keys.get(0);
            assertEquals("KeyA", k.getCode());
            assertEquals(KeyboardEvent.DOM_KEY_LOCATION_STANDARD, k.getLocation());
            assertFalse(k.isRepeat());
            assertFalse(k.isComposing());
            assertTrue(k.isShiftKey());
            Inputs.keyDown(s, "Enter", "NumpadEnter", 0);
            assertEquals(KeyboardEvent.DOM_KEY_LOCATION_NUMPAD, keys.get(1).getLocation());
            assertEquals(1, inputs.size());
            assertEquals("insertText", inputs.get(0).getInputType());
            assertFalse(inputs.get(0).isComposing());
        }
    }
}
