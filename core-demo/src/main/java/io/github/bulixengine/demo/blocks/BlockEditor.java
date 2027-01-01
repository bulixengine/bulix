package io.github.bulixengine.demo.blocks;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FileList;
import java.util.ArrayList;
import java.util.List;

/**
 * ブロックの置き場（{@code #palette}）・スクリプト（{@code #script}）・書き出しの取っ手（{@code #export}）のドラッグ＆ドロップ。
 * 公開の DOM（{@code DragEvent}・{@code DataTransfer}）だけで書く。
 * <ul>
 *   <li>置き場からスクリプトへ: 新しいブロック（コピー）。ブロックの上に落とすとその前へ、空いた所なら最後へ</li>
 *   <li>スクリプトの中: 並べ替え（移動）。置き場へ戻すと消す</li>
 *   <li>外からスクリプトへ: テキストファイル・文字（1 行 1 命令）を読み込む（中身は {@code drop} で初めて読む）</li>
 *   <li>スクリプトから外へ: 取っ手を他のアプリへドラッグすると命令の文字（{@code text/plain}）を渡す</li>
 * </ul>
 */
final class BlockEditor {
    /** ビューの中のドラッグだけが持つ種類（外のドラッグとの区別）。値は {@code new:命令:引数} か {@code move:要素の id}。 */
    static final String BLOCK_TYPE = "application/x-block";

    private final Document doc;
    private final Element palette, script, log;
    private final Runnable onChange;
    private int nextId = 1;
    /** スクリプトから持ち上げているブロック（保護の段階では {@code getData} を読めないので自分で覚える）。 */
    private Element lifted;

    BlockEditor(Window window, Runnable onChange) {
        this.doc = window.getDocument();
        this.palette = doc.getElementById("palette");
        this.script = doc.getElementById("script");
        this.log = doc.getElementById("log");
        this.onChange = onChange;
        for (Node n : palette.querySelectorAll(".block")) wirePaletteBlock((Element) n);
        doc.addEventListener("drop", e -> droppedInside = true, true); // 捕捉の段: 頁の中のどの受け手でも
        wireScript();
        wireTrash();
        wireExport();
    }

    /** スクリプトの命令の並び（文書の順）。 */
    List<Program.Command> commands() {
        List<Program.Command> out = new ArrayList<>();
        for (Element b : blocks()) out.add(commandOf(b));
        return out;
    }

    /** スクリプトのブロックの要素（文書の順）。 */
    List<Element> blocks() {
        List<Element> out = new ArrayList<>();
        for (Node n : script.querySelectorAll(".block")) out.add((Element) n);
        return out;
    }

    void clear() {
        lifted = null;
        script.replaceChildren();
        changed();
    }

    void say(String text) {
        log.setTextContent(text);
    }

    // ---- 置き場 ----

    private void wirePaletteBlock(Element b) {
        b.addEventListener("dragstart", e -> {
            DataTransfer dt = dataTransfer(e);
            Program.Command c = commandOf(b);
            lifted = null; // 置き場からのコピー
            dt.setEffectAllowed("copy");
            dt.setData(BLOCK_TYPE, "new:" + c.op() + ":" + c.arg());
            dt.setData("text/plain", c.text());
        });
    }

    /** 置き場はごみ箱を兼ねる: スクリプトのブロックを戻すと消す。 */
    private void wireTrash() {
        palette.addEventListener("dragover", e -> {
            if (lifted == null) return;
            dataTransfer(e).setDropEffect("move");
            palette.getClassList().add("trash-over");
            e.preventDefault();
        });
        palette.addEventListener("dragleave", e -> palette.getClassList().remove("trash-over"));
        palette.addEventListener("drop", e -> {
            palette.getClassList().remove("trash-over");
            if (lifted == null) return;
            say("「" + commandOf(lifted).label() + "」を消した");
            lifted.remove(); // 文書から外れた元の要素には dragend が来ない（HTML の作法）ので、ここで持ち上げを終える
            lifted = null;
            e.preventDefault();
            changed();
        });
    }

    // ---- スクリプト ----

    private Element makeBlock(Program.Command c) {
        Element b = doc.createElement("div");
        b.setAttribute("class", "block op-" + c.op());
        b.setAttribute("draggable", "true");
        b.setAttribute("data-op", c.op());
        b.setAttribute("data-arg", Integer.toString(c.arg()));
        b.setId("s" + nextId++);
        b.setTextContent(c.label());
        b.addEventListener("dragstart", e -> {
            DataTransfer dt = dataTransfer(e);
            dt.setEffectAllowed("copyMove");
            dt.setData(BLOCK_TYPE, "move:" + b.getId());
            dt.setData("text/plain", commandOf(b).text());
            lifted = b;
            droppedInside = false;
            b.getClassList().add("dragging");
        });
        b.addEventListener("dragend", e -> {
            b.getClassList().remove("dragging");
            lifted = null;
            clearMarkers();
            String effect = dataTransfer(e).getDropEffect();
            if (b.isConnected() && !effect.equals("none") && !droppedInside) {
                say("「" + commandOf(b).label() + "」を外へ渡した（" + effect + "）");
            }
        });
        return b;
    }

