package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import io.github.bulixengine.core.l5_host.user_input.ClipboardInput;
import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.KeyCodes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * 編集の根を 1 つ持つ文書と、その平文（{@link EditText}）・選択・編集の操作（{@link EditTextTest}・{@link EditPropertyTest} の道具。BX-381）。
 * 境界点は {@code 0/1:2}（編集の根からの子の番号と、その中の位置。根そのものは {@code .:2}）で書く。
 */
final class EditLab implements AutoCloseable {
    /** でたらめな文書の部品: 編集の位置が箱の種類で変わるもの全部。{@code </>} は、開いている要素を 1 つ閉じる。 */
    private static final String[] PIECES = {
            "ab", " ", "  c", "d ", "\n  ", "x y", "<br>", "<img style='width:9px;height:9px'>", "<hr>", "<b>", "</>", "<i>", "<div>", "<p>",
            "<span contenteditable=false>IS</span>", "<div contenteditable=false>BL</div>", "<span style='display:inline-block'>", "<span style='float:left'>",
            "<pre>", "<span style='white-space:pre-line'>", "<ul><li>", "<table><tr><td>", "\u00df", "<span style='text-transform:uppercase'>", "<!--c-->",
            "<div style='position:absolute'></div>", "<button>", "<img style='float:left;width:5px;height:5px'>", "<select><option>o</select>",
            "<span style='display:contents'>", "<span style='display:block'>"};

    /** 操作（{@link #run}。ほかに {@code insert X} は X の貼り付け、{@code compose X} は X の変換と確定）。打つ文字・Enter・削除・切り取り・1 行と 2 行の貼り付け・変換の確定と取り消し。 */
    static final String[] EDITS = {"type X", "type  ", "type x y", "Enter", "Shift+Enter", "Backspace", "Delete", "Ctrl+Backspace", "Ctrl+Delete", "cut",
            "paste", "paste lines", "ime", "ime cancel"};

    final EngineView view = new EngineView("edit-lab");
    final UiInput input;
    final TextEditController edit;
    final HtmlNode host;
    final Clipboard clipboard = Clipboard.inMemory();
    /** 直近に読んだ平文（{@link #read}）。 */
    EditText text;

    EditLab(String mode, String html) {
        this(mode, html, "");
    }

    /** {@code after} は、編集の根の後ろに置く要素（入力欄ほか）。 */
    EditLab(String mode, String html, String after) {
        view.loadLocalHtml("<!DOCTYPE html><body style='margin:0;font:16px sans-serif'><div id=host style='width:300px' contenteditable='" + mode + "'>" + html
                + "</div>" + after, 400, 300);
        input = new UiInput(view);
        edit = input.textEdit();
        input.device().clipboard(clipboard);
        host = view.findNode("host");
        input.focus().focus(host, false);
        read();
    }

    /** 箱の種類をでたらめに重ねた、編集の根の中身。 */
    static String document(Random r) {
        StringBuilder out = new StringBuilder();
        Deque<String> open = new ArrayDeque<>();
        for (int i = 0, n = 2 + r.nextInt(10); i < n; i++) {
            String s = PIECES[r.nextInt(PIECES.length)];
            if (s.equals("</>")) {
                if (!open.isEmpty()) out.append(open.pop());
                continue;
            }
            out.append(s);
            if (s.endsWith("<li>")) open.push("</li></ul>");
            else if (s.endsWith("<td>")) open.push("</td></tr></table>");
            else if (s.startsWith("<") && !s.contains("</") && !s.matches("<(br|img|hr|!).*")) open.push("</" + s.substring(1).split("[ >]")[0] + ">");
        }
        while (!open.isEmpty()) out.append(open.pop());
        return out.toString();
    }

    /** 今の DOM の平文（変わらない部分は前回のものを使う）。 */
    EditText read() {
        view.queryFrame();
        return text = EditText.of(view.boxOf(host), text);
    }

    // ---- 選択 ----

    HtmlSelection selection() {
        return (HtmlSelection) ((HtmlDocument) host.getOwnerDocument()).getSelection();
    }

    void select(DomPoint anchor, DomPoint focus) {
        selection().setBaseAndExtent(anchor.node(), anchor.offset(), focus.node(), focus.offset());
    }

    /** 選択の動く端の、平文の位置。 */
    int focus() {
        return text.offsetOf(DomSelectionNav.focusPoint(selection()));
    }

    // ---- 境界点の書き方 ----

    DomPoint point(String at) {
        int colon = at.indexOf(':');
        HtmlNode n = host;
        if (colon > 1 || at.charAt(0) != '.') for (String i : at.substring(0, colon).split("/")) n = n.children().get(Integer.parseInt(i));
        return new DomPoint(n, Integer.parseInt(at.substring(colon + 1)));
    }

    String path(DomPoint p) {
        StringBuilder s = new StringBuilder();
        for (HtmlNode n = p.node(); n != host; n = n.parent()) s.insert(0, n.indexInParent() + (s.isEmpty() ? "" : "/"));
        return (s.isEmpty() ? "." : s) + ":" + p.offset();
    }

    /** 編集の根の中の全ての境界点（文書の順）。 */
    List<DomPoint> points() {
        List<DomPoint> out = new ArrayList<>();
        points(host, out);
        return out;
    }

