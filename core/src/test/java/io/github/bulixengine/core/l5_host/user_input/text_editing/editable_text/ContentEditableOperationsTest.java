package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.selection.Selection;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 続けて行う編集・移動・クリックの結果を、実機の Chrome の結果の表（{@code chrome_comparison/contenteditable/chrome-operations.txt}。
 * {@code scripts/chrome-recordings/contenteditable-operations.mjs} が書く）と照合する（BX-381）。操作は公開の入力（{@link HostInput}）で送り、結果は DOM と選択で読む。
 *
 * <p>一致は 2 段で見る: 要素まで同じか、<b>見え方</b>（行の文字と物の並び・選択の両端の位置・キャレットの矩形）が同じか。要素まで同じでない行は、全て
 * {@code operation-differences.txt} に理由の符号と共に載せる。載っていない違い・載っているのに一致した行・書いてある見え方と違う行は、どれも落ちる。
 * 書き直すときは {@code -Dgolden.update=true}（新しい違いは {@code [?]} に入る。理由の符号を付けるまで通らない）。</p>
 */
class ContentEditableOperationsTest {
    private static final Path DIR = Path.of("core/src/test/resources/chrome_comparison/contenteditable");
    private static final Path TABLE = DIR.resolve("chrome-operations.txt"), DIFFERENCES = DIR.resolve("operation-differences.txt");
    /** 合わせない行の全部の、Chrome と今の結果（読むためのもの。毎回書く）。 */
    private static final Path REPORT = Path.of("core/build/reports/contenteditable-operations.txt");
    /** 見え方の同じ違い（要素の分け方だけ）の符号。 */
    private static final String STRUCTURE = "structure", UNEXPLAINED = "?";
    private static final byte[] AHEM = read(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"));

    /** 表の 1 件: 編集の根のある頁と、操作（最初は選択を置く {@code at}）と、その結果。 */
    private record Case(String name, Map<String, String> fields, List<String> ops, List<String> chrome) {
        String page() {
            String body = fields.getOrDefault("body", "<div id=host style='width:300px'></div>");
            int open = body.indexOf('>', body.indexOf("id=\"host\"") >= 0 ? body.indexOf("id=\"host\"") : body.indexOf("id=host"));
            return "<!DOCTYPE html><style>" + fields.getOrDefault("css", "") + "</style><body style='margin:0;font:16px Ahem'>" + body.substring(0, open)
                    + " contenteditable='" + fields.getOrDefault("mode", "true") + "'>" + body.substring(open + 1);
        }
    }

    /** 1 つの操作の後の、Chrome と今の結果とその見え方。 */
    private record Step(String op, String chrome, String ours, String chromeLook, String look) {
        static Step of(Case c, int i, List<String> ours) {
            String op = c.ops().get(i), chrome = c.chrome().get(i), our = ours.get(i);
            if (op.equals("caret")) return new Step(op, chrome, our, chrome, our);
            String look = ContentEditableOperationsTest.look(c, our);
            return new Step(op, chrome, our, chrome.equals(our) ? look : ContentEditableOperationsTest.look(c, chrome), look);
        }

        /** 見え方が同じか。 */
        boolean same() {
            return op.equals("caret") ? near(chrome, ours) : chromeLook.equals(look);
        }

        /** 要素の分け方まで同じか（選択の端が文字の節の中か、その外の要素の子の間かは、見え方が同じなら区別しない）。 */
        boolean equal() {
            return same() && (op.equals("caret") || plain(chrome).equals(plain(ours)));
        }

        private static String plain(String shown) {
            return shown.replace('{', '[').replace('}', ']');
        }

        @Override
        public String toString() {
            return "  " + op + "   " + (same() ? look : "Chrome " + chromeLook + "   今 " + look) + "\n    Chrome " + chrome + "\n    今     " + ours;
        }
    }

    /** 合わせない 1 件: 理由の符号と、違い始める操作の番号からの見え方（要素の分け方だけの違いなら空）。 */
    private record Difference(String code, String looks) { }

    @Test
    void operationsEndLikeChrome() throws IOException {
        Map<String, String> reasons = new LinkedHashMap<>();
        Map<String, Difference> known = differences(reasons), now = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>(), details = new ArrayList<>();
        List<Case> cases = cases();
        assertTrue(cases.size() > 3000, "表の件数が少ない: " + cases.size());
        for (Case c : cases) {
            List<String> ours = run(c);
            Difference was = known.get(c.name());
            if (ours.equals(c.chrome()) && was == null) continue;
            List<Step> steps = new ArrayList<>();
            for (int i = 0; i < ours.size(); i++) steps.add(Step.of(c, i, ours));
            if (steps.stream().allMatch(Step::equal)) {
                if (was != null) failures.add(c.name() + ": Chrome と同じになった（一覧から外す）");
                continue;
            }
            String looks = looks(steps);
            String code = looks.isEmpty() ? STRUCTURE : was != null && !was.code().equals(STRUCTURE) ? was.code() : UNEXPLAINED;
            now.put(c.name(), new Difference(code, looks));
            String detail = "\n  html " + c.fields().get("html") + "\n" + String.join("\n", steps.stream().map(Step::toString).toList());
            details.add(c.name() + " [" + code + "]" + detail);
            if (was == null || !was.looks().equals(looks) || !was.code().equals(code)) {
                failures.add(c.name() + (was == null ? ": 一覧に無い違い" : ": 一覧と違う見え方 [" + was.code() + "] " + was.looks()) + "\n  今の見え方 " + looks + detail);
            }
        }
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, String.join("\n\n", details) + "\n", StandardCharsets.UTF_8);
        if (Boolean.getBoolean("golden.update")) {
            write(reasons, now);
            return;
        }
        for (String name : known.keySet()) if (cases.stream().noneMatch(c -> c.name().equals(name))) failures.add(name + ": 表に無い");
        assertEquals(0, failures.size(), failures.size() + " 件（違いの全部は " + REPORT + "）:\n" + String.join("\n", failures.subList(0, Math.min(40, failures.size()))));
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

    // ---- 比べる ----

    /** キャレットの矩形 {@code x,y wxh} が、画素の丸めの差（1px）だけか。 */
    private static boolean near(String chrome, String ours) {
        String[] a = chrome.split("[, x]"), b = ours.split("[, x]");
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (Math.abs(Integer.parseInt(a[i]) - Integer.parseInt(b[i])) > 1) return false;
        return true;
    }

    /** 見え方の違い始めた操作の番号と、そこからの今の見え方（どの操作の後も Chrome と同じ見え方なら空）。 */
    private static String looks(List<Step> steps) {
        int from = 0;
        while (from < steps.size() && steps.get(from).same()) from++;
        return from == steps.size() ? "" : from + ": " + String.join(" ", steps.subList(from, steps.size()).stream().map(Step::look).toList());
    }

    /**
     * 結果 {@code shown} の見え方: 編集の平文（{@link EditText}。物は {@code *}、1 行を占める物は {@code #}）に、選択の両端の印を入れたもの。同じ頁に組んで
     * 引くので、要素の分け方・文字の節の切れ目・{@code &nbsp;} の選び方にはよらない。
     */
    private static String look(Case c, String shown) {
        boolean outside = shown.endsWith(" (outside)");
        String html = (outside ? shown.substring(0, shown.length() - 10) : shown).replace("\\n", "\n").replace("\\t", "\t");
        try (EngineView v = new EngineView("look")) {
            v.loadLocalHtml(c.page(), 400, 300);
            HtmlNode host = v.findNode("host");
            HtmlMarkup.replaceInner(host, html.replaceAll("\\[]|\\{}|[\\[\\]{}]", "<script type=mark>$0</script>"));
            DomPoint[] marks = new DomPoint[2];
            take(host, marks);
            DomPoint anchor = marks[0], focus = marks[1];
            v.queryFrame(host);
            EditText text = EditText.of(v.boxOf(host), null);
            StringBuilder out = new StringBuilder(text.text().replace('\u00A0', ' '));
            for (int i = 0; i < out.length(); i++) if (out.charAt(i) == EditParagraph.OBJECT) out.setCharAt(i, text.place(i).line().solid ? '#' : '*');
            assertTrue(outside || anchor != null && focus != null, "選択の印が無い: " + shown);
            if (!outside) {
                int a = text.offsetOf(anchor), f = text.offsetOf(focus);
                if (a > f) out.insert(a, '[').insert(f, ']');
                else out.insert(f, ']').insert(a, '[');
            }
            return "\"" + out.toString().replace("\n", "\\n") + "\"";
        }
    }

    /**
     * 選択の両端の印（動かない {@code <script>}。表の中にもそのまま置ける。畳んだ選択は 1 つ）を取り除き、その場所を {@code marks} の始点・終点へ入れる。
     * 文字の中の印（角括弧）は、分かれた文字の節をつないだ中の位置。
     */
    private static void take(HtmlNode n, DomPoint[] marks) {
        for (int i = 0; i < n.children().size(); i++) {
            HtmlNode c = n.children().get(i);
            if (!"script".equals(c.tag)) {
                take(c, marks);
                continue;
            }
            String mark = c.getTextContent();
            n.removeChild(c);
            HtmlNode before = i > 0 ? n.children().get(i - 1) : null, after = i < n.children().size() ? n.children().get(i) : null;
            DomPoint at = new DomPoint(n, i);
            boolean text = "[]".contains(mark);
            if (text && before instanceof HtmlText a) {
                at = new DomPoint(a, a.getLength());
                if (after instanceof HtmlText b) {
                    a.setData(a.getData() + b.getData());
                    n.removeChild(b);
                }
            } else if (text && after instanceof HtmlText b) {
                at = new DomPoint(b, 0);
            }
            if (mark.charAt(0) == '[' || mark.charAt(0) == '{') marks[0] = at;
            if (mark.endsWith("]") || mark.endsWith("}")) marks[1] = at;
            i--;
        }
    }

    // ---- 動かす ----

    /** 1 件の操作を順に送った、それぞれの後の結果。 */
    private static List<String> run(Case c) {
        try (Editor e = new Editor(c)) {
            List<String> out = new ArrayList<>();
            for (String op : c.ops()) {
                try {
                    out.add(e.run(op));
                } catch (RuntimeException ex) {
                    throw new AssertionError(c.name() + " の " + op + " で落ちた", ex);
                }
            }
            return out;
        }
    }

    private static final class Editor implements AutoCloseable {
        final View view;
        final HTMLElement host;
        final Selection selection;
        double time;

        Editor(Case c) {
            view = BulixEngine.html(c.page()).size(400, 300).font("Ahem", AHEM).manualTime().build();
            view.frame(0, true);
            host = (HTMLElement) view.window().getDocument().getElementById("host");
            host.setInnerHTML(c.fields().getOrDefault("html", "").replace("\\n", "\n"));
            view.frame(0, true); // 押した所は、最後に描いた面で引く
            host.focus();
            selection = view.window().getDocument().getSelection();
        }

        String run(String op) {
            int cut = op.indexOf(' ');
            String word = cut < 0 ? op : op.substring(0, cut), rest = cut < 0 ? "" : op.substring(cut + 1);
            switch (word) {
                case "at" -> {
                    String[] ends = rest.split("->");
                    selection.setBaseAndExtent(node(ends[0]), offset(ends[0]), node(ends[ends.length - 1]), offset(ends[ends.length - 1]));
                }
                case "type", "char" -> view.input().dispatch(HostInput.text(rest));
                case "insert" -> view.input().dispatch(HostInput.text(rest.substring(1, rest.length() - 1).replace("\\n", "\n").replace("\\t", "\t")));
                case "ime" -> {
                    if (!view.input().edit().map(EditState::composing).orElse(false)) view.input().dispatch(HostInput.compositionStart());
                    view.input().dispatch(HostInput.compositionUpdate(rest, rest.length()));
                }
                case "imeCommit" -> view.input().dispatch(HostInput.compositionEnd(rest));
                case "imeCancel" -> view.input().dispatch(HostInput.compositionEnd(""));
                case "click" -> {
                    String[] p = rest.split(",");
                    view.input().dispatch(HostInput.pointerMove(Double.parseDouble(p[0]), Double.parseDouble(p[1])));
                    view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                    view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                }
                case "caret" -> {
                    view.frame(time += 16, true);
                    DOMRect r = view.input().edit().orElseThrow().caret();
                    return Math.round(r.getX()) + "," + Math.round(r.getY()) + " " + Math.round(r.getWidth()) + "x" + Math.round(r.getHeight());
                }
                default -> {
                    String[] parts = op.split("\\+");
                    String key = parts[parts.length - 1], code = key.length() == 1 ? "Key" + key.toUpperCase(java.util.Locale.ROOT) : key;
                    int mods = (op.contains("Shift+") ? KeyMods.SHIFT : 0) | (op.contains("Ctrl+") ? KeyMods.CONTROL : 0);
                    view.input().dispatch(HostInput.keyDown(key, code, mods));
                    view.input().dispatch(HostInput.keyUp(key, code, mods));
                }
            }
            return show();
        }

        /** 根の中身に、選択の始点 {@code [} と終点 {@code ]}（要素の子の間なら <code>{</code> と <code>}</code>）を入れたもの。道具の {@code show()} と同じ。 */
        private String show() {
            Node anchor = selection.getAnchorNode(), focus = selection.getFocusNode();
            if (anchor == null || focus == null || !host.contains(anchor) || !host.contains(focus)) return escape(host.getInnerHTML()) + " (outside)";
            HTMLElement copy = (HTMLElement) host.cloneNode(true);
            Node a = twin(anchor, copy), f = twin(focus, copy);
            int i = selection.getAnchorOffset(), k = selection.getFocusOffset();
            if (a == f && i == k) {
                put(a, i, "[]", "{}");
            } else if (a == f && i > k) {
                put(a, i, "[", "{");
                put(f, k, "]", "}");
            } else {
                put(f, k, "]", "}");
                put(a, i, "[", "{");
            }
            return escape(copy.getInnerHTML());
        }

        private void put(Node n, int at, String text, String box) {
            if (n instanceof CharacterData d) d.insertData(at, text);
            else n.insertBefore(view.window().getDocument().createTextNode(box), n.getChildNodes().item(at));
        }

        private Node twin(Node n, Node copy) {
            if (n == host) return copy;
            int i = 0;
            for (Node p = n.getPreviousSibling(); p != null; p = p.getPreviousSibling()) i++;
            return twin(n.getParentNode(), copy).getChildNodes().item(i);
        }

        private Node node(String at) {
            Node n = host;
            String path = at.substring(0, at.indexOf(':'));
            if (!path.equals(".")) for (String i : path.split("/")) n = n.getChildNodes().item(Integer.parseInt(i));
            return n;
        }

        private static int offset(String at) {
            return Integer.parseInt(at.substring(at.indexOf(':') + 1));
        }

        private static String escape(String s) {
            String line = s.replace("\n", "\\n").replace("\t", "\\t");
            return line.endsWith(" ") ? line.substring(0, line.length() - 1) + "&#32;" : line;
        }

        @Override
        public void close() {
            view.close();
        }
    }

    // ---- 表 ----

    private static List<Case> cases() throws IOException {
        List<Case> out = new ArrayList<>();
        for (String block : text(TABLE).split("\n\n")) {
            if (block.isBlank() || block.startsWith("#")) continue;
            String[] lines = block.strip().split("\n");
            Case c = new Case(lines[0], new LinkedHashMap<>(), new ArrayList<>(), new ArrayList<>());
            for (int i = 1; i < lines.length; i++) {
                String word = lines[i].split(" ", 2)[0];
                int arrow = lines[i].indexOf(" => ");
                if (List.of("mode", "css", "body", "html").contains(word)) {
                    c.fields().put(word, lines[i].substring(Math.min(lines[i].length(), word.length() + 1)));
                } else {
                    c.ops().add(lines[i].substring(0, arrow));
                    c.chrome().add(lines[i].substring(arrow + 4));
                }
            }
            out.add(c);
        }
        return out;
    }

    /** {@code [符号] 説明} の下に、{@code 名前 番号: 見え方} の行（要素の分け方だけの違いは、空白で区切った名前だけ）。 */
    private static Map<String, Difference> differences(Map<String, String> reasons) throws IOException {
        Map<String, Difference> out = new LinkedHashMap<>();
        String code = null;
        for (String line : text(DIFFERENCES).split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                code = line.substring(1, line.indexOf(']'));
                reasons.put(code, line.substring(line.indexOf(']') + 1).strip());
            } else if (STRUCTURE.equals(code)) {
                for (String name : line.split(" ")) assertEquals(null, out.put(name, new Difference(code, "")), "2 度ある: " + name);
            } else {
                int cut = line.indexOf(' ');
                assertEquals(null, out.put(line.substring(0, cut), new Difference(code, line.substring(cut + 1))), "2 度ある: " + line);
            }
        }
        return out;
    }

    private static void write(Map<String, String> reasons, Map<String, Difference> now) throws IOException {
        StringBuilder out = new StringBuilder();
        for (String line : text(DIFFERENCES).split("\n")) if (line.startsWith("#")) out.append(line).append('\n');
        if (now.values().stream().anyMatch(d -> d.code().equals(UNEXPLAINED))) reasons.putIfAbsent(UNEXPLAINED, "");
        for (var r : reasons.entrySet()) {
            List<String> rows = new ArrayList<>();
            StringBuilder names = new StringBuilder();
            for (var d : now.entrySet()) {
                if (!d.getValue().code().equals(r.getKey())) continue;
                if (!r.getKey().equals(STRUCTURE)) {
                    rows.add(d.getKey() + " " + d.getValue().looks());
                    continue;
                }
                if (names.length() + d.getKey().length() > 150) {
                    rows.add(names.toString());
                    names.setLength(0);
                }
                names.append(names.isEmpty() ? "" : " ").append(d.getKey());
            }
            if (!names.isEmpty()) rows.add(names.toString());
            if (!rows.isEmpty()) out.append("\n[").append(r.getKey()).append("] ").append(r.getValue()).append('\n').append(String.join("\n", rows)).append('\n');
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
