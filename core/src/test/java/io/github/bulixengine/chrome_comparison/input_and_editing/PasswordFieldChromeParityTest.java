package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.form.HTMLInputElement;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/**
 * パスワードの欄の、伏せ字の数・キー・押下・ドラッグ・変換・種類の切り替えを、実機の Chrome の表（{@code chrome_comparison/controls/chrome-password.txt}。
 * {@code scripts/chrome-recordings/password-field.mjs} が書く）と突き合わせる（BX-410）。
 *
 * <p>何が壊れていたか: 描く側も編集の側も、欄の種類が {@code password} かを見ず、打った文字がそのまま見えた。語の移動は語の切れ目を、ダブルクリックは語の範囲を、
 * ドラッグは中身を、それぞれ教えていた。</p>
 *
 * <p>残る違い: Chrome は、引けないのに {@code dragstart} だけを送る（中身は伏せ字。続く {@code drag} も {@code dragend} も無い）。エンジンは送らない。ほかは {@link #KNOWN}。</p>
 */
class PasswordFieldChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/controls/chrome-password.txt");
    private static final String STYLE = "body{margin:0}input{display:block;box-sizing:border-box;width:300px;height:30px;margin:0;padding:4px;border:1px solid;font:16px Arial}";

    /** Chrome と違う行と、エンジンの結果。 */
    private static final Map<String, String> KNOWN = Map.of(
            // 結合した文字の後ろで変換を始めると、Chrome は、前の値の結合した分を消す（エンジンは値を変えない）
            "e\u0301xe\u0301\tcompose 5 \u304B\u306A", "5 \"e\u0301xe\u0301\u304B\u306A\" 7,7",
            "\u6F22\u5B57\u304B\u3099\tcompose 4 \u304B\u306A", "5 \"\u6F22\u5B57\u304B\u3099\u304B\u306A\" 6,6",
            "\u1112\u1161\u11AB\tcompose 3 \u304B\u306A", "3 \"\u1112\u1161\u11AB\u304B\u306A\" 5,5");

    @Test
    void theNumberOfMarksMatchesChrome() throws IOException {
        compare(op -> op.equals("marks"), 13);
    }

    @Test
    void keysMatchChrome() throws IOException {
        compare(op -> op.startsWith("keys "), 200);
    }

    @Test
    void typingAndComposingMatchChrome() throws IOException {
        compare(op -> op.startsWith("type ") || op.startsWith("compose "), 50);
    }

    @Test
    void pressingMatchesChrome() throws IOException {
        compare(op -> op.startsWith("press ") || op.startsWith("click "), 36);
    }

    @Test
    void draggingMatchesChrome() throws IOException {
        compare(op -> op.equals("drag") || op.equals("drop"), 24);
    }

    @Test
    void switchingTheTypeMatchesChrome() throws IOException {
        compare(op -> op.startsWith("switch "), 3);
    }

    private static void compare(Predicate<String> which, int atLeast) throws IOException {
        List<String> wrong = new ArrayList<>();
        int cases = 0;
        for (String line : Files.readString(TABLE).replace("\r", "").split("\n")) {
            if (line.startsWith("#")) continue;
            String[] row = line.split("\t", -1);
            if (!which.test(row[2])) continue;
            cases++;
            String value = row[1].substring(1, row[1].length() - 1);
            String chrome = KNOWN.getOrDefault(value + "\t" + row[2], row[3].replaceAll(" dragstart:\u2022*$", "")), ours = run(row[0], value, row[2], chrome);
            if (!ours.equals(chrome)) wrong.add(row[1] + " " + row[2] + "\n    Chrome " + chrome + "\n    今     " + ours);
        }
        assertTrue(cases >= atLeast, "表の件数が少ない: " + cases);
        assertEquals("", String.join("\n", wrong), wrong.size() + " / " + cases);
    }

    /** 欄 {@code t} と、下の文字の欄 {@code u} のある頁。 */
    private static final class Page implements AutoCloseable {
        final View view;
        final Document d;
        final HTMLInputElement t, u;
        private double now;

        Page(String type, String value) {
            view = BulixEngine.html("<!DOCTYPE html><style>" + STYLE + "</style><input id=t type=" + type + "><input id=u value=XY>").size(400, 200).manualTime().build();
            d = view.window().getDocument();
            t = (HTMLInputElement) d.getElementById("t");
            u = (HTMLInputElement) d.getElementById("u");
            t.setValue(value);
            frame();
        }

        void frame() { view.frame(now += 1000, true); } // 押下の間を空ける（続けて押した数に入らない）

        void select(int from, int to) {
            t.focus();
            t.setSelectionRange(from, to);
            frame();
        }

        /** 位置 {@code at} のキャレットの x。 */
        double x(int at) {
            select(at, at);
            return view.input().edit().orElseThrow().caret().getX();
        }

        String range() { return t.getSelectionStart() + "," + t.getSelectionEnd(); }

        String state() { return "\"" + t.getValue() + "\" " + range(); }

        /** 描いている伏せ字の数（伏せ字でない文字を描いていれば -1）。 */
        int marks() {
            for (var item : TestItems.absolute(TestItems.of(view))) if (item.text() != null && item.y() < 20 && !item.text().isEmpty()) return item.text().matches("\u2022+") ? item.text().length() : -1;
            return 0;
        }

        void move(double x, double y) { view.input().dispatch(HostInput.pointerMove(x, y)); }

        void button(boolean down) { view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, down)); }

        void click(double x, int times) {
            move(x, 15);
            for (int i = 0; i < times; i++) {
                button(true);
                button(false);
            }
            frame();
        }

        /** 今の点から {@code (x, y)} へ引いて放す。 */
        void pull(double x, double y) {
            button(true);
            for (int i = 1; i <= 4; i++) {
                move(9 + (x - 9) * i / 4, 30 + (y - 30) * i / 4);
                view.frame(now += 50, true);
            }
            button(false);
            frame();
        }

        @Override public void close() { view.close(); }
    }

    /** 結果の書き方は道具と同じ。{@code chrome} は、変換の途中の伏せ字の数を、同じ数の {@code •} を持つ文字の欄と画素で比べるために読む。 */
    private static String run(String type, String value, String op, String chrome) {
        String[] args = op.split(" ");
        try (Page p = new Page(type, value)) {
            switch (args[0]) {
                case "marks" -> { return "" + p.marks(); }
                case "keys" -> {
                    int at = Integer.parseInt(args[1]);
                    p.select(at, at);
                    List<String> seen = new ArrayList<>();
                    for (String key : args[2].split(",")) {
                        press(p.view, key);
                        p.frame();
                        seen.add(p.state());
                    }
                    return String.join(" / ", seen);
                }
                case "press" -> {
                    double x0 = p.x(0), w = (p.x(value.length()) - x0) / p.marks();
                    List<String> seen = new ArrayList<>();
                    for (String u : args[1].split(",")) {
                        p.click(x0 + Double.parseDouble(u) * w, 1);
                        seen.add(p.range());
                    }
                    return String.join(" / ", seen);
                }
                case "click" -> {
                    p.click(8, Integer.parseInt(args[1]));
                    return p.range();
                }
                case "type" -> {
                    int at = Integer.parseInt(args[1]);
                    p.select(at, at);
                    p.view.input().dispatch(HostInput.text(args[2]));
                    p.frame();
                    return p.state() + " " + p.marks();
                }
                case "compose" -> { return compose(p, Integer.parseInt(args[1]), args[2], Integer.parseInt(chrome.split(" ")[0])); }
                case "drag" -> {
                    p.select(0, value.length());
                    p.move(9, 15);
                    p.pull(101, 45);
                    return p.state() + " " + p.u.getValue();
                }
                case "drop" -> {
                    p.u.focus();
                    p.u.select();
                    p.frame();
                    p.move(9, 45);
                    p.pull(5, 15);
                    return p.state() + " " + p.u.getValue();
                }
                default -> {
                    p.select(1, 3);
                    p.t.setType(args[1]);
                    p.frame();
                    int marks = args[1].equals("password") ? value.length() : -1;
                    assertEquals(marks, p.marks(), op);
                    return p.state() + " " + p.d.getActiveElement().getId();
                }
            }
        }
    }

    /** 変換の途中の絵が、伏せ字と同じ数の {@code •} の文字の欄に、{@code •} を変換している絵と同じなら {@code marks} と答える。 */
    private static String compose(Page p, int at, String s, int marks) {
        p.select(at, at);
        p.view.input().dispatch(HostInput.compositionStart());
        p.view.input().dispatch(HostInput.compositionUpdate(s, s.length()));
        p.frame();
        boolean same;
        try (Page twin = new Page("text", "\u2022".repeat(marks - s.length()))) {
            int where = at == 0 ? 0 : marks - s.length();
            twin.select(where, where);
            twin.view.input().dispatch(HostInput.compositionStart());
            twin.view.input().dispatch(HostInput.compositionUpdate("\u2022".repeat(s.length()), s.length()));
            twin.frame();
            same = Arrays.equals(p.view.pixels(), twin.view.pixels());
        }
        p.view.input().dispatch(HostInput.compositionEnd(s));
        p.frame();
        return (same ? "" + marks : "違う絵") + " " + p.state();
    }

    private static void press(View view, String key) {
        int mods = key.contains("Shift+") ? KeyMods.SHIFT : 0;
        if (key.contains("Control+")) mods |= KeyMods.CONTROL;
        String name = key.substring(key.lastIndexOf('+') + 1);
        view.input().dispatch(HostInput.key(true, name, name, mods, false));
        view.input().dispatch(HostInput.key(false, name, name, mods, false));
    }
}
