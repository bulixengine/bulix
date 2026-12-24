package io.github.bulixengine.common.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLDialogElement;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@code data-list} の行の入れ替え（M6a-10）: 残る行は文書から外れず、利用者がそこでしていたことが続く。 */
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
}
