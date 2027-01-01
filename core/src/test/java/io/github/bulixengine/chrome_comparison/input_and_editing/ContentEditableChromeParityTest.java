package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.event.CompositionEvent;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.selection.StaticRange;
import io.github.bulixengine.api.transfer.InputEvent;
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
 * {@code contenteditable} の実測表（{@code core/src/test/resources/chrome_comparison/contenteditable/chrome-reference.txt}。
 * 実機の Chrome で取得）と公開 API だけで照合する試験（BX-361E）。
 */
class ContentEditableChromeParityTest {
    private static final Path REF = Path.of("core/src/test/resources/chrome_comparison/contenteditable/chrome-reference.txt");

    private record CaseDef(String html, String aPath, int aOff, String fPath, int fOff, boolean prevent, List<String[]> ops) {}

    private static final Map<String, CaseDef> CASES = buildCases();

    private static Map<String, CaseDef> buildCases() {
        Map<String, CaseDef> m = new LinkedHashMap<>();
        m.put("insert_text", new CaseDef("hello", "0", 2, "0", 2, false, List.<String[]>of(new String[]{"type", "X"})));
        m.put("insert_text_empty", new CaseDef("", ".", 0, ".", 0, false, List.<String[]>of(new String[]{"type", "a"})));
        m.put("insert_text_replaces_selection", new CaseDef("hello", "0", 1, "0", 4, false, List.<String[]>of(new String[]{"type", "Z"})));
        m.put("delete_backward", new CaseDef("hello", "0", 3, "0", 3, false, List.<String[]>of(new String[]{"key", "Backspace", "0"})));
        m.put("delete_backward_at_start", new CaseDef("hello", "0", 0, "0", 0, false, List.<String[]>of(new String[]{"key", "Backspace", "0"})));
        m.put("delete_forward", new CaseDef("hello", "0", 2, "0", 2, false, List.<String[]>of(new String[]{"key", "Delete", "0"})));
        m.put("delete_forward_at_end", new CaseDef("hello", "0", 5, "0", 5, false, List.<String[]>of(new String[]{"key", "Delete", "0"})));
        m.put("delete_word_backward", new CaseDef("hello world", "0", 11, "0", 11, false, List.<String[]>of(new String[]{"key", "Backspace", "C"})));
        m.put("delete_word_forward", new CaseDef("hello world", "0", 0, "0", 0, false, List.<String[]>of(new String[]{"key", "Delete", "C"})));
        m.put("enter_split_mid", new CaseDef("hello world", "0", 5, "0", 5, false, List.<String[]>of(new String[]{"key", "Enter", "0"})));
        m.put("enter_split_end", new CaseDef("hello", "0", 5, "0", 5, false, List.<String[]>of(new String[]{"key", "Enter", "0"})));
        m.put("enter_split_start", new CaseDef("hello", "0", 0, "0", 0, false, List.<String[]>of(new String[]{"key", "Enter", "0"})));
        m.put("enter_split_in_div", new CaseDef("<div>hello</div>", "0/0", 2, "0/0", 2, false, List.<String[]>of(new String[]{"key", "Enter", "0"})));
        m.put("enter_split_empty", new CaseDef("", ".", 0, ".", 0, false, List.<String[]>of(new String[]{"key", "Enter", "0"})));
        m.put("shift_enter_mid", new CaseDef("hello", "0", 2, "0", 2, false, List.<String[]>of(new String[]{"key", "Enter", "S"})));
        m.put("shift_enter_end", new CaseDef("hello", "0", 5, "0", 5, false, List.<String[]>of(new String[]{"key", "Enter", "S"})));
        m.put("delete_across_nodes", new CaseDef("<b>foo</b><i>bar</i>", "0/0", 1, "1/0", 2, false, List.<String[]>of(new String[]{"key", "Backspace", "0"})));
        m.put("delete_across_blocks", new CaseDef("<div>alpha</div><div>beta</div>", "0/0", 2, "1/0", 2, false, List.<String[]>of(new String[]{"key", "Backspace", "0"})));
        m.put("delete_backward_merge_blocks", new CaseDef("<div>alpha</div><div>beta</div>", "1/0", 0, "1/0", 0, false, List.<String[]>of(new String[]{"key", "Backspace", "0"})));
        m.put("delete_forward_merge_blocks", new CaseDef("<div>alpha</div><div>beta</div>", "0/0", 5, "0/0", 5, false, List.<String[]>of(new String[]{"key", "Delete", "0"})));
        m.put("paste_plain_single", new CaseDef("hello", "0", 2, "0", 2, false, List.<String[]>of(new String[]{"paste", "XYZ"})));
        m.put("paste_plain_multiline", new CaseDef("hello", "0", 2, "0", 2, false, List.<String[]>of(new String[]{"paste", "line1\nline2"})));
        m.put("ime_composition", new CaseDef("ab", "0", 1, "0", 1, false, List.of(
                new String[]{"ime", "にほん", "3"},
                new String[]{"ime", "日本", "2"},
                new String[]{"imeEnd", "日本"}
        )));
        m.put("undo_redo_insert", new CaseDef("hello", "0", 2, "0", 2, false, List.of(
                new String[]{"type", "X"},
                new String[]{"key", "z", "C"},
                new String[]{"key", "y", "C"}
        )));
        m.put("undo_redo_delete", new CaseDef("hello", "0", 3, "0", 3, false, List.of(
                new String[]{"key", "Backspace", "0"},
                new String[]{"key", "z", "C"},
                new String[]{"key", "y", "C"}
        )));
        m.put("undo_redo_enter", new CaseDef("hello", "0", 2, "0", 2, false, List.of(
                new String[]{"key", "Enter", "0"},
                new String[]{"key", "z", "C"},
                new String[]{"key", "y", "C"}
        )));
        m.put("beforeinput_prevent", new CaseDef("hello", "0", 2, "0", 2, true, List.<String[]>of(new String[]{"type", "X"})));
        return m;
    }

