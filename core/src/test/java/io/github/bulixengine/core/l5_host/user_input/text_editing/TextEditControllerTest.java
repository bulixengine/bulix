package io.github.bulixengine.core.l5_host.user_input.text_editing;

import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-246A: テキスト欄の編集の部品 {@link TextEditController}（スタンドアロンのビューと MOD の画面・世界の面が同じものを使う）を、ビューと
 * {@link UiInput} だけで確かめる。ホストに依らない約束（値は DOM へ書く・{@code beforeinput} で止まる・読み取り専用・外から変わった値へ
 * キャレットを寄せる・押下の数え）。
 */
class TextEditControllerTest {
    private static final String HTML = "<html><body style='margin:0'>"
            + "<input id='a' type='text' value='hello world' style='position:absolute;left:0;top:0;width:200px;height:24px;font-size:16px'>"
            + "<input id='ro' type='text' value='fixed' readonly style='position:absolute;left:0;top:40px;width:200px;height:24px'>"
            + "<textarea id='t' style='position:absolute;left:0;top:80px;width:200px;height:80px'>one two\nthree</textarea>"
            + "<div id='d'>not a field</div></body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("text-edit");
        v.loadLocalHtml(HTML, 320, 240);
        return v;
    }

    @Test
    void typingAndKeysWriteTheValueToTheDomAndMoveTheCaret() {
        try (EngineView v = view()) {
            TextEditController edit = new UiInput(v).textEdit();
            HtmlNode a = v.findNode("a");
            assertEquals(11, edit.state(a).caret(), "まだ編集していなければ末尾");
            int before = edit.version();

            assertTrue(edit.type(a, "!"));
            assertEquals("hello world!", a.getAttribute("value"));
            assertEquals(12, edit.state(a).caret());
            assertTrue(edit.version() > before, "描き直しの合図が増える");

            assertTrue(edit.key(a, KeyCodes.HOME, 0));
            assertEquals(0, edit.state(a).caret());
            assertTrue(edit.key(a, KeyCodes.DELETE, 0));
            assertEquals("ello world!", a.getAttribute("value"));
            assertFalse(edit.key(a, KeyCodes.F12, 0), "編集のキーでなければ使わない");
            assertFalse(edit.typeCodePoint(a, 0x07), "制御文字は入れない");
        }
    }

    @Test
    void beforeInputCanCancelAndReadonlyFieldsDoNotChange() {
        try (EngineView v = view()) {
            TextEditController edit = new UiInput(v).textEdit();
            HtmlNode a = v.findNode("a");
            a.addEventListener("beforeinput", e -> e.preventDefault());
            assertFalse(edit.type(a, "x"), "beforeinput が止めた");
            assertEquals("hello world", a.getAttribute("value"));
            assertEquals(11, edit.state(a).caret(), "止まったらキャレットも動かない");

            HtmlNode ro = v.findNode("ro");
            assertFalse(edit.type(ro, "x"));
            assertEquals("fixed", ro.getAttribute("value"));

            HtmlNode d = v.findNode("d");
            assertFalse(edit.type(d, "x"), "文字の欄でなければ編集しない");
        }
    }

    @Test
    void caretFollowsAValueChangedFromOutside() {
        try (EngineView v = view()) {
            TextEditController edit = new UiInput(v).textEdit();
            HtmlNode a = v.findNode("a");
            edit.placeCaret(a, 11, false);
            a.setAttribute("value", "hi"); // スクリプト・サーバーが値を短くした
            assertEquals(2, edit.state(a).caret(), "キャレットを値の長さへ寄せる");
        }
    }

    @Test
    void repeatedPressesSelectTheWordThenTheLine() {
        try (EngineView v = view()) {
            Clock.Manual clock = new Clock.Manual();
            TextEditController edit = new UiInput(v).textEdit();
            edit.clickClock(clock::millis);
            HtmlNode t = v.findNode("t");
            var loc = v.locate(t);
            assertNotNull(loc);
            double x = loc.x() + 6, y = loc.y() + 6; // 1 行目の先頭の語（"one"）の上

            edit.press(t, x, y);
            assertFalse(edit.state(t).hasSelection(), "1 回目はキャレットを置くだけ");
            clock.advanceMillis(100);
            edit.press(t, x, y);
            String value = TextControls.value(t);
            var st = edit.state(t);
            assertEquals("one", value.substring(st.start(), st.end()), "2 回目は語を選ぶ");
            clock.advanceMillis(100);
            edit.press(t, x, y);
            st = edit.state(t);
            assertEquals("one two", value.substring(st.start(), st.end()).replace("\n", ""), "3 回目は行を選ぶ");
            clock.advanceMillis(1000);
            edit.press(t, x, y);
            assertFalse(edit.state(t).hasSelection(), "間が空けば 1 回目に戻る");
        }
    }
}
