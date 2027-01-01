package io.github.bulixengine.api.content_editable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.DocumentFragment;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * 複数の行を持つ {@code contenteditable} の移動・選択の文字列・削除を、実機の Chrome のキー入力で取った表
 * （{@code chrome_comparison/contenteditable/chrome-navigation.txt}。{@code scripts/chrome-recordings/contenteditable-navigation.mjs} が書く）と、公開 API だけで照合する（BX-375）。
 */
class ContentEditableNavigationTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/contenteditable/chrome-navigation.txt");

    private record Row(String mode, String id, String html, String start, String kind, String op, String result) {
        String label() {
            return mode + " | " + id + " | " + start + " | " + kind + " " + op;
        }
    }

    @Test
    void walksLikeChrome() throws IOException {
        check("walk", 3);
    }

    @Test
    void selectedTextIsLikeChrome() throws IOException {
        check("text", 8);
    }

    @Test
    void deletesLikeChrome() throws IOException {
        check("delete", 93);
    }

    @Test
    void editsLikeChrome() throws IOException {
        check("edit", 31);
    }

    /** 編集できない部分（島）にかかる選択は島の手前までだけを変え、画像・島・{@code <br>} の隣の編集も Chrome と同じ所を変える。 */
    @Test
    void editsAroundAtomsLikeChrome() throws IOException {
        check("atom", 33);
    }

    @Test
    void selectedTextStopsAtAnIsland() throws IOException {
        check("atomText", 10);
    }

    /** 切り取りのクリップボードは選択の文字列そのもので、文書に残る文字と合わせて何も失われない。 */
    @Test
    void cuttingPutsTheSelectedTextOnTheClipboard() throws IOException {
        List<String> failures = new ArrayList<>();
        for (Row r : rows("true", "text")) {
            if (r.start().equals("all")) continue;
            try (Editor e = new Editor(r)) {
                e.key("c", "KeyC", KeyMods.CONTROL);
                String copied = e.clip.get();
                e.clip.set("");
                e.key("x", "KeyX", KeyMods.CONTROL);
                String expected = json(r.result());
                if (!expected.equals(copied) || !expected.equals(e.clip.get())) {
                    failures.add(r.label() + "\n  expected=" + r.result() + "\n  copied  =" + quote(copied) + "\n  cut     =" + quote(e.clip.get()));
                }
            }
        }
        assertEquals(List.of(), failures, String.join("\n", failures));
    }

    /** 2 行目以降の選択も、ホストへ渡す編集の状態（IME の前後の文字）で文書の続きの位置になる。 */
    @Test
    void theEditStateCountsEveryLine() {
        try (Editor e = new Editor(row("<div>one</div><div><br></div><div>two</div>", "2/0:1->2/0:2"))) {
            EditState s = e.view.input().edit().orElseThrow();
            assertEquals("one\n\nt", s.textBefore());
            assertEquals("o", s.textAfter());
            assertEquals(6, s.selectionStart());
            assertEquals(7, s.selectionEnd());
        }
    }

    /** 空の行のキャレットは描いた行の高さにあり、そこを押すとその行に入る（{@code <br>} は自分の箱を持たない）。 */
    @Test
    void theCaretAndThePointerReachEmptyLines() {
        String[][] docs = {
                {"ab<br><br>cd", ".:2"},
                {"<div>ab</div><div><br></div><div>cd</div>", "1:0"},
                {"<div style='white-space:pre-wrap'>ab\n\ncd</div>", "0/0:3"},
                {"<div>ab</div><br><div>cd</div>", ".:1"},
        };
        for (String[] d : docs) {
            try (Editor e = new Editor(row(d[0], d[1]))) {
                double line = e.host.getBoundingClientRect().getHeight() / 3;
                DOMRect caret = e.view.input().edit().orElseThrow().caret();
                assertEquals(line, caret.getY(), 1, d[0] + ": 2 行目の上端");
                e.view.input().dispatch(HostInput.keyDown("Home", "Home", KeyMods.CONTROL));
                e.view.input().dispatch(HostInput.pointerMove(40, line * 1.5));
                e.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                e.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                assertEquals(d[1], e.now(), d[0] + ": 空の行を押す");
            }
        }
    }

    /** 2 行目の語を 1 行目へ引いて落とすと、その語だけが移る。 */
    @Test
    void draggingAWordMovesItBetweenLines() {
        try (Editor e = new Editor(row("<div>one</div><div>two six</div>", "1/0:4->1/0:7"))) {
            DOMRect end = e.view.input().edit().orElseThrow().caret();
            e.view.input().dispatch(HostInput.pointerMove(end.getX() - 6, end.getY() + end.getHeight() / 2));
            e.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            for (double x : new double[] {60, 30, 1}) e.view.input().dispatch(HostInput.pointerMove(x, 5));
            e.view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals("sixone\ntwo", e.host.getInnerText().replace('\u00A0', ' ').strip());
        }
    }

    private static Row row(String html, String start) {
        return new Row("true", "", html, start, "", "", "");
    }

    private static void check(String kind, int deviations) throws IOException {
        List<Row> rows = new ArrayList<>(rows("true", kind));
        rows.addAll(rows("plaintext-only", kind));
        assertTrue(rows.size() >= 19, kind + " の行が少ない: " + rows.size());
        List<String> failures = new ArrayList<>();
        Map<String, Integer> byId = new TreeMap<>();
        Map<String, Integer> known = new TreeMap<>();
        for (Row r : rows) {
            try (Editor e = new Editor(r)) {
                String actual = switch (kind) {
                    case "walk" -> e.walk(r);
                    case "text", "atomText" -> quote(e.selection.toString());
                    case "delete" -> e.edit("Delete");
                    default -> e.edit(r.op());
                };
                if (r.result().equals(actual)) continue;
                String reason = deviation(r, actual);
                if (reason != null) {
                    if (!reason.equals(FONT_WIDTH)) known.merge(reason, 1, Integer::sum); // 書体によっては Chrome と一致するので数えない
                    continue;
                }
                failures.add(r.label() + "\n  expected=" + r.result() + "\n  actual  =" + actual);
                byId.merge(r.mode() + "/" + r.id(), 1, Integer::sum);
            }
        }
        assertEquals(0, failures.size(), rows.size() + " 行のうち " + failures.size() + " 行が違う " + byId + "\n" + String.join("\n", failures));
        assertEquals(deviations, known.values().stream().mapToInt(Integer::intValue).sum(), "Chrome に合わせない行の数が変わった: " + known);
    }

    /** 動かす環境の書体（OS・CI）で一致したりしなかったりする違い。 */
    private static final String FONT_WIDTH = "ef の幅が ab の 2 文字目の真ん中に当たり、書体の幅の丸めで決まる";

    /**
     * Chrome に合わせない違いの理由（無ければ null）。どれも Chrome の内部の都合が出た結果で、合わせると行の数か要素が変わる。見える文字は
     * この行でも一致させる（{@link #letters}）。
     */
    private static String deviation(Row r, String actual) {
        if (r.id().equals("spaced") && r.mode().equals("plaintext-only") && (r.op().equals("Ctrl+ArrowLeft") || r.op().equals("Ctrl+Backspace") && r.start().equals("2/0:0"))) {
            return "Chrome は空白だけの行の終わりには止まらず、その前の行まで戻る";
        }
        if (r.kind().equals("walk")) {
            if (!r.op().equals("ArrowUp") || !r.html().endsWith("<div>ef</div>")) return null;
            return r.id().equals("preEnd") ? "Chrome は末尾の改行が作る空の行を飛ばす" : FONT_WIDTH;
        }
        if (r.kind().equals("atomText")) {
            return r.result().replace("\\n", "").equals(actual.replace("\\n", "")) ? "ブロックの境目で終わる選択の、端の改行" : null;
        }
        if (r.id().equals("islandOnlyLine") && r.start().equals("3/0:0") && r.op().equals("Backspace")) {
            return actual.startsWith("\"<div>ab</div><br><span contenteditable=\\\"false\\\">CD</span>ef\"") ? "Chrome は島だけの行へつなぐと、島と行ごと消す（中身を失わない）" : null;
        }
        if (!letters(r.result()).equals(letters(actual))) return null;
        if (r.kind().equals("atom")) return atomDeviation(r, actual);
        if (r.result().contains("<span style=")) return "Chrome は移した文字の見た目を span の style で保つ";
        if (r.mode().equals("plaintext-only")) {
            if (r.result().replaceAll("(?<=[^>])<br></", "</").equals(actual)) return "Chrome は平文だけの編集で、つないだ行の後ろに要らない br を残す";
            if (r.id().equals("inline")) return "Chrome は平文だけの編集で、つないだ行の書式の要素を外す";
            if (r.id().equals("spaced")) return "ブロックの間の空白の節の始めの改行の数え方";
            if (r.id().startsWith("pre")) return "Chrome は空の行へつなぐと、その行を 1 つ上へ詰める";
        }
        return r.id().equals("nested") && r.start().equals("0/1/0:0->1/0:2") ? "Chrome は後ろのブロックごと消すと外側の div も外す" : null;
    }

    /** 打った文字か消した文字の場所（{@link #letters}）と物（画像・島・hr）の並びは同じで、節の分け方か行の分け方だけが違う行。 */
    private static String atomDeviation(Row r, String actual) {
        String want = r.result(), html = want.substring(0, want.lastIndexOf('"')), got = actual.substring(0, actual.lastIndexOf('"'));
        if (html.equals(got)) {
            return afterImage(r.html().contains("<img>"), want.substring(want.lastIndexOf(' ') + 1), actual.substring(actual.lastIndexOf(' ') + 1))
                    ? "画像の直後の点を、Chrome は親の子の番号で表す" : null;
        }
        if (r.id().equals("islands") && r.op().equals("Enter X") && r.start().equals(".:2")) return "Chrome は並ぶ島の間の Enter で、後ろの行を div に入れない";
        if (r.id().equals("imgBlock") && r.mode().equals("plaintext-only") && r.op().equals("Delete")) {
            return got.equals("\"<div>ab<img></div><div>ef</div>") ? "Chrome は平文だけの編集で、つなぐ行の画像を消す（中身を失わない）" : null;
        }
        if (r.id().startsWith("island") && (html.replace("X<br>", "X").equals(got) || html.replace("X\\n", "X").equals(got) || html.replace("<br><div>", "<div>").equals(got))) {
            return "Chrome は島の前に予備の br（平文だけなら改行）を足す";
        }
        return r.id().equals("islandLine") ? "Chrome は選択の終わりの br を消すだけで、行をつながない" : null;
    }

    /** {@code want}（親と、子の番号）と {@code got}（その子の文字の始め）が、同じ画像の直後の点か。 */
    private static boolean afterImage(boolean image, String want, String got) {
        int c = want.lastIndexOf(':');
        String parent = want.substring(0, c);
        return image && got.equals((parent.equals(".") ? "" : parent + "/") + want.substring(c + 1) + ":0");
    }

    /** 結果の中の見える文字（要素・改行・選択の位置を除く）。 */
    private static String letters(String result) {
        return result.substring(0, result.lastIndexOf('"') + 1).replaceAll("<[^>]*>", "").replace("\\n", "");
    }

    private static List<Row> rows(String mode, String kind) throws IOException {
        List<Row> out = new ArrayList<>();
        for (String line : Files.readAllLines(TABLE, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\t", -1);
            assertEquals(7, c.length, "bad row: " + line);
            if (c[0].equals(mode) && c[4].equals(kind)) out.add(new Row(c[0], c[1], c[2].replace("\\n", "\n"), c[3], c[4], c[5], c[6]));
        }
        return out;
    }

    /** 表の 1 行の初めの状態にした編集の根。 */
    private static final class Editor implements AutoCloseable {
        final View view;
        final HTMLElement host;
        final Selection selection;
        final Clipboard clip = Clipboard.inMemory();

        Editor(Row r) {
            view = BulixEngine.html("<!DOCTYPE html><body style='margin:0;font:16px sans-serif'><div id=host style='width:300px' contenteditable='"
                    + r.mode() + "'>" + r.html() + "</div>").size(400, 300).manualTime().build();
            view.frame(0, true);
            view.input().setClipboard(clip);
            host = (HTMLElement) view.window().getDocument().getElementById("host");
            host.focus();
            selection = view.window().getDocument().getSelection();
            if (r.start().equals("all")) {
                selection.selectAllChildren(host);
                return;
            }
            String[] ends = r.start().split("->");
            String a = ends[0], f = ends[ends.length - 1];
            selection.setBaseAndExtent(node(a), offset(a), node(f), offset(f));
        }

        String walk(Row r) {
            String key = r.op().substring(r.op().indexOf('+') + 1);
            int mods = r.op().startsWith("Shift+") ? KeyMods.SHIFT : r.op().startsWith("Ctrl+") ? KeyMods.CONTROL : 0;
            String[] expected = r.result().split(" ");
            List<String> seen = new ArrayList<>();
            for (String want : expected) {
                key(key, key, mods);
                String at = now();
                seen.add(sameSelection(want, at) ? want : at);
            }
            return String.join(" ", seen);
        }

        /**
         * 始点が同じで、終点の間に文字も改行も無いか。Chrome は Shift＋矢印の終点を要素の子の番号で書くことがある（{@code 1:0} と {@code 1/0:0}。
         * 次の行の始めを、行の終わりと区別するための表し方）。
         */
        private boolean sameSelection(String want, String got) {
            String[] w = want.split("->"), g = got.split("->");
            if (w.length != 2 || g.length != 2 || !w[0].equals(g[0])) return false;
            Range between = view.window().getDocument().createRange();
            between.setStart(node(w[1]), offset(w[1]));
            between.setEnd(node(g[1]), offset(g[1])); // 後ろなら終わりへ畳まれる
            String forward = between.toString() + newlines(between);
            between.setStart(node(g[1]), offset(g[1]));
            between.setEnd(node(w[1]), offset(w[1]));
            return (forward + between + newlines(between)).isEmpty();
        }

        private static String newlines(Range r) {
            DocumentFragment f = r.cloneContents();
            return f.querySelector("br") != null ? "\n" : "";
        }

        String edit(String op) {
            if (!op.equals("type")) {
                String key = op.substring(op.indexOf('+') + 1).replace(" X", "");
                key(key, key, op.startsWith("Ctrl+") ? KeyMods.CONTROL : op.startsWith("Shift+") ? KeyMods.SHIFT : 0);
            }
            if (op.equals("type") || op.endsWith(" X")) view.input().dispatch(HostInput.text("X"));
            return quote(host.getInnerHTML()) + " " + now();
        }

        void key(String key, String code, int mods) {
            view.input().dispatch(HostInput.keyDown(key, code, mods));
            view.input().dispatch(HostInput.keyUp(key, code, mods));
        }

        private String now() {
            String a = path(selection.getAnchorNode()) + ":" + selection.getAnchorOffset();
            String f = path(selection.getFocusNode()) + ":" + selection.getFocusOffset();
            return a.equals(f) ? f : a + "->" + f;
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

        private String path(Node node) {
            StringBuilder s = new StringBuilder();
            for (Node n = node; n != host; n = n.getParentNode()) {
                int i = 0;
                for (Node p = n.getPreviousSibling(); p != null; p = p.getPreviousSibling()) i++;
                s.insert(0, s.isEmpty() ? "" + i : i + "/");
            }
            return s.isEmpty() ? "." : s.toString();
        }

        @Override
        public void close() {
            view.close();
        }
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private static String json(String s) {
        return s.substring(1, s.length() - 1).replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
