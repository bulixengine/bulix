package io.github.bulixengine.web.forms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.EditState;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 文字の欄の選択の口（HTML §4.10.20。BX-374）: 利用者の選択とページの選択が同じもので、描画と打鍵に効く。 */
class TextControlSelectionTest {

    private static View view(String html) {
        View v = BulixEngine.html(html).size(300, 120).clearColor(0xFFFFFFFF).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLTextAreaElement area(View v) {
        return (HTMLTextAreaElement) v.window().getDocument().getElementById("t");
    }

    private static HTMLInputElement input(View v) {
        return (HTMLInputElement) v.window().getDocument().getElementById("t");
    }

    private static void send(View v, HostInput in) {
        v.input().dispatch(in).toCompletableFuture().join();
    }

    private static String range(HTMLTextAreaElement t) {
        return t.getSelectionStart() + "-" + t.getSelectionEnd() + " " + t.getSelectionDirection();
    }

    /** 利用者がキーで選んだ範囲と向きを読める。 */
    @Test
    void theUsersSelectionIsReadable() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.focus();
            send(v, HostInput.text("hello"));
            assertEquals("5-5 none", range(t));
            send(v, HostInput.keyDown("ArrowLeft", "ArrowLeft", KeyMods.SHIFT));
            send(v, HostInput.keyDown("ArrowLeft", "ArrowLeft", KeyMods.SHIFT));
            assertEquals("3-5 backward", range(t));
        }
    }

    /** ページが決めた選択に打鍵が効き、ホストの {@code EditState} も同じ範囲を答える。 */
    @Test
    void typingReplacesTheRangeSetByThePage() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("hello world");
            assertEquals("11-11 none", range(t), "値を替えると末尾");
            t.focus();
            t.setSelectionRange(0, 5);
            EditState edit = v.input().edit().orElseThrow();
            assertEquals("0-5", edit.selectionStart() + "-" + edit.selectionEnd());
            send(v, HostInput.text("bye"));
            assertEquals("bye world", t.getValue());
            assertEquals("3-3 none", range(t));
        }
    }

    /** フォーカスのある欄の選択をページが変えると、値が変わらなくても次のフレームを頼み、見た目が変わる。 */
    @Test
    void aSelectionSetByThePageIsDrawn() {
        try (View v = view("<textarea id=t style='width:200px;height:60px'></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("hello");
            t.focus();
            for (int i = 1; i <= 4; i++) v.frame(i * 16, false);
            int[] before = v.pixels().clone();
            assertTrue(v.untilNextFrameMs() > 0, "静止している");
            t.select();
            assertEquals(0, v.untilNextFrameMs(), "描き直しを頼む");
            assertTrue(v.frame(80, false));
            assertTrue(!java.util.Arrays.equals(before, v.pixels()), "選択を描く");
        }
    }

    @Test
    void rangesAreClampedAndOrdered() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("abcdef");
            t.setSelectionRange(2, 99, "backward");
            assertEquals("2-6 backward", range(t));
            t.setSelectionRange(5, 3, "forward");
            assertEquals("3-3 none", range(t), "始めが終わりを越えたら終わりに合わせる");
            t.setSelectionRange(1, 4, "forward");
            assertEquals("1-4 forward", range(t));
            t.setSelectionStart(5);
            assertEquals("5-5 none", range(t), "始めが終わりを越えたら終わりも動く");
            t.setSelectionStart(2);
            t.setSelectionEnd(4);
            assertEquals("2-4 none", range(t));
            t.setSelectionDirection("backward");
            assertEquals("2-4 backward", range(t));
            t.setValue("abcdef");
            assertEquals("2-4 backward", range(t), "同じ値なら動かない");
            t.setValue("xy");
            assertEquals("2-2 none", range(t));
        }
    }

    @Test
    void setRangeTextFollowsTheSelectionMode() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("hello world");
            t.setSelectionRange(6, 11);
            t.setRangeText("HEY", 0, 5);
            assertEquals("HEY world", t.getValue());
            assertEquals("4-9 none", range(t), "後ろの選択は同じ文字に付いたまま");
            t.setRangeText("there");
            assertEquals("HEY there", t.getValue());
            assertEquals("4-9 none", range(t));
            t.setRangeText("a", 0, 3, "select");
            assertEquals("0-1 none", range(t));
            t.setRangeText("bcd", 0, 1, "end");
            assertEquals("3-3 none", range(t));
            t.setRangeText("z", 1, 2, "start");
            assertEquals("bzd there", t.getValue());
            assertEquals("1-1 none", range(t));
            assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> t.setRangeText("x", 3, 1)).getName());
            assertThrows(IllegalArgumentException.class, () -> t.setRangeText("x", 0, 1, "middle"));
        }
    }

    /** {@code <input>} は文字の種類だけが口を持つ。 */
    @Test
    void inputsWithoutSelectableTextAnswerNull() {
        try (View v = view("<input id=t type=number value=12>")) {
            HTMLInputElement i = input(v);
            assertNull(i.getSelectionStart());
            assertNull(i.getSelectionEnd());
            assertNull(i.getSelectionDirection());
            assertEquals("InvalidStateError", assertThrows(DOMException.class, () -> i.setSelectionRange(0, 1)).getName());
            assertEquals("InvalidStateError", assertThrows(DOMException.class, () -> i.setSelectionStart(0)).getName());
            assertEquals("InvalidStateError", assertThrows(DOMException.class, () -> i.setSelectionEnd(0)).getName());
            assertEquals("InvalidStateError", assertThrows(DOMException.class, () -> i.setSelectionDirection("none")).getName());
            assertEquals("InvalidStateError", assertThrows(DOMException.class, () -> i.setRangeText("a")).getName());
            i.select(); // 投げない
            i.setType("text");
            i.setSelectionRange(0, 1, "forward");
            assertEquals("0-1 forward", i.getSelectionStart() + "-" + i.getSelectionEnd() + " " + i.getSelectionDirection());
            i.setSelectionStart(1);
            i.setSelectionEnd(2);
            i.setSelectionDirection("backward");
            assertEquals("1-2 backward", i.getSelectionStart() + "-" + i.getSelectionEnd() + " " + i.getSelectionDirection());
            i.setRangeText("9");
            i.setRangeText("8", 0, 1);
            i.setRangeText("7", 0, 0, "start");
            assertEquals("789", i.getValue());
        }
    }

    /** 変わったときだけ、仕事の終わりに 1 回ずつ知らせる。 */
    @Test
    void changesAreAnnouncedOnce() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("hello");
            v.frame(16, false);
            List<String> seen = new ArrayList<>();
            v.window().getDocument().addEventListener("select", e -> seen.add("select " + range(t)));
            v.window().getDocument().addEventListener("selectionchange", e -> seen.add("selectionchange"));
            v.post(w -> {
                t.setSelectionRange(0, 2);
                t.setSelectionRange(1, 3);
                assertEquals(List.of(), seen, "仕事の途中では送らない");
            });
            v.frame(32, false);
            assertEquals(List.of("select 1-3 none", "selectionchange"), seen);
            seen.clear();
            v.post(w -> t.setSelectionRange(1, 3));
            v.frame(48, false);
            assertEquals(List.of(), seen, "変わらなければ知らせない");
            t.focus();
            send(v, HostInput.keyDown("End", "End", 0));
            v.frame(64, false);
            assertEquals(List.of("selectionchange"), seen, "キャレットの移動は select を送らない");
        }
    }

    /** {@code input} の受け手が置いたキャレットが残る（桁区切りを足す欄など）。 */
    @Test
    void theCaretSetByAnInputListenerStays() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.addEventListener("input", e -> {
                t.setValue("[" + t.getValue().replaceAll("[\\[\\]]", "") + "]");
                t.setSelectionRange(t.getValue().length() - 1, t.getValue().length() - 1);
            });
            t.focus();
            send(v, HostInput.text("a"));
            send(v, HostInput.text("b"));
            assertEquals("[ab]", t.getValue());
            assertEquals("3-3 none", range(t));
        }
    }

    /** 取り消された削除は選択を広げない。 */
    @Test
    void aCancelledDeletionKeepsTheCaret() {
        try (View v = view("<textarea id=t></textarea>")) {
            HTMLTextAreaElement t = area(v);
            t.setValue("abc");
            t.addEventListener("beforeinput", e -> e.preventDefault());
            t.focus();
            send(v, HostInput.keyDown("Backspace", "Backspace", 0));
            assertEquals("abc", t.getValue());
            assertEquals("3-3 none", range(t));
        }
    }
}
