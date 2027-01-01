package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * {@code <textarea>} の折り返した行の上の、点の当たり・キーの移動・打った後のスクロールを、実機の Chrome で測った表（{@code chrome_comparison/contenteditable/chrome-textarea.txt}。
 * {@code scripts/chrome-recordings/textarea-keys.mjs} が書く）と、公開 API だけで照合する（BX-345 ⑳）。
 */
class TextareaChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/contenteditable/chrome-textarea.txt");
    private static final Path AHEM = Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf");
    private static final String STYLE = "body{margin:0}textarea{display:block;box-sizing:content-box;margin:0;border:0;padding:0;width:70px;height:60px;font:10px/10px Ahem;"
            + "resize:none;scrollbar-width:none}";

    /** Chrome に合わせない行: 真ん中揃えの短い行から Shift を押して上がると、2 回目は桁を保たずに行の始めへ行く（Shift の無い移動は、桁を保って 3 へ行く）。 */
    private static final String CHROME_QUIRK = "center | walk@11 Shift+ArrowUp 3";

    private record Row(String name, String attributes, String text, String op, String result) { }

    @Test
    void clicksLandLikeChrome() throws IOException {
        check("hit ", 600);
    }

    @Test
    void keysMoveLikeChrome() throws IOException {
        check("walk@", 1000);
        check("keys ", 60);
    }

    @Test
    void typingKeepsTheCaretInSight() throws IOException {
        check("type@", 30);
    }

    private static void check(String kind, int atLeast) throws IOException {
        List<String> failures = new ArrayList<>();
        Map<String, Integer> byName = new TreeMap<>();
        int rows = 0;
        for (String line : Files.readAllLines(TABLE)) {
            if (line.startsWith("#")) continue;
            String[] c = line.split("\t", -1);
            Row r = new Row(c[0], c[1], c[2].substring(1, c[2].length() - 1).replace("\\n", "\n").replace("\\t", "\t"), c[3], c[4]);
            if (!r.op.startsWith(kind)) continue;
            rows++;
            String actual = run(r);
            if (same(r, actual)) continue;
            if (CHROME_QUIRK.equals(r.name + " | " + r.op)) {
                assertEquals("11->8 11->3 11->0", actual);
                continue;
            }
            failures.add(r.name + " | " + r.op + " | Chrome " + r.result + " | " + actual);
            byName.merge(r.name, 1, Integer::sum);
        }
        assertTrue(rows >= atLeast, "表の行が少ない: " + rows);
        assertEquals(0, failures.size(), rows + " 行のうち " + failures.size() + " 行が違う " + byName + "\n" + String.join("\n", failures));
    }

    /** スクロールの位置だけは、キャレットの幅の置き方の 1px の差を許す。 */
    private static boolean same(Row r, String actual) {
        if (!r.op.startsWith("type@")) return r.result.equals(actual);
        String[] want = r.result.split("[ ,]"), got = actual.split("[ ,]");
        for (int i = 0; i < want.length; i++) if (Math.abs(Double.parseDouble(want[i]) - Double.parseDouble(got[i])) > 1) return false;
        return want.length == got.length;
    }

    private static String run(Row r) {
        try (View view = BulixEngine.html("<!DOCTYPE html><style>" + STYLE + "</style><div style='padding:20px'><textarea " + r.attributes + ">"
                + (r.text.startsWith("\n") ? "\n" : "") + r.text + "</textarea></div>").font("Ahem", AHEM).size(400, 300).manualTime().build()) {
            view.frame(0, true);
            HTMLTextAreaElement area = (HTMLTextAreaElement) view.window().getDocument().querySelector("textarea");
            assertEquals(r.text, area.getValue());
            String[] op = r.op.split(" ", 2);
            int at = op[0].contains("@") ? Integer.parseInt(op[0].substring(op[0].indexOf('@') + 1)) : 0;
            area.focus();
            area.setSelectionRange(at, at);
            List<String> seen = new ArrayList<>();
            if (op[0].equals("hit")) {
                String[] p = op[1].split(",");
                view.input().dispatch(HostInput.pointerMove(20 + Double.parseDouble(p[0]), 20 + Double.parseDouble(p[1])));
                view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                seen.add(selection(area));
            } else if (op[0].equals("keys")) {
                for (String key : op[1].split(",")) seen.add(press(view, area, key, 0));
            } else if (op[0].startsWith("walk")) {
                String[] k = op[1].split(" ");
                int mods = k[0].startsWith("Shift+") ? KeyMods.SHIFT : k[0].startsWith("Control+") ? KeyMods.CONTROL : 0;
                for (int i = Integer.parseInt(k[1]); i > 0; i--) seen.add(press(view, area, k[0].substring(k[0].indexOf('+') + 1), mods));
            } else {
                for (String typed : new String[] {"x", "yyyy zz", "w ww www wwww"}) {
                    view.input().dispatch(HostInput.text(typed));
                    seen.add(area.getScrollLeft() + "," + area.getScrollTop() + "," + area.getScrollWidth() + "," + area.getScrollHeight());
                }
            }
            return String.join(" ", seen);
        }
    }

    private static String press(View view, HTMLTextAreaElement area, String key, int mods) {
        view.input().dispatch(HostInput.keyDown(key, key, mods));
        view.input().dispatch(HostInput.keyUp(key, key, mods));
        return selection(area);
    }

    private static String selection(HTMLTextAreaElement area) {
        int start = area.getSelectionStart(), end = area.getSelectionEnd();
        return start == end ? "" + start : area.getSelectionDirection().equals("backward") ? end + "->" + start : start + "->" + end;
    }
}
