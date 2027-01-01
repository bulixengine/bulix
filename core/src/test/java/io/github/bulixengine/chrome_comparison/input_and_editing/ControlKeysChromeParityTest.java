package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.ValidityState;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * つまみ・ラジオボタン・数の欄の、値の読み書き・キー・ドラッグ・{@code Tab} を、実機の Chrome の表（{@code chrome_comparison/controls/chrome-keys.txt}。
 * {@code scripts/chrome-recordings/control-keys.mjs} が書く）と突き合わせる（BX-402）。
 *
 * <p>何が壊れていたか: 矢印は、つまみとラジオボタンの値を変えずに隣の部品へ移り、数の欄では何もしなかった。{@code Tab} はラジオボタンに 1 つずつ
 * 止まった。つまみを引くと {@code step} を見ずに整数へ丸め、{@code value} の無いつまみの値は空文字だった。</p>
 *
 * <p>Chrome は {@code 1500} を {@code 1.5e+3} のように書くことがある。HTML の決まり（数の最良の表現 = JavaScript の数の文字）は {@code 1500} なので、
 * 比べる前に Chrome の側を直す。残る違いは {@link #KNOWN} と {@link #hidden} だけ（計画書の「分かっている制限」）。</p>
 */
class ControlKeysChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/controls/chrome-keys.txt");
    private static final String STYLE = "body{margin:0;font:16px sans-serif}input{margin:0}input[type=range]{display:block;width:216px;height:20px}input.v{width:20px;height:216px}";
    private static final Pattern EXPONENT = Pattern.compile("(?<![\\w.])-?\\d+(?:\\.\\d+)?e\\+\\d+");

    private static final String UNCHECKED = "<input id=a type=radio name=g><input id=b type=radio name=g><input id=c type=radio name=g>";
    private static final String CROSSED = "<input id=a type=radio name=g><input id=x type=radio name=h><input id=b type=radio name=g>"
            + "<input id=y type=radio name=h><input id=c type=radio name=g>";

    /** Chrome と違う行と、エンジンの結果。 */
    private static final Map<String, String> KNOWN = Map.of(
            // 組のどれも選ばれていないとき、Chrome は前にいたボタンへ戻る。エンジンは覚えず、入る側の端に止まる
            UNCHECKED + "\tkeys q Shift+Tab,Shift+Tab,Tab,Tab", "c:off off off / p:off off off / a:off off off / q:off off off",
            CROSSED + "\tkeys x Tab", "q:off off off off off",
            CROSSED + "\tkeys x Tab,Shift+Tab,Shift+Tab", "q:off off off off off / c:off off off off off / y:off off off off off",
            CROSSED + "\tkeys b Tab,Shift+Tab,Shift+Tab", "q:off off off off off / c:off off off off off / y:off off off off off",
            CROSSED + "\tkeys y Shift+Tab,Shift+Tab", "p:off off off off off / q:off off off off off",
            // Chrome は 50 を 5e+1 と書いていたので、同じ値でも文字が変わったと知らせる
            "<input id=t type=range value=5e1>\tdrag 108,108.5,109", "t:50 / t:50 / t:51 [t.input] / t:51 [t.change t.click]");

    /** 描かれていない {@code b} へ {@code focus()} する行。エンジンの {@code focus()} は、描かれているかを見ない（Chrome は移らない）。 */
    private static boolean hidden(String html, String op) {
        return op.startsWith("keys b ") && html.matches(".*<input id=b [^>]*(display:none|visibility:hidden).*");
    }

    @Test
    void readingAndWritingValuesMatchChrome() throws IOException {
        compare(op -> op.equals("read") || op.startsWith("set "), 400);
    }

    @Test
    void validityMatchesChrome() throws IOException {
        compare(op -> op.startsWith("valid "), 90);
    }

    @Test
    void keysMatchChrome() throws IOException {
        compare(op -> op.startsWith("keys ") && !op.contains("Tab"), 380);
    }

    @Test
    void tabStopsMatchChrome() throws IOException {
        compare(op -> op.startsWith("keys ") && op.contains("Tab"), 100);
    }

    @Test
    void draggingMatchesChrome() throws IOException {
        compare(op -> op.startsWith("drag "), 160);
    }

    private static void compare(Predicate<String> which, int atLeast) throws IOException {
        List<String> wrong = new ArrayList<>();
        int cases = 0;
        for (String line : Files.readString(TABLE).replace("\r", "").split("\n")) {
            if (line.startsWith("#")) continue;
            String[] row = line.split("\t", -1);
            if (!which.test(row[1])) continue;
            cases++;
            if (hidden(row[0], row[1])) continue;
            String chrome = KNOWN.getOrDefault(row[0] + "\t" + row[1], plain(row[2])), ours = run(row[0], row[1]);
            if (!ours.equals(chrome)) wrong.add(row[0] + "\n  " + row[1] + "\n    Chrome " + chrome + "\n    今     " + ours);
        }
        assertTrue(cases >= atLeast, "表の件数が少ない: " + cases);
        assertEquals("", String.join("\n", wrong), wrong.size() + " / " + cases);
    }

    /** {@code 1.5e+3} を {@code 1500} に（1e21 からは JavaScript も指数で書く）。 */
    private static String plain(String result) {
        return EXPONENT.matcher(result).replaceAll(m -> {
            BigDecimal n = new BigDecimal(m.group());
            return Matcher.quoteReplacement(n.abs().compareTo(new BigDecimal("1e21")) < 0 ? n.toPlainString() : m.group());
        });
    }

    /** 結果の書き方は道具と同じ。 */
    private static String run(String html, String op) {
        List<String> errors = new ArrayList<>(), events = new ArrayList<>();
        try (View view = BulixEngine.html("<!DOCTYPE html><style>" + STYLE + "</style><button id=p>p</button>" + html + "<button id=q>q</button>")
                .size(800, 600).manualTime().onError(r -> errors.add(r.toString())).build()) {
            Document d = view.window().getDocument();
            for (String type : new String[]{"click", "input", "change"}) {
                d.addEventListener(type, e -> events.add(((Element) e.getTarget()).getId() + "." + type), true);
            }
            view.frame(0, true);
            HTMLInputElement t = (HTMLInputElement) d.getElementById("t");
            String[] parts = op.split(" ", 2);
            String out = switch (parts[0]) {
                case "read" -> t.getValue();
                case "set" -> {
                    t.setValue(parts[1]);
                    yield t.getValue();
                }
                case "valid" -> {
                    t.setValue(parts[1]);
                    yield t.getValue() + " " + flags(t.getValidity());
                }
                case "keys" -> {
                    String[] target = parts[1].split(" ");
                    ((HTMLElement) d.getElementById(target[0])).focus();
                    List<String> seen = new ArrayList<>();
                    for (String key : target[1].split(",")) {
                        press(view, key);
                        view.frame(16, true);
                        seen.add(now(d, events));
                    }
                    yield String.join(" / ", seen);
                }
                default -> drag(view, d, t.getBoundingClientRect(), parts[1].split(","), events);
            };
            return errors.isEmpty() ? out : "例外 " + errors.getFirst();
        }
    }

    private static void press(View view, String key) {
        int mods = 0;
        String[] names = key.split("\\+");
        for (int i = 0; i < names.length - 1; i++) {
            mods |= switch (names[i]) {
                case "Shift" -> KeyMods.SHIFT;
                case "Control" -> KeyMods.CONTROL;
                default -> KeyMods.ALT;
            };
        }
        String name = names[names.length - 1];
        view.input().dispatch(HostInput.key(true, name, name, mods, false));
        view.input().dispatch(HostInput.key(false, name, name, mods, false));
    }

    private static String drag(View view, Document d, DOMRect r, String[] xs, List<String> events) {
        List<String> seen = new ArrayList<>();
        boolean tall = r.getHeight() > r.getWidth();
        for (int i = 0; i < xs.length; i++) {
            double at = Double.parseDouble(xs[i]);
            view.input().dispatch(tall ? HostInput.pointerMove(r.getX() + r.getWidth() / 2, r.getY() + at) : HostInput.pointerMove(at, r.getY() + r.getHeight() / 2));
            if (i == 0) view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            seen.add(now(d, events));
            view.frame(50 * (i + 1), true); // input は 40 ms に 1 度まで
        }
        view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        seen.add(now(d, events));
        return String.join(" / ", seen);
    }

    private static String now(Document d, List<String> events) {
        List<String> values = new ArrayList<>();
        for (Node n : d.querySelectorAll("input")) {
            HTMLInputElement i = (HTMLInputElement) n;
            values.add(i.getType().equals("radio") ? (i.isChecked() ? "on" : "off") : i.getValue());
        }
        Element focused = d.getActiveElement();
        String id = focused == null || focused.getId().isEmpty() ? "body" : focused.getId();
        String happened = events.isEmpty() ? "" : " [" + String.join(" ", events) + "]";
        events.clear();
        return id + ":" + String.join(" ", values) + happened;
    }

    private static String flags(ValidityState v) {
        List<String> on = new ArrayList<>();
        if (v.isBadInput()) on.add("badInput");
        if (v.isRangeOverflow()) on.add("rangeOverflow");
        if (v.isRangeUnderflow()) on.add("rangeUnderflow");
        if (v.isStepMismatch()) on.add("stepMismatch");
        return String.join(" ", on);
    }
}
