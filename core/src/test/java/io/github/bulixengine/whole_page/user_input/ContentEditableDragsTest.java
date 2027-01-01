package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.InputEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 文字のドラッグ＆ドロップ・その途中の入力とスクリプト・取り消しの結果を、実機の Chrome の結果の表（{@code chrome_comparison/contenteditable/chrome-drags.txt}。
 * {@code scripts/chrome-recordings/contenteditable-drags.mjs} が書く。操作の書き方も同じ所）と照合する（BX-381）。操作は公開の入力（{@link HostInput}）で送り、中身・フォーカスと
 * 選択・イベントの順を比べる。
 *
 * <p>合わせない行は、全て {@code drag-differences.txt} に理由の符号と今の結果を載せる。載っていない違い・載っているのに一致した行・書いてある結果と違う行は、
 * どれも落ちる。書き直すときは {@code -Dgolden.update=true}（新しい違いは {@code [?]} に入る。理由の符号の下へ移すまで通らない）。</p>
 */
class ContentEditableDragsTest {
    private static final Path DIR = Path.of("core/src/test/resources/chrome_comparison/contenteditable");
    private static final Path TABLE = DIR.resolve("chrome-drags.txt"), DIFFERENCES = DIR.resolve("drag-differences.txt");
    private static final String UNEXPLAINED = "?";
    private static final byte[] AHEM = read(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"));

    private record Case(String name, List<String> ops, List<String> chrome) { }

    /** 合わせない操作 1 つ: 理由の符号と、今の結果。鍵は {@code 名前 番号}（場面の最初の操作が 0）。 */
    private record Difference(String code, String ours) { }

    @Test
    void dragsAndUndoEndLikeChrome() throws IOException {
        Map<String, String> reasons = new LinkedHashMap<>();
        Map<String, Difference> known = differences(reasons), now = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        String table = text(TABLE), page = table.lines().filter(l -> l.startsWith("page ")).findFirst().orElseThrow().substring(5);
        List<Case> cases = cases(table);
        assertTrue(cases.size() > 400, "表の件数が少ない: " + cases.size());
        for (Case c : cases) {
            List<String> ours = run(page, c);
            StringBuilder detail = new StringBuilder();
            String wrong = "";
            for (int i = 0; i < ours.size(); i++) {
                String at = c.name() + " " + i, result = ours.get(i), chrome = c.chrome().get(i);
                Difference was = known.remove(at);
                boolean same = result.equals(chrome);
                if (!same) now.put(at, new Difference(was == null ? UNEXPLAINED : was.code(), result));
                if (same && was != null) wrong += " " + i + " は Chrome と同じになった（一覧から外す）";
                else if (!same && was == null) wrong += " " + i + " は一覧に無い違い";
                else if (!same && !was.ours().equals(result)) wrong += " " + i + " は一覧 [" + was.code() + "] と違う結果";
                detail.append("\n  ").append(c.ops().get(i)).append(same ? " => " + result : "\n    Chrome " + chrome + "\n    今     " + result);
            }
            if (!wrong.isEmpty()) failures.add(c.name() + ":" + wrong + detail);
        }
        if (Boolean.getBoolean("golden.update")) {
            write(reasons, now);
            return;
        }
        for (String at : known.keySet()) failures.add(at + ": 表に無い");
        assertEquals(0, failures.size(), failures.size() + " 件:\n" + String.join("\n", failures.subList(0, Math.min(40, failures.size()))));
    }

    /** どの違いにも理由の説明があり、使っていない符号が残っていない。 */
    @Test
    void everyDifferenceHasAReason() throws IOException {
        Map<String, String> reasons = new LinkedHashMap<>();
        Map<String, Difference> known = differences(reasons);
        for (var r : reasons.entrySet()) {
            assertTrue(!r.getKey().equals(UNEXPLAINED) && r.getValue().length() > 5, "理由の説明が無い: [" + r.getKey() + "]");
            assertTrue(known.values().stream().anyMatch(d -> d.code().equals(r.getKey())), "使っていない理由: [" + r.getKey() + "]");
        }
    }

    // ---- 動かす ----

    private static List<String> run(String page, Case c) {
        try (Page p = new Page(page)) {
            List<String> out = new ArrayList<>();
            for (String op : c.ops()) {
                try {
                    out.add(p.run(op));
                } catch (RuntimeException e) {
                    out.add("落ちた " + e);
                }
            }
            return out;
        }
    }

    /** 表の頁 1 枚と、その上の操作・スクリプトの動き・結果の書き方（どれも道具と同じ）。 */
    private static final class Page implements AutoCloseable {
        private final View view;
        private final Document document;
        private final Map<String, HTMLElement> elements = new LinkedHashMap<>();
        private final Map<String, String> start = new LinkedHashMap<>();
        private final Map<String, Node> home = new LinkedHashMap<>();
        private final List<String> log = new ArrayList<>();
        private boolean dragging;
        private double time;

        Page(String html) {
            view = BulixEngine.html(html).size(400, 300).font("Ahem", AHEM).manualTime().build();
            document = view.window().getDocument();
            for (Node n : document.querySelectorAll("[id]")) {
                HTMLElement e = (HTMLElement) n;
                elements.put(e.getId(), e);
                start.put(e.getId(), text(e));
                home.put(e.getId(), e.getNextElementSibling());
            }
            for (String type : new String[] {"beforeinput", "input", "drop", "dragend", "keydown", "keyup"}) document.addEventListener(type, this::note, true);
            document.addEventListener("dragstart", e -> dragging = true, true);
            view.frame(0, true);
        }

        private void note(Event e) {
            if (e instanceof KeyboardEvent && !dragging) return;
            String more = switch (e) {
                case InputEvent i -> ":" + i.getInputType();
                case KeyboardEvent k -> ":" + k.getKey();
                case DragEvent d when e.getType().equals("dragend") -> ":" + d.getDataTransfer().getDropEffect();
                default -> "";
            };
            Element at = e.getTarget() instanceof Element el ? el : (Element) ((Node) e.getTarget()).getParentNode();
            log.add(e.getType() + more + "@" + (at.getId().isEmpty() ? at.getTagName() : at.getId()));
        }

        String run(String op) {
            String[] word = op.split(" ");
            boolean started = false;
            switch (word[0]) {
                case "at" -> pick(word[1], word[2]);
                case "drag" -> {
                    pick(word[1], word[2]);
                    view.frame(time += 16, true);
                    int[] ends = span(word[2]);
                    double[] p = point(word[1], String.valueOf((ends[0] + ends[1]) / 2));
                    move(p[0], p[1]);
                    view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                    for (int d : new int[] {3, 8, 14}) move(p[0] + d, p[1]);
                    started = dragging;
                }
                case "over", "drop" -> {
                    double[] p = point(word[1], word[2]);
                    for (int i = 0; i < 2; i++) move(p[0], p[1]);
                    if (word[0].equals("drop")) view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                    dragging &= !word[0].equals("drop");
                }
                case "cancel" -> {
                    view.input().dispatch(HostInput.keyDown("Escape", "Escape", 0));
                    dragging = false;
                    view.input().dispatch(HostInput.keyUp("Escape", "Escape", 0));
                }
                case "hold" -> view.input().dispatch(HostInput.keyDown("Control", "ControlLeft", KeyMods.CONTROL));
                case "free" -> view.input().dispatch(HostInput.keyUp("Control", "ControlLeft", 0));
                case "type" -> view.input().dispatch(HostInput.text(word[1]));
                case "char" -> {
                    view.input().dispatch(HostInput.keyDown(word[1], "Key" + word[1], 0));
                    view.input().dispatch(HostInput.text(word[1]));
                    view.input().dispatch(HostInput.keyUp(word[1], "Key" + word[1], 0));
                }
                case "do" -> act(op.substring(3), null);
                case "when", "on" -> hear(word[1], op.substring(word[0].length() + word[1].length() + 2), word[0].equals("when"));
                default -> key(op.substring(op.indexOf('+') + 1), op.startsWith("Ctrl+") ? KeyMods.CONTROL : 0);
            }
            view.frame(time += 16, true);
            return (word[0].equals("drag") && !started ? "(no drag) " : "") + show();
        }

        private void pick(String id, String span) {
            elements.get(id).focus();
            act("select " + id + " " + span, null);
        }

        /** 文字の番号の少し右（{@code end} なら文字の無い所）。字は 16px 四方。 */
        private double[] point(String id, String at) {
            DOMRect box = elements.get(id).getBoundingClientRect();
            return new double[] {box.getX() + (at.equals("end") ? 200 : 16 * Integer.parseInt(at) + 1), box.getY() + 8};
        }

        private void move(double x, double y) {
            view.input().dispatch(HostInput.pointerMove(x, y));
        }

        private void key(String key, int mods) {
            String code = key.length() == 1 ? "Key" + key.toUpperCase(Locale.ROOT) : key;
            view.input().dispatch(HostInput.keyDown(key, code, mods));
            view.input().dispatch(HostInput.keyUp(key, code, mods));
        }

        private void hear(String spec, String action, boolean once) {
            String type = spec.split(":")[0], input = spec.contains(":") ? spec.substring(type.length() + 1) : null;
            document.addEventListener(type, new EventListener() {
                @Override
                public void handleEvent(Event e) {
                    if (input != null && !input.equals(((InputEvent) e).getInputType())) return;
                    if (once) document.removeEventListener(type, this);
                    act(action, e);
                }
            });
        }

        private void act(String line, Event event) {
            String[] w = line.split(" ");
            HTMLElement e = w.length > 1 ? elements.get(w[1]) : null;
            String s = w[w.length - 1];
            switch (w[0]) {
                case "select" -> {
                    int[] at = span(w[2]);
                    switch (e) {
                        case HTMLInputElement i -> i.setSelectionRange(at[0], at[1]);
                        case HTMLTextAreaElement a -> a.setSelectionRange(at[0], at[1]);
                        default -> document.getSelection().setBaseAndExtent(e.getFirstChild(), at[0], e.getFirstChild(), at[1]);
                    }
                }
                case "put" -> {
                    int at = Integer.parseInt(w[2]);
                    if (e instanceof HTMLInputElement i) i.setRangeText(s, at, at);
                    else ((CharacterData) e.getFirstChild()).insertData(at, s);
                }
                case "set" -> {
                    if (e instanceof HTMLInputElement i) i.setValue(s);
                    else ((CharacterData) e.getFirstChild()).setData(s);
                }
                case "html" -> e.setInnerHTML(w.length > 2 ? s : "");
                case "wrap" -> {
                    Element b = document.createElement("b");
                    Node text = e.getFirstChild();
                    e.insertBefore(b, text);
                    b.appendChild(text);
                }
                case "lock" -> {
                    if (e instanceof HTMLInputElement) e.setAttribute("readonly", "");
                    else e.setContentEditable("false");
                }
                case "disable" -> e.setAttribute("disabled", "");
                case "free" -> {
                    if (e instanceof HTMLInputElement) {
                        e.removeAttribute("readonly");
                        e.removeAttribute("disabled");
                    } else {
                        e.setContentEditable("true");
                    }
                }
                case "remove" -> e.remove();
                case "restore" -> document.getBody().insertBefore(e, home.get(w[1]));
                case "last" -> document.getBody().appendChild(e);
                case "focus" -> {
                    e.focus();
                    if (e instanceof HTMLInputElement i) i.setSelectionRange(0, 0);
                    if (e instanceof HTMLTextAreaElement a) a.setSelectionRange(0, 0);
                }
                case "blur" -> ((HTMLElement) document.getActiveElement()).blur();
                case "part" -> {
                    int[] at = span(w[2]);
                    Node text = e.querySelector("b").getFirstChild();
                    document.getSelection().setBaseAndExtent(text, at[0], text, at[1]);
                }
                case "lock-part" -> ((HTMLElement) e.querySelector("b")).setContentEditable("false");
                case "allow" -> ((DragEvent) event).getDataTransfer().setEffectAllowed(s);
                case "prevent" -> event.preventDefault();
                default -> throw new IllegalArgumentException(line);
            }
        }

        private static int[] span(String s) {
            String[] at = s.split("-");
            return new int[] {Integer.parseInt(at[0]), Integer.parseInt(at[1])};
        }

        private static String text(HTMLElement e) {
            return e instanceof HTMLInputElement i ? i.getValue() : e instanceof HTMLTextAreaElement a ? a.getValue() : e.getInnerHTML();
        }

        private String show() {
            List<String> texts = new ArrayList<>();
            for (var e : elements.entrySet()) {
                String now = e.getValue().isConnected() ? text(e.getValue()) : "(gone)";
                if (!now.equals(start.get(e.getKey()))) texts.add(e.getKey() + "=" + now);
            }
            Element active = document.getActiveElement();
            String at = switch (active) {
                case HTMLInputElement i -> i.getSelectionStart() + "-" + i.getSelectionEnd();
                case HTMLTextAreaElement a -> a.getSelectionStart() + "-" + a.getSelectionEnd();
                default -> selected(active);
            };
            String events = String.join(" ", log);
            log.clear();
            return ((texts.isEmpty() ? "=" : String.join(" ", texts)) + " | " + (active.getId().isEmpty() ? active.getTagName() : active.getId()) + " " + at + " | " + events).stripTrailing();
        }

        private String selected(Element active) {
            Selection s = document.getSelection();
            for (var e : elements.entrySet()) {
                HTMLElement root = e.getValue();
                if (root instanceof HTMLInputElement || root instanceof HTMLTextAreaElement || s.getAnchorNode() == null) continue;
                if (!root.contains(s.getAnchorNode()) || !root.contains(s.getFocusNode())) continue;
                return (root == active ? "" : e.getKey() + ":") + offset(root, s.getAnchorNode(), s.getAnchorOffset()) + "-" + offset(root, s.getFocusNode(), s.getFocusOffset());
            }
            return "none";
        }

        private int offset(Element root, Node n, int at) {
            Range before = document.createRange();
            before.setStart(root, 0);
            before.setEnd(n, at);
            return before.toString().length();
        }

        @Override
        public void close() {
            view.close();
        }
    }

    // ---- 表 ----

    private static List<Case> cases(String table) {
        List<Case> out = new ArrayList<>();
        for (String block : table.strip().split("\n\n+")) {
            if (block.startsWith("#")) continue;
            String[] lines = block.split("\n");
            Case c = new Case(lines[0], new ArrayList<>(), new ArrayList<>());
            for (int i = 1; i < lines.length; i++) {
                int arrow = lines[i].indexOf(" => ");
                c.ops().add(lines[i].substring(0, arrow));
                c.chrome().add(lines[i].substring(arrow + 4));
            }
            out.add(c);
        }
        return out;
    }

    /** {@code [符号] 説明} の下に、{@code 名前 番号 => 今の結果} の行。 */
    private static Map<String, Difference> differences(Map<String, String> reasons) throws IOException {
        Map<String, Difference> out = new LinkedHashMap<>();
        String code = null;
        for (String line : Files.exists(DIFFERENCES) ? text(DIFFERENCES).split("\n") : new String[0]) {
            if (line.isBlank() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                code = line.substring(1, line.indexOf(']'));
                reasons.put(code, line.substring(line.indexOf(']') + 1).strip());
                continue;
            }
            int arrow = line.indexOf(" => ");
            Difference was = out.put(line.substring(0, arrow), new Difference(code, line.substring(arrow + 4)));
            assertNull(was, "2 度ある: " + line);
        }
        return out;
    }

    private static void write(Map<String, String> reasons, Map<String, Difference> now) throws IOException {
        StringBuilder out = new StringBuilder();
        if (Files.exists(DIFFERENCES)) for (String line : text(DIFFERENCES).split("\n")) if (line.startsWith("#")) out.append(line).append('\n');
        if (now.values().stream().anyMatch(d -> d.code().equals(UNEXPLAINED))) reasons.putIfAbsent(UNEXPLAINED, "");
        for (var r : reasons.entrySet()) {
            StringBuilder rows = new StringBuilder();
            now.forEach((at, d) -> {
                if (d.code().equals(r.getKey())) rows.append(at).append(" => ").append(d.ours()).append('\n');
            });
            if (!rows.isEmpty()) out.append(("\n[" + r.getKey() + "] " + r.getValue()).stripTrailing()).append('\n').append(rows);
        }
        Files.writeString(DIFFERENCES, out.toString(), StandardCharsets.UTF_8);
    }

    private static String text(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r", "");
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