    @Test
    void everyChromeReferenceRowMatches() throws IOException {
        List<String> lines = Files.readAllLines(REF, StandardCharsets.UTF_8);
        int checked = 0;
        List<String> failures = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cols = line.split("\t", -1);
            assertEquals(7, cols.length, "bad row: " + line);
            String mode = cols[0];
            String id = cols[1];
            String expectedHtml = unescape(cols[4]);
            String expectedSel = cols[5];
            // Windows のクリップボード由来の \r\n はエンジン側で \n に正規化する
            String expectedEvents = unescape(cols[6]).replace("\\\\r\\\\n", "\\\\n").replace("\\r\\n", "\\n");
            CaseDef def = CASES.get(id);
            assertNotNull(def, "unknown case id: " + id);

            String label = mode + "/" + id;
            String html = "<html><body style='margin:0'><div id='host' contenteditable='" + mode + "'>" + def.html() + "</div></body></html>";
            try (View v = BulixEngine.html(html).size(400, 200).manualTime().build()) {
                v.frame(0, true);
                Clipboard clip = Clipboard.inMemory();
                v.input().setClipboard(clip);
                HTMLElement host = (HTMLElement) v.window().getDocument().getElementById("host");
                List<String> events = new ArrayList<>();
                for (String t : List.of("beforeinput", "input", "compositionstart", "compositionupdate", "compositionend")) {
                    host.addEventListener(t, ev -> {
                        events.add(formatEvent(host, ev));
                        if (def.prevent() && "beforeinput".equals(ev.getType())) ev.preventDefault();
                    });
                }
                host.focus();
                Selection sel = v.window().getDocument().getSelection();
                sel.setBaseAndExtent(resolvePath(host, def.aPath()), def.aOff(), resolvePath(host, def.fPath()), def.fOff());

                for (String[] op : def.ops()) {
                    switch (op[0]) {
                        case "type" -> v.input().dispatch(HostInput.text(op[1]));
                        case "key" -> {
                            int mods = "C".equals(op[2]) ? KeyMods.CONTROL : "S".equals(op[2]) ? KeyMods.SHIFT : 0;
                            String code = switch (op[1]) {
                                case "z" -> "KeyZ";
                                case "y" -> "KeyY";
                                default -> op[1];
                            };
                            v.input().dispatch(HostInput.keyDown(op[1], code, mods));
                            v.input().dispatch(HostInput.keyUp(op[1], code, mods));
                        }
                        case "paste" -> {
                            clip.set(op[1]);
                            v.input().dispatch(HostInput.keyDown("v", "KeyV", KeyMods.CONTROL));
                            v.input().dispatch(HostInput.keyUp("v", "KeyV", KeyMods.CONTROL));
                        }
                        case "ime" -> {
                            if (events.stream().noneMatch(e -> e.startsWith("compositionstart"))) {
                                v.input().dispatch(HostInput.compositionStart());
                            }
                            v.input().dispatch(HostInput.compositionUpdate(op[1], Integer.parseInt(op[2])));
                        }
                        case "imeEnd" -> v.input().dispatch(HostInput.compositionEnd(op[1]));
                        default -> throw new IllegalStateException(op[0]);
                    }
                }
                v.frame(16, true);

                String actualHtml = host.getInnerHTML();
                String actualSel = formatSelection(host, sel);
                String actualEvents = events.isEmpty() ? "(none)" : String.join("; ", events);

                if (!expectedHtml.equals(actualHtml)) {
                    failures.add(label + " html:\n  expected=" + show(expectedHtml) + "\n  actual  =" + show(actualHtml));
                }
                if (!expectedSel.equals(actualSel)) {
                    failures.add(label + " sel:\n  expected=" + expectedSel + "\n  actual  =" + actualSel);
                }
                if (!expectedEvents.equals(actualEvents)) {
                    failures.add(label + " events:\n  expected=" + expectedEvents + "\n  actual  =" + actualEvents);
                }
                checked++;
            }
        }
        assertTrue(checked >= 50, "expected >= 50 chrome reference rows, got " + checked);
        assertEquals(List.of(), failures, "Chrome reference mismatches:\n" + String.join("\n", failures));
    }

    private static String show(String s) {
        return "\"" + s.replace("\n", "\\n").replace("\u00A0", "&nbsp;") + "\"";
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case '\\' -> out.append('\\');
                    case 't' -> out.append('\t');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    default -> { out.append('\\'); out.append(next); }
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static Node resolvePath(Node host, String path) {
        if (".".equals(path)) return host;
        Node cur = host;
        for (String seg : path.split("/")) {
            cur = cur.getChildNodes().item(Integer.parseInt(seg));
        }
        return cur;
    }

    private static String nodePath(Node host, Node node) {
        if (node == null) return "null";
        if (node == host) return ".";
        List<String> parts = new ArrayList<>();
        Node cur = node;
        while (cur != null && cur != host) {
            Node parent = cur.getParentNode();
            if (parent == null) return "detached";
            NodeList kids = parent.getChildNodes();
            int idx = -1;
            for (int i = 0; i < kids.getLength(); i++) {
                if (kids.item(i) == cur) { idx = i; break; }
            }
            parts.add(Integer.toString(idx));
            cur = parent;
        }
        java.util.Collections.reverse(parts);
        return String.join("/", parts);
    }

    private static String formatSelection(Node host, Selection s) {
        if (s == null || s.getRangeCount() == 0) return "none";
        return nodePath(host, s.getAnchorNode()) + ":" + s.getAnchorOffset()
                + "->" + nodePath(host, s.getFocusNode()) + ":" + s.getFocusOffset();
    }

    private static String formatEvent(Node host, Event ev) {
        if (ev instanceof CompositionEvent ce) {
            return ce.getType() + "(data=" + jsonString(ce.getData()) + ")";
        }
        if (ev instanceof InputEvent ie) {
            List<StaticRange> ranges = ie.getTargetRanges();
            String rStr;
            if (ranges.isEmpty()) {
                rStr = "[]";
            } else {
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < ranges.size(); i++) {
                    if (i > 0) sb.append(',');
                    StaticRange r = ranges.get(i);
                    sb.append(nodePath(host, r.getStartContainer())).append(':').append(r.getStartOffset())
                            .append('-').append(nodePath(host, r.getEndContainer())).append(':').append(r.getEndOffset());
                }
                sb.append(']');
                rStr = sb.toString();
            }
            return ie.getType() + "(type=" + ie.getInputType()
                    + ",data=" + jsonString(ie.getData())
                    + ",comp=" + ie.isComposing()
                    + ",cancel=" + ie.isCancelable()
                    + ",ranges=" + rStr + ")";
        }
        return ev.getType();
    }

    private static String jsonString(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }
}
