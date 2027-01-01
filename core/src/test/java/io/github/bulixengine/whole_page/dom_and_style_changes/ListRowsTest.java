package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@code data-list} の行の入れ替え（BX-382）: 残る行は文書から外れず、利用者がそこでしていたことが続く。 */
class ListRowsTest {
    private static final String PAGE = "<style>input:focus{color:red}</style><ul data-list=rows><template><li><input value=n title='{{name}}'><dialog>x</dialog></li></template></ul>";

    private static List<Map<String, String>> rows(String... ids) {
        return java.util.Arrays.stream(ids).map(id -> Map.of("id", id, "name", "n" + id)).toList();
    }

    private static View view() {
        View v = BulixEngine.html(PAGE).size(300, 200).manualTime().build();
        v.state().setList("rows", rows("1", "2", "3"));
        v.frame(0, true);
        return v;
    }

    private static HTMLInputElement input(View v, int row) {
        return (HTMLInputElement) v.window().getDocument().querySelectorAll("input").item(row);
    }

    @Test
    void aRowThatStaysKeepsItsFocusAndWhatWasTyped() {
        try (View v = view()) {
            Document d = v.window().getDocument();
            HTMLInputElement two = input(v, 1);
            two.focus();
            two.setSelectionRange(1, 1);
            v.input().dispatch(HostInput.text("A"));
            v.state().setList("rows", rows("3", "2", "4"));
            v.frame(16, true);
            assertSame(two, input(v, 1));
            assertSame(two, d.getActiveElement());
            assertTrue(two.matches(":focus"), "フォーカスの見た目も残る");
            v.input().dispatch(HostInput.text("B"));
            assertEquals("nAB", two.getValue());
        }
    }

    @Test
    void anOpenDialogInARowThatStaysStaysOpen() {
        try (View v = view()) {
            HTMLDialogElement dialog = (HTMLDialogElement) v.window().getDocument().querySelectorAll("dialog").item(1);
            dialog.showModal();
            v.frame(16, true);
            v.state().setList("rows", rows("2", "1"));
            v.frame(32, true);
            assertTrue(dialog.isConnected() && dialog.matches(":modal"));
            v.state().setList("rows", rows("1"));
            v.frame(48, true);
            assertFalse(dialog.isConnected() || dialog.matches(":modal"), "消えた行のダイアログは Top Layer から出る");
        }
    }

    @Test
    void aRemovedRowLosesTheFocus() {
        try (View v = view()) {
            Document d = v.window().getDocument();
            HTMLInputElement two = input(v, 1);
            two.focus();
            v.state().setList("rows", rows("1", "3"));
            v.frame(16, true);
            assertFalse(two.isConnected());
            assertSame(d.getBody(), d.getActiveElement());
            v.input().dispatch(HostInput.text("x"));
            assertEquals("n", two.getValue(), "外れた欄には入らない");
        }
    }

    // ---- 行の並べ替えと選択（BX-386）

    private static final String TEXT_ROWS = "<ul data-list=rows><template><li>{{name}}</li></template></ul>";

    /** {@code before} の行の {@code a} の {@code from} 文字目から {@code b} の {@code to} 文字目までを選び、{@code after} の並びにする。 */
    private static View selected(String before, String a, int from, String b, int to, String after) {
        View v = BulixEngine.html(TEXT_ROWS).size(300, 400).manualTime().build();
        v.state().setList("rows", rows(before.split("")));
        v.frame(0, true);
        v.window().getDocument().getSelection().setBaseAndExtent(text(v, a), from, text(v, b), to);
        v.state().setList("rows", rows(after.split("")));
        v.frame(16, true);
        return v;
    }

    private static Node text(View v, String id) {
        NodeList all = v.window().getDocument().querySelectorAll("li");
        for (int i = 0; i < all.getLength(); i++) if (all.item(i).getTextContent().equals("n" + id)) return all.item(i).getFirstChild();
        throw new AssertionError("行 " + id + " が無い");
    }

