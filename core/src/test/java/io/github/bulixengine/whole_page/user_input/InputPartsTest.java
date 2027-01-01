package io.github.bulixengine.whole_page.user_input;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.popup_controls.SelectController;
import io.github.bulixengine.core.l5_host.user_input.popup_controls.SelectPopup;
import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-246B: 入力の部品のうち、{@code <select>} の一覧（{@link SelectController}）と入力の行き先（{@link InputFocus}。フォーカスの移動）を、ビューと {@link UiInput} だけで確かめる。スタンドアロンのビューと MOD の画面が同じ部品を使う。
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
}
