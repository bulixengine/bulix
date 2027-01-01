package io.github.bulixengine.web.events_and_tasks;

import io.github.bulixengine.test_support.Inputs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLDialogElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.web.PointerEvent;
import io.github.bulixengine.web.WheelEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 面への入力から作るイベントの欄（UI Events §3〜5・Pointer Events §4・Input Events §4）: 修飾キー・ボタン・関係する対象・ポインターの寸法と種類・
 * ホイールの量と単位・キーの code と位置・入力の種類（BX-361A）。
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

    /** エンジンが送るイベントは {@code isTrusted}（Chrome と同じ）。頁が自分で送ったイベントは違う。 */
    @Test
    void eventsFromTheEngineAreTrusted() {
        try (View v = BulixEngine.html("<form id=f><input id=i value=abc></form><form id=g><input required></form><dialog id=d>x</dialog><dialog id=e>x</dialog><p id=p>text</p>")
                .size(200, 100).manualTime().build()) {
            v.frame(0, true);
            Document doc = v.window().getDocument();
            java.util.Map<String, Boolean> heard = new java.util.TreeMap<>();
            for (String type : List.of("select", "selectionchange", "close", "cancel", "invalid", "reset", "visibilitychange")) {
                doc.addEventListener(type, e -> heard.merge(type, e.isTrusted(), Boolean::logicalAnd), new AddEventListenerOptions(true, false, false, null));
            }
            v.post(w -> ((HTMLInputElement) doc.getElementById("i")).select());
            v.post(w -> doc.getSelection().selectAllChildren(doc.getElementById("p")));
            ((HTMLFormElement) doc.getElementById("f")).reset();
            ((HTMLFormElement) doc.getElementById("g")).checkValidity();
            ((HTMLDialogElement) doc.getElementById("d")).showModal();
            ((HTMLDialogElement) doc.getElementById("d")).close();
            ((HTMLDialogElement) doc.getElementById("e")).showModal();
            v.input().dispatch(HostInput.keyDown("Escape", "Escape", 0)).toCompletableFuture().join();
            v.setVisible(false);
            assertEquals("{cancel=true, close=true, invalid=true, reset=true, select=true, selectionchange=true, visibilitychange=true}", heard.toString());
            doc.dispatchEvent(v.window().newEvent("reset"));
            assertEquals(false, heard.get("reset"));
        }
    }
}
