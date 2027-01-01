package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.transfer.ClipboardEvent;
import io.github.bulixengine.api.transfer.ClipboardEventInit;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.InputEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * コピー・切り取り・貼り付けのキーで起きるイベントと、受け手がしたことの後の結果を、実機の Chrome の表（{@code chrome_comparison/activation/chrome-clipboard.txt}。
 * {@code scripts/chrome-recordings/clipboard-events.mjs}）と突き合わせる（BX-376）。所と受け手の名前は道具と同じ。わざと違える所は {@link #DIFFERENT} に理由を書く。
 */
class ClipboardEventsChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/activation/chrome-clipboard.txt");
    private static final String PAGE = "<div id=host contenteditable>abcdef</div><div id=plain contenteditable=plaintext-only>abcdef</div><p id=p>paragraph</p><input id=line value=abcdef>"
            + "<textarea id=area>abcdef</textarea><input id=pw type=password value=abcdef><input id=ro readonly value=abcdef><button id=b>b</button><textarea id=seed></textarea>";

    /** Chrome の結果をこちらの書き方へ直す置き換え（正規表現 → 置き換え）と、違う理由。 */
    private static final Map<String, String[]> DIFFERENT = new LinkedHashMap<>();

    static {
        DIFFERENT.put("(?<==(?:bcd|ara)) \\+html", new String[] {"", "選んだ所のコピーは文字だけ（Chrome は text/html も作る。計画書 §1.4 の制限）"});
        DIFFERENT.put("a<b>H</b>ef \\| host 1-1", new String[] {"aHef | host 2-2", "書式のある中身も、文字だけを貼る（計画書 §1.4 の制限）"});
        DIFFERENT.put("ab<b>H</b>cdef \\| host 1-1", new String[] {"abHcdef | host 3-3", "同じ（キャレットだけの貼り付け）"});
    }

    private static final Map<String, Consumer<Page>> PLACES = new LinkedHashMap<>();
    private static final Map<String, Handler> HANDLERS = new LinkedHashMap<>();

    private interface Handler { void on(Page p, ClipboardEvent e); }

    static {
        PLACES.put("host 1-4", p -> p.text("host", 1, 4));
        PLACES.put("host 2", p -> p.text("host", 2, 2));
        PLACES.put("plain 1-4", p -> p.text("plain", 1, 4));
        PLACES.put("line 1-4", p -> p.field("line", 1, 4));
        PLACES.put("line 2", p -> p.field("line", 2, 2));
        PLACES.put("area 1-4", p -> p.field("area", 1, 4));
        PLACES.put("pw 1-4", p -> p.field("pw", 1, 4));
        PLACES.put("ro 1-4", p -> p.field("ro", 1, 4));
        PLACES.put("p 1-4", p -> p.select("p", 1, 4));
        PLACES.put("b", p -> p.el("b").focus());
        PLACES.put("b+p 1-4", p -> { p.el("b").focus(); p.select("p", 1, 4); });
        PLACES.put("none", p -> { });

        HANDLERS.put("none", (p, e) -> { });
        HANDLERS.put("prevent", (p, e) -> e.preventDefault());
        HANDLERS.put("set", (p, e) -> e.getClipboardData().setData("text/plain", "SET"));
        HANDLERS.put("set+prevent", (p, e) -> { e.getClipboardData().setData("text/plain", "SET"); e.preventDefault(); });
        HANDLERS.put("own+prevent", (p, e) -> { e.getClipboardData().setData("application/x-own", "OWN"); e.preventDefault(); });
        HANDLERS.put("html+prevent", (p, e) -> {
            e.getClipboardData().setData("text/html", "<b>H</b>");
            e.getClipboardData().setData("text/plain", "H");
            e.getClipboardData().setData("application/x-own", "OWN");
            e.preventDefault();
        });
        HANDLERS.put("clear", (p, e) -> e.getClipboardData().clearData());
        HANDLERS.put("focusLine", (p, e) -> p.el("line").focus());
        HANDLERS.put("throw", (p, e) -> { throw new IllegalStateException("page"); });
    }

    /** 形式と文字（書き方は道具と同じ）。 */
    private static String data(@Nullable DataTransfer t) {
        if (t == null) return "null";
        return t.getTypes().stream().filter(x -> !x.equals("text/html")).map(x -> x + "=" + t.getData(x)).collect(Collectors.joining(",", "{", ""))
                + (t.getTypes().contains("text/html") ? " +html" : "") + "}";
    }

    /** 頁 1 枚。クリップボードは窓のもの（文字だけを受ける）。 */
    private static final class Page implements AutoCloseable {
        final List<String> errors = new ArrayList<>();
        final View view = BulixEngine.html("<!DOCTYPE html><style>*{margin:0}</style><body>" + PAGE).size(400, 400).manualTime().onError(r -> errors.add(r.toString())).build();
        final Document d = view.window().getDocument();
        List<String> log = new ArrayList<>();
        String on = "", how = "";
        @Nullable DataTransfer kept;

        Page() {
            view.input().setClipboard(Clipboard.inMemory());
            for (String type : List.of("copy", "cut", "paste")) d.addEventListener(type, e -> clipboard((ClipboardEvent) e), true);
            for (String type : List.of("beforeinput", "input")) {
                d.addEventListener(type, e -> {
                    InputEvent in = (InputEvent) e;
                    log.add(type + ":" + in.getInputType() + "@" + name(e) + " data=" + (in.getData() == null ? "null" : "\"" + in.getData() + "\"") + " transfer=" + data(in.getDataTransfer()));
                }, true);
            }
            view.frame(0, true);
        }

        private void clipboard(ClipboardEvent e) {
            String was = data(e.getClipboardData());
            int at = log.size();
            log.add(e.getType() + "@" + name(e) + ":" + (e.isBubbles() ? "b" : "") + (e.isCancelable() ? "c" : "") + (e.isComposed() ? "o" : "") + was);
            kept = e.getClipboardData();
            if (!e.getType().equals(on)) return;
            try {
                HANDLERS.get(how).on(this, e);
            } finally {
                String now = data(e.getClipboardData());
                if (!now.equals(was)) log.set(at, log.get(at) + ">" + now);
            }
        }

        private static String name(Event e) {
            Element at = (Element) e.getTarget();
            return at.getId().isEmpty() ? at.getTagName().toUpperCase(java.util.Locale.ROOT) : at.getId();
        }

        HTMLElement el(String id) { return (HTMLElement) d.getElementById(id); }

        void select(String id, int from, int to) { d.getSelection().setBaseAndExtent(el(id).getFirstChild(), from, el(id).getFirstChild(), to); }

        void text(String id, int from, int to) {
            el(id).focus();
            select(id, from, to);
        }

        void field(String id, int from, int to) {
            el(id).focus();
            if (el(id) instanceof HTMLInputElement i) i.setSelectionRange(from, to);
            else ((HTMLTextAreaElement) el(id)).setSelectionRange(from, to);
        }

        void key(String key) {
            view.input().dispatch(HostInput.keyDown(key, "Key" + key.toUpperCase(java.util.Locale.ROOT), KeyMods.CONTROL));
            view.input().dispatch(HostInput.keyUp(key, "Key" + key.toUpperCase(java.util.Locale.ROOT), KeyMods.CONTROL));
        }

        private String value(String id) {
            return el(id) instanceof HTMLInputElement i ? i.getValue() : el(id) instanceof HTMLTextAreaElement a ? a.getValue() : el(id).getInnerHTML();
        }

        private String selected() {
            if (d.getActiveElement() instanceof HTMLInputElement i) return i.getSelectionStart() + "-" + i.getSelectionEnd();
            if (d.getActiveElement() instanceof HTMLTextAreaElement a) return a.getSelectionStart() + "-" + a.getSelectionEnd();
            Selection s = d.getSelection();
            return s.getRangeCount() == 0 ? "-" : s.getAnchorOffset() + "-" + s.getFocusOffset();
        }

        /** 組 1 つを行い、表の行の右側を返す。 */
        String run(String type, String place, String handler) {
            on = "copy";
            how = "html+prevent";
            el("seed").focus();
            key("c");
            el("seed").blur();
            log = new ArrayList<>();
            kept = null;
            on = type;
            how = handler;
            ((HTMLInputElement) el("line")).setSelectionRange(6, 6);
            PLACES.get(place).accept(this);
            key(type.equals("copy") ? "c" : type.equals("cut") ? "x" : "v");
            String values = List.of("host", "plain", "line", "area", "pw", "ro").stream().filter(id -> !value(id).equals("abcdef")).map(id -> id + "=" + value(id)).collect(Collectors.joining(" "));
            Element active = d.getActiveElement();
            String out = String.join("; ", log) + " | " + (values.isEmpty() ? "=" : values) + " | "
                    + (active == null || active.getId().isEmpty() ? "BODY" : active.getId()) + " " + selected() + (kept == null ? " | -" : " | after " + data(kept));
            on = "";
            log = new ArrayList<>();
            el("seed").focus();
            key("v");
            return out + " | board " + log.getFirst().replaceFirst("^paste@seed:bco", "");
        }

        @Override public void close() { view.close(); }
    }

    /** 頁が作ったイベント（送っても、クリップボードの操作は起きない）。 */
    @Test
    void anEventMadeByThePageActsLikeChrome() throws IOException {
        List<String> got = new ArrayList<>();
        try (Page p = new Page()) {
            Window w = p.view.window();
            HTMLInputElement line = (HTMLInputElement) p.el("line");
            got.add("new type => " + made(w.newClipboardEvent("copy")));
            got.add("new init => " + made(w.newClipboardEvent("paste", new ClipboardEventInit().setClipboardData(with(w, "T")).setBubbles(true).setCancelable(true))));
            line.focus();
            DataTransfer t = with(w, "T");
            line.dispatchEvent(w.newClipboardEvent("paste", new ClipboardEventInit().setClipboardData(t).setBubbles(true).setCancelable(true)));
            got.add("new dispatch paste => " + line.getValue() + " " + data(t));
            line.select();
            DataTransfer empty = w.newDataTransfer();
            line.dispatchEvent(w.newClipboardEvent("cut", new ClipboardEventInit().setClipboardData(empty).setBubbles(true).setCancelable(true)));
            got.add("new dispatch cut => " + line.getValue() + " " + data(empty));
        }
        assertEquals(Files.readAllLines(TABLE).stream().filter(s -> s.startsWith("new ")).toList(), got);
    }

    private static DataTransfer with(Window w, String text) {
        DataTransfer t = w.newDataTransfer();
        t.setData("text/plain", text);
        return t;
    }

    private static String made(ClipboardEvent e) {
        return e.getType() + " " + (e.isBubbles() ? "b" : "") + (e.isCancelable() ? "c" : "") + (e.isComposed() ? "o" : "") + " " + data(e.getClipboardData());
    }

    @Test
    void everyKeyActsLikeChrome() throws IOException {
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        Set<String> used = new HashSet<>();
        int rows = 0;
        for (String line : Files.readAllLines(TABLE)) {
            int arrow = line.indexOf(" => ");
            if (line.startsWith("#") || line.startsWith("new ") || arrow < 0) continue;
            rows++;
            String key = line.substring(0, arrow), want = line.substring(arrow + 4);
            for (var e : DIFFERENT.entrySet()) {
                String now = want.replaceAll(e.getKey(), e.getValue()[0]);
                if (!now.equals(want)) used.add(e.getKey());
                want = now;
            }
            int first = key.indexOf(' '), last = key.lastIndexOf(' ');
            String place = key.substring(first + 1, last), handler = key.substring(last + 1), got;
            try (Page p = new Page()) {
                got = p.run(key.substring(0, first), place, handler);
                if (p.errors.size() != (handler.equals("throw") && p.kept != null && !place.startsWith("pw") ? 1 : handler.equals("throw") && key.startsWith("paste") ? 1 : 0)) got += " errors " + p.errors;
            }
            if (!got.equals(want)) wrong.computeIfAbsent(key.substring(0, last), k -> new ArrayList<>()).add(handler + "\n      Chrome " + want + "\n      今     " + got);
        }
        assertTrue(rows >= 324, "表の件数が少ない: " + rows);
        StringBuilder out = new StringBuilder();
        wrong.forEach((name, list) -> out.append("\n").append(name).append("\n    ").append(String.join("\n    ", list)));
        assertEquals("", out.toString());
        assertEquals(DIFFERENT.keySet(), used, "もう違わない所の理由は消す");
    }
}