    /** 今のドラッグがこの文書の中のどこかで受け取られたか（{@code drop} は受けた所にだけ来る。{@code dragend} が外へ落ちたかを見分ける）。 */
    private boolean droppedInside;

    private void wireScript() {
        script.addEventListener("dragenter", this::acceptOnScript);
        script.addEventListener("dragover", this::acceptOnScript);
        script.addEventListener("dragleave", e -> {
            if (e.getTarget() == script) clearMarkers();
        });
        script.addEventListener("drop", e -> {
            Element before = blockUnder(e);
            clearMarkers();
            DataTransfer dt = dataTransfer(e);
            e.preventDefault();
            if (dt.getTypes().contains(BLOCK_TYPE)) {
                dropBlock(dt.getData(BLOCK_TYPE), before);
            } else if (dt.getFiles().getLength() > 0) {
                dropFiles(dt.getFiles(), before);
            } else if (dt.getTypes().contains("text/plain")) {
                insertText(dt.getData("text/plain"), before, "外から落とした文字");
            }
        });
    }

    private void acceptOnScript(Event e) {
        DataTransfer dt = dataTransfer(e);
        List<String> types = dt.getTypes();
        boolean ours = types.contains(BLOCK_TYPE);
        if (!ours && !types.contains("Files") && !types.contains("text/plain")) return;
        dt.setDropEffect(lifted != null ? "move" : "copy");
        e.preventDefault();
        clearMarkers();
        Element before = blockUnder(e);
        if (before != null && before != lifted) before.getClassList().add("insert-before");
        else if (before == null) script.getClassList().add("append-here");
    }

    private void dropBlock(String value, Element before) {
        if (value.startsWith("new:")) {
            String[] p = value.split(":");
            Program.Command c = new Program.Command(p[1], Integer.parseInt(p[2]));
            script.insertBefore(makeBlock(c), before);
            say("「" + c.label() + "」を置いた");
        } else if (value.startsWith("move:")) {
            Element b = doc.getElementById(value.substring("move:".length()));
            if (b == null || b == before) return;
            script.insertBefore(b, before);
            say("「" + commandOf(b).label() + "」を動かした");
        }
        changed();
    }

    private void dropFiles(FileList files, Element before) {
        for (int i = 0; i < files.getLength(); i++) {
            File f = files.item(i);
            if (f == null) continue;
            String from = "ファイル " + f.getName() + "（" + f.getSize() + " B）";
            f.text().thenAccept(text -> insertText(text, before, from));
        }
    }

    private void insertText(String text, Element before, String from) {
        Program.Parsed parsed = Program.parse(text);
        for (Program.Command c : parsed.commands()) script.insertBefore(makeBlock(c), before);
        say(from + " から " + parsed.commands().size() + " 個のブロックを読み込んだ"
                + (parsed.skipped() > 0 ? "（読めない行 " + parsed.skipped() + "）" : ""));
        changed();
    }

    // ---- 書き出し ----

    private void wireExport() {
        Element export = doc.getElementById("export");
        export.addEventListener("dragstart", e -> {
            DataTransfer dt = dataTransfer(e);
            dt.setEffectAllowed("copy");
            dt.setData("text/plain", Program.format(commands()));
            lifted = null;
            droppedInside = false;
        });
        export.addEventListener("dragend", e -> {
            String effect = dataTransfer(e).getDropEffect();
            if (droppedInside) return; // この頁の中へ落とした（読み込みの知らせが出ている）
            say(effect.equals("none") ? "書き出しは受け取られなかった"
                    : commands().size() + " 個の命令を文字で外へ渡した（" + effect + "）");
        });
    }

    // ---- 部品 ----

    private void changed() {
        indent();
        onChange.run();
    }

    /** くりかえしの中を字下げする。 */
    private void indent() {
        int depth = 0;
        for (Element b : blocks()) {
            String op = b.getAttribute("data-op");
            if ("end".equals(op)) depth = Math.max(0, depth - 1);
            b.getStyle().setProperty("margin-left", depth * 20 + "px");
            if ("repeat".equals(op)) depth++;
        }
    }

    private void clearMarkers() {
        script.getClassList().remove("append-here");
        for (Element b : blocks()) b.getClassList().remove("insert-before");
    }

    /** イベントの的を含むスクリプトのブロック（無ければ null＝最後へ）。 */
    private Element blockUnder(Event e) {
        if (!(e.getTarget() instanceof Element t)) return null;
        Element b = t.closest(".block");
        return b != null && b.getParentElement() == script ? b : null;
    }

    private static Program.Command commandOf(Element b) {
        return new Program.Command(b.getAttribute("data-op"), Integer.parseInt(b.getAttribute("data-arg")));
    }

    private static DataTransfer dataTransfer(Event e) {
        return ((DragEvent) e).getDataTransfer();
    }
}
