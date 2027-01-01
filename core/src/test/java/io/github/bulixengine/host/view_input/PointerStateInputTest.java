package io.github.bulixengine.host.view_input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.host.PointerType;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.web.PointerEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ポインタの入力が運ぶ値（計画書 §2.5 の BX-373「ポインタの入力」）を利用者の例で確かめる: Ctrl＋クリックの複数選択、Ctrl＋ホイールの拡大、
 * 押しているボタン、ペン・タッチの種別と識別子、ホストが知っている時刻。公開 API だけを使う。
 */
class PointerStateInputTest {
    private static final String PAGE = "<style>body{margin:0}#a{width:50px;height:50px}#b{width:50px;height:50px}</style><div id=a></div><div id=b></div>";
    private static final PointerState CTRL = PointerState.builder().modifiers(KeyMods.CONTROL).build();

    private static View view() {
        View v = BulixEngine.html(PAGE).size(200, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static List<String> record(View v, String... types) {
        List<String> out = new ArrayList<>();
        for (String t : types) v.window().getDocument().getElementById("a").addEventListener(t, e -> out.add(describe(e)));
        return out;
    }

    private static String describe(Event e) {
        MouseEvent m = (MouseEvent) e;
        return e.getType() + (m.isCtrlKey() ? " ctrl" : "") + (m.isShiftKey() ? " shift" : "") + (m.isAltKey() ? " alt" : "")
                + (m.isMetaKey() ? " meta" : "") + " buttons=" + m.getButtons();
    }

    @Test
    void controlClickReachesEveryEventOfTheClick() {
        try (View v = view()) {
            List<String> log = record(v, "pointermove", "mousemove", "pointerdown", "mousedown", "pointerup", "mouseup", "click", "dblclick");
            for (int i = 0; i < 2; i++) {
                if (i == 0) v.input().dispatch(HostInput.pointerMove(10, 10, CTRL));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, CTRL));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false, CTRL));
            }
            List<String> click = List.of("pointerdown ctrl buttons=1", "mousedown ctrl buttons=1", "pointerup ctrl buttons=0", "mouseup ctrl buttons=0",
                    "click ctrl buttons=0");
            List<String> want = new ArrayList<>(List.of("pointermove ctrl buttons=0", "mousemove ctrl buttons=0"));
            want.addAll(click);
            want.addAll(click);
            want.add("dblclick ctrl buttons=0");
            assertEquals(want, log);
        }
    }

    @Test
    void theRightButtonCarriesTheModifiersToContextmenuAndAuxclick() {
        try (View v = view()) {
            List<String> log = record(v, "contextmenu", "auxclick");
            PointerState all = PointerState.builder().modifiers(KeyMods.SHIFT | KeyMods.ALT | KeyMods.META).build();
            v.input().dispatch(HostInput.pointerMove(10, 10, all));
            v.input().dispatch(HostInput.pointerButton(MouseButton.RIGHT, true, all));
            v.input().dispatch(HostInput.pointerButton(MouseButton.RIGHT, false, all));
            assertEquals(List.of("contextmenu shift alt meta buttons=0", "auxclick shift alt meta buttons=0"), log);
        }
    }

    @Test
    void controlWheelCanZoomInsteadOfScrolling() {
        try (View v = view()) {
            List<String> log = record(v, "wheel");
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.input().dispatch(HostInput.wheel(0, 1, CTRL));
            v.input().dispatch(HostInput.wheel(0, 1));
            assertEquals(List.of("wheel ctrl buttons=0", "wheel buttons=0"), log);
        }
    }

    /** ホストがボタンの状態を渡さなければ、ビューが受けた押下と解放から数える。渡せばその値（窓の外で押したまま入ってきたときなど）。 */
    @Test
    void heldButtonsAreTrackedUnlessTheHostSaysOtherwise() {
        try (View v = view()) {
            List<String> log = record(v, "mousemove", "mouseover", "mousedown", "mouseup");
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.frame(100, false);
            v.input().dispatch(HostInput.pointerMove(12, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(200, false);
            v.input().dispatch(HostInput.pointerMove(14, 10));
            v.frame(300, false);
            v.input().dispatch(HostInput.pointerMove(16, 10, PointerState.builder().buttons(5).build()));
            assertEquals(List.of("mouseover buttons=0", "mousemove buttons=0", "mousedown buttons=1", "mousemove buttons=1", "mouseup buttons=0",
                    "mousemove buttons=0", "mousemove buttons=5"), log);
        }
    }

    /** 修飾キー自身の押下だけを覚える。{@code Ctrl+A} だけを渡したホストの、次のクリックは Ctrl＋クリックにならない。 */
    @Test
    void modifiersComeFromTheModifierKeysThemselvesUnlessTheHostSaysOtherwise() {
        try (View v = view()) {
            List<String> log = record(v, "mousedown", "mouseup");
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.input().dispatch(HostInput.keyDown("a", "KeyA", KeyMods.CONTROL));
            v.input().dispatch(HostInput.keyUp("a", "KeyA", KeyMods.CONTROL));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.keyDown("Shift", "ShiftLeft", 0)); // 押した瞬間はまだ修飾に入らない窓の系がある
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, CTRL));
            v.input().dispatch(HostInput.keyUp("Shift", "ShiftLeft", KeyMods.SHIFT));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of("mousedown buttons=1", "mouseup shift buttons=0", "mousedown ctrl buttons=1", "mouseup buttons=0"), log);
        }
    }

    @Test
    void penTypeIdAndTimeReachThePointerEvent() {
        try (View v = view()) {
            v.frame(1000, false);
            List<String> log = new ArrayList<>();
            v.window().getDocument().getElementById("a").addEventListener("pointerdown", e -> {
                PointerEvent p = (PointerEvent) e;
                log.add(p.getPointerType() + " " + p.getPointerId() + " " + p.isPrimary() + " " + p.getTimeStamp());
            });
            PointerState pen = PointerState.builder().type(PointerType.PEN).id(7).time(993.25).build();
            v.input().dispatch(HostInput.pointerMove(10, 10, pen));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, pen));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            assertEquals(List.of("pen 7 true 993.25", "mouse 1 true 1000.0"), log);
        }
    }

    /** ダブルクリックの間隔は、ホストが渡した出来事の時刻で測る（届くのが遅れても、利用者が押した間隔で決まる）。 */
    @Test
    void doubleClicksAreMeasuredWithTheTimeOfTheEvents() {
        try (View v = view()) {
            List<String> log = record(v, "dblclick");
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.frame(5000, false);
            for (double t : new double[] {100, 200, 3000, 4000}) {
                PointerState at = PointerState.builder().time(t).build();
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, at));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false, at));
            }
            assertEquals(1, log.size(), "100 ms と 200 ms の 2 回だけ: " + log);
        }
    }

    /** キーで押したボタンの click も、押していた修飾キーを運ぶ。 */
    @Test
    void aClickFromTheKeyboardCarriesItsModifiers() {
        try (View v = BulixEngine.html("<button id=a>x</button>").size(200, 200).manualTime().build()) {
            v.frame(0, true);
            List<String> log = record(v, "click");
            v.input().dispatch(HostInput.keyDown("Tab", "Tab", 0));
            v.input().dispatch(HostInput.keyDown("Enter", "Enter", KeyMods.CONTROL));
            assertEquals(List.of("click ctrl buttons=0"), log);
        }
    }

    @Test
    void valuesAreCheckedAndCompared() {
        PointerState a = PointerState.builder().modifiers(KeyMods.SHIFT).buttons(1).type(PointerType.TOUCH).id(3).time(5).build();
        assertEquals(a, a.toBuilder().build());
        assertEquals(a.hashCode(), a.toBuilder().build().hashCode());
        assertEquals(HostInput.pointerMove(1, 2, a), HostInput.pointerMove(1, 2, a.toBuilder().build()));
        assertEquals(HostInput.pointerMove(1, 2), HostInput.pointerMove(1, 2, PointerState.DEFAULT));
        assertThrows(IllegalArgumentException.class, () -> PointerState.builder().time(Double.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> PointerState.builder().buttons(-1).build());
        assertThrows(NullPointerException.class, () -> HostInput.pointerMove(1, 2, null));
        assertThrows(IllegalArgumentException.class, () -> HostInput.wheel(Double.NaN, 0));
    }
}
