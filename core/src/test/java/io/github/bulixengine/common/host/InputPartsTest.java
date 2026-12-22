package io.github.bulixengine.common.host;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.input.InputFocus;
import io.github.bulixengine.common.input.SelectController;
import io.github.bulixengine.common.input.SelectPopup;
import io.github.bulixengine.common.input.UiInput;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4-3b: 入力の部品のうち、{@code <select>} の一覧（{@link SelectController}）と入力の行き先（{@link InputFocus}。フォーカスの移動と
 * ポインタの捕捉）を、ビューと {@link UiInput} だけで確かめる。スタンドアロンのビューと MOD の画面が同じ部品を使う。
 */
class InputPartsTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<select id='s' style='position:absolute;left:10px;top:10px;width:120px;height:24px'>"
            + "<option value='a'>A</option><option value='b'>B</option><option value='c' disabled>C</option></select>"
            + "<button id='b1' style='position:absolute;left:10px;top:120px;width:80px;height:24px'>one</button>"
            + "<button id='b2' style='position:absolute;left:100px;top:120px;width:80px;height:24px'>two</button>"
            + "</body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("input-parts");
        v.loadLocalHtml(HTML, 320, 240);
        return v;
    }

    @Test
    void selectOpensChoosesAndFiresChangeOnlyWhenTheValueChanges() {
        try (EngineView v = view()) {
            UiInput input = new UiInput(v);
            SelectController select = input.select();
            HtmlNode s = v.findNode("s");
            List<String> events = new ArrayList<>();
            s.addEventListener("change", e -> events.add("change"));
            List<String> chosen = new ArrayList<>();

            assertTrue(select.open(s));
            assertEquals("s", select.openSelectId());
            int y1 = select.popup().y() + 1 + SelectPopup.ROW_HEIGHT + SelectPopup.ROW_HEIGHT / 2; // 2 行目（B）
            assertTrue(select.contains(20, y1));
            assertTrue(select.press(20, y1, (owner, value) -> chosen.add(owner.key() + "=" + value)), "一覧の中の押下は解放も使う");
            assertFalse(select.isOpen());
            assertEquals("b", s.getAttribute("value"));
            assertEquals(List.of("change"), events);
            assertEquals(List.of("s=b"), chosen);

            assertTrue(select.open(s));
            assertTrue(select.key(KeyCodes.ENTER, (owner, value) -> chosen.add("again")), "同じ値を選び直す");
            assertEquals(List.of("change"), events, "値が変わらなければ change を送らない");
            assertEquals(List.of("s=b"), chosen);
        }
    }

    @Test
    void selectKeysAndPressesOutsideCloseTheList() {
        try (EngineView v = view()) {
            SelectController select = new UiInput(v).select();
            HtmlNode s = v.findNode("s");
            assertTrue(select.open(s));
            OverlayOps out = new OverlayOps();
            select.overlay(out);
            assertNotEquals(0, out.build().count(), "開いている一覧を重ね描きに足す");

            int before = select.popup().highlightedIndex();
            assertTrue(select.key(KeyCodes.DOWN, null));
            assertNotEquals(before, select.popup().highlightedIndex());
            assertFalse(select.key(KeyCodes.TAB, null), "Tab は閉じるだけで、続けてフォーカスを移す");
            assertFalse(select.isOpen());

            assertTrue(select.open(s));
            var loc = v.locate(s);
            assertTrue(select.press(loc.x() + 5, loc.y() + 5, null), "持ち主の select の上の押下は閉じるだけ（開き直さない）");
            assertFalse(select.isOpen());

            assertTrue(select.open(s));
            assertFalse(select.press(300, 230, null), "何も無い所の押下は閉じて、文書へ渡す");
            assertFalse(select.isOpen());
            assertEquals("a", s.getAttributeOr("value", "a"));
        }
    }

    @Test
    void focusMovesByTabSpatialAndPress() {
        try (EngineView v = view()) {
            InputFocus focus = new UiInput(v).focus();
            assertNull(focus.focused());
            assertEquals("s", focus.next(1).key());
            assertEquals("b1", focus.next(1).key());
            assertEquals("b2", focus.spatial(KeyCodes.RIGHT).key(), "十字キーの右の候補へ");
            assertEquals("b1", focus.next(-1).key());
            assertSame(v.findNode("b2"), focus.press(v.findNode("b2")));
            assertNull(focus.press(v.rootNode()), "フォーカスできない所を押すとフォーカスを外す");
            assertNull(focus.focused());
        }
    }

    @Test
    void capturedPointerGetsRelativeMovesAndEscapeReleasesIt() {
        try (EngineView v = view()) {
            InputFocus focus = new UiInput(v).focus();
            List<String> log = new ArrayList<>();
            assertFalse(focus.pointerMoved(5, 5), "捕捉していなければ文書へ");
            focus.capturePointer(new InputFocus.PointerCapture() {
                @Override public void moved(double dx, double dy) { log.add("move " + (int) dx + "," + (int) dy); }
                @Override public void button(int b, boolean down) { log.add("button " + b + " " + down); }
                @Override public boolean key(int key, int mods, boolean down) { log.add("key " + key); return key == KeyCodes.A; }
                @Override public void released() { log.add("released"); }
            });
            assertTrue(focus.pointerCaptured());
            assertTrue(focus.pointerMoved(100, 50));
            assertTrue(focus.pointerMoved(110, 45));
            assertTrue(focus.pointerButton(0, true));
            assertTrue(focus.key(KeyCodes.A, 0, true), "受け手が使ったキー");
            assertFalse(focus.key(KeyCodes.F12, 0, true), "受け手が使わないキーは文書へ");
            assertTrue(focus.key(KeyCodes.ESCAPE, 0, true), "Esc は捕捉を放す");
            assertFalse(focus.pointerCaptured());
            assertEquals(List.of("move 0,0", "move 10,-5", "button 0 true", "key " + KeyCodes.A, "key " + KeyCodes.F12, "released"), log);
        }
    }

    @Test
    void standaloneViewDoesNotHoverOrClickWhileThePointerIsCaptured() {
        String html = "<html><head><style>#b{width:100px;height:40px;background:#000}#b:hover{background:#fff}</style></head>"
                + "<body style='margin:0'><button id='b' onclick='x'>b</button></body></html>";
        try (StandaloneHost v = new StandaloneHost(html, 200, 100, FontResolver.FALLBACK)) {
            List<String> clicks = new ArrayList<>();
            v.root().getNodeById("b").addEventListener("click", e -> clicks.add("click"));
            List<String> moves = new ArrayList<>();
            v.input().focus().capturePointer((dx, dy) -> moves.add(dx + "," + dy));
            v.mouseMove(20, 20);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertEquals("", v.focusedId());
            assertNull(v.ui().interactionState().hoveredNode(), "捕捉している間は文書のホバーへ渡さない");
            assertTrue(clicks.isEmpty(), "捕捉している間は文書の押下・クリックへ渡さない");
            assertEquals(1, moves.size());

            v.keyDown(KeyCodes.ESCAPE, 0); // 捕捉を放す
            v.mouseMove(20, 21);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertNotNull(v.ui().interactionState().hoveredNode(), "放した後はホバーする");
            assertEquals(List.of("click"), clicks);
        }
    }
}