    private static void points(HtmlNode n, List<DomPoint> out) {
        if (n instanceof HtmlText t) {
            for (int i = 0; i <= t.getLength(); i++) out.add(new DomPoint(n, i));
            return;
        }
        for (int i = 0; i <= n.children().size(); i++) {
            out.add(new DomPoint(n, i));
            if (i < n.children().size()) points(n.children().get(i), out);
        }
    }

    // ---- 操作 ----

    /** 操作 1 つ（{@link #EDITS}・{@code undo}・{@code redo}）を、キーと変換の入口から行う。 */
    void run(String op) {
        run(host, op);
    }

    void run(HtmlNode target, String op) {
        switch (op) {
            case "Enter" -> edit.key(target, KeyCodes.ENTER, 0);
            case "Shift+Enter" -> edit.key(target, KeyCodes.ENTER, KeyCodes.MOD_SHIFT);
            case "Backspace" -> edit.key(target, KeyCodes.BACKSPACE, 0);
            case "Delete" -> edit.key(target, KeyCodes.DELETE, 0);
            case "Ctrl+Backspace" -> edit.key(target, KeyCodes.BACKSPACE, KeyCodes.MOD_CONTROL);
            case "Ctrl+Delete" -> edit.key(target, KeyCodes.DELETE, KeyCodes.MOD_CONTROL);
            case "cut" -> clip(target, ClipboardInput.Operation.CUT);
            case "undo" -> edit.key(target, 'Z', KeyCodes.MOD_CONTROL);
            case "redo" -> edit.key(target, 'Y', KeyCodes.MOD_CONTROL);
            case "paste", "paste lines" -> {
                clipboard.set(inserted(op));
                clip(target, ClipboardInput.Operation.PASTE);
            }
            case String s when s.startsWith("insert ") -> {
                clipboard.set(inserted(op));
                clip(target, ClipboardInput.Operation.PASTE);
            }
            case String s when s.startsWith("compose ") -> compose(target, "k", inserted(op), inserted(op));
            case "ime" -> compose(target, "k", "か ", "かな", inserted(op));
            case "ime cancel" -> compose(target, "k", "", "ka", "");
            default -> edit.type(target, inserted(op));
        }
    }

    /** クリップボードの操作は、フォーカスのある対象に働く。 */
    private void clip(HtmlNode target, ClipboardInput.Operation op) {
        if (input.focus().focused() != target) input.focus().focus(target, false);
        input.clipboard().run(op, false);
    }

    /** 変換 1 回: 未確定の文字列を順に替え、最後の文字列で終える。 */
    private void compose(HtmlNode target, String... steps) {
        edit.compositionStart(target);
        for (int i = 0; i < steps.length - 1; i++) edit.compositionUpdate(target, steps[i], steps[i].length());
        edit.compositionEnd(target, steps[steps.length - 1]);
    }

    /** 操作 {@code op} が入れる文字列。 */
    static String inserted(String op) {
        return switch (op) {
            case "Enter", "Shift+Enter" -> "\n";
            case "paste" -> "PQ";
            case "paste lines" -> "P\nQ";
            case "ime" -> "仮名";
            default -> op.startsWith("type ") || op.startsWith("insert ") || op.startsWith("compose ") ? op.substring(op.indexOf(' ') + 1) : "";
        };
    }

    // ---- 木の写し ----

    /** ある時の文書の木（節の実体・文字列・欄の値）と、編集の対象の選択。 */
    record Snapshot(List<HtmlNode> nodes, List<String> data, String html, TargetEditor.Selected selection, String at) {
        /** 同じ節が同じ中身で同じ所に並ぶか（作り直した節なら、中身が同じでも違う）。 */
        boolean sameTree(Snapshot o) {
            if (nodes.size() != o.nodes.size() || !data.equals(o.data)) return false;
            for (int i = 0; i < nodes.size(); i++) if (nodes.get(i) != o.nodes.get(i)) return false;
            return true;
        }

        @Override
        public String toString() {
            return shown(html) + " @" + at;
        }
    }

    Snapshot snapshot() {
        return snapshot(host);
    }

    Snapshot snapshot(HtmlNode target) {
        List<HtmlNode> nodes = new ArrayList<>();
        List<String> data = new ArrayList<>();
        copy(host.parent(), 0, nodes, data);
        TargetEditor.Selected s = edit.editor(target).selected(target);
        String at = target == host ? path(s.anchor()) + "->" + path(s.focus()) : target.tag + " " + s.anchor().offset() + "->" + s.focus().offset();
        return new Snapshot(nodes, data, HtmlMarkup.getInnerHTML(host), s, at);
    }

    static void copy(HtmlNode n, int depth, List<HtmlNode> nodes, List<String> data) {
        nodes.add(n);
        data.add(depth + (n instanceof HtmlText t ? "'" + t.getData() : n.tag + " " + n.getAttributeOr("style", "") + " " + n.getAttributeOr("value", "")));
        for (HtmlNode c : n.children()) copy(c, depth + 1, nodes, data);
    }

    /** 平文を 1 行で読める形にする（物は {@code *}）。 */
    static String shown(String text) {
        return text.replace("\n", "\\n").replace('\u00A0', '_').replace(EditParagraph.OBJECT, '*');
    }

    @Override
    public void close() {
        view.close();
    }
}