    private static String rowsOf(View v) {
        NodeList all = v.window().getDocument().querySelectorAll("li");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < all.getLength(); i++) out.append(i > 0 ? " " : "").append(all.item(i).getTextContent());
        return out.toString();
    }

    /** 選んだ文字（行の区切りは空白に）と、それを消した後の行。 */
    private static String cut(View v) {
        try (v) {
            Selection s = v.window().getDocument().getSelection();
            String was = s.toString().replaceAll("\\s+", " ").trim(), range = s.getRangeAt(0).toString();
            assertEquals(was.replace(" ", ""), range, "範囲の文字と選択の文字");
            s.deleteFromDocument();
            return was + " | " + rowsOf(v);
        }
    }

    @Test
    void theSelectionStaysInsideTheSelectedRowsWhenTheRowsAreReordered() {
        assertEquals("n | n4 3 n2 n1", cut(selected("1234", "2", 1, "3", 1, "4321")), "逆順: 動かない行は選択の終わりの行。始まりはその前へ出る");
        assertEquals("2 n | n4 n1 n 3", cut(selected("1234", "2", 1, "3", 1, "4123")), "巡回: 選んだ 2 行の順は変わらない");
        assertEquals("2 n1 n3 | n4 n ", cut(selected("1234", "2", 1, "3", 2, "4213")), "選んだ行の間へ来た行は、選択に入る");
        assertEquals("n3 n | n5 n1 4 n2", cut(selected("12345", "2", 1, "4", 1, "51342")), "始まりの行が後ろへ動く: 間の行は選んだまま");
    }

    @Test
    void theCaretStaysInTheRowThatMoves() {
        try (View v = selected("12345", "2", 1, "2", 1, "13452")) {
            Selection s = v.window().getDocument().getSelection();
            assertSame(text(v, "2"), s.getAnchorNode());
            assertEquals(1, s.getAnchorOffset());
            assertTrue(s.isCollapsed());
        }
    }

    @Test
    void aSelectionOfWholeRowsKeepsToThoseRows() {
        try (View v = BulixEngine.html(TEXT_ROWS).size(300, 400).manualTime().build()) {
            v.state().setList("rows", rows("1", "2", "3", "4"));
            v.frame(0, true);
            Document d = v.window().getDocument();
            Element list = d.querySelector("ul");
            Range r = d.createRange();
            r.setStartBefore(text(v, "2").getParentNode());
            r.setEndAfter(text(v, "3").getParentNode());
            d.getSelection().addRange(r);
            v.state().setList("rows", rows("4", "2", "3", "1"));
            v.frame(16, true);
            assertEquals("n2n3", r.toString());
            v.state().setList("rows", rows("1", "3", "2", "4"));
            v.frame(32, true);
            assertEquals("n3", r.toString(), "選んだ 2 行が入れ替わった: 動かない側の行だけ");
            assertSame(list, r.getStartContainer());
        }
    }

    /** 並べ替え・増減を乱数で重ねても、範囲は始まり ≤ 終わりのまま、文書の中を指す。 */
    @Test
    void rangesStayOrderedThroughRandomReorders() {
        java.util.Random rnd = new java.util.Random(11);
        try (View v = BulixEngine.html(TEXT_ROWS).size(300, 400).manualTime().build()) {
            java.util.List<String> ids = new java.util.ArrayList<>(List.of("0", "1", "2", "3", "4", "5", "6", "7"));
            v.state().setList("rows", rows(ids.toArray(String[]::new)));
            v.frame(0, true);
            Document d = v.window().getDocument();
            Element list = d.querySelector("ul");
            for (int step = 0; step < 300; step++) {
                java.util.List<Range> ranges = new java.util.ArrayList<>();
                for (int k = 0; k < 4; k++) {
                    Range r = d.createRange();
                    int n = ids.size();
                    int a = rnd.nextInt(n), b = a + rnd.nextInt(n - a);
                    if (rnd.nextBoolean()) r.setStart(text(v, ids.get(a)), rnd.nextInt(2));
                    else r.setStartBefore(text(v, ids.get(a)).getParentNode());
                    if (rnd.nextBoolean()) r.setEnd(text(v, ids.get(b)), 1 + rnd.nextInt(2));
                    else r.setEndAfter(text(v, ids.get(b)).getParentNode());
                    ranges.add(r);
                }
                d.getSelection().removeAllRanges();
                d.getSelection().addRange(ranges.get(0));
                java.util.Collections.shuffle(ids, rnd);
                if (rnd.nextInt(3) == 0 && ids.size() > 3) ids.remove(rnd.nextInt(ids.size()));
                if (rnd.nextInt(3) == 0) ids.add(rnd.nextInt(ids.size() + 1), "s" + step);
                v.state().setList("rows", rows(ids.toArray(String[]::new)));
                v.window().getDocument().getDocumentElement().getBoundingClientRect(); // 状態の値を書かせる
                v.frame(16 * (step + 1), true);
                for (Range r : ranges) {
                    assertTrue(list.contains(r.getStartContainer()) && list.contains(r.getEndContainer()), "手 " + step);
                    Range start = r.cloneRange(), end = r.cloneRange();
                    start.collapse(true);
                    end.collapse(false);
                    assertTrue(start.compareBoundaryPoints(Range.START_TO_START, end) <= 0, "手 " + step);
                    assertTrue(r.getEndOffset() <= (r.getEndContainer() == list ? list.getChildNodes().getLength() : 9), "手 " + step);
                }
            }
        }
    }
}
