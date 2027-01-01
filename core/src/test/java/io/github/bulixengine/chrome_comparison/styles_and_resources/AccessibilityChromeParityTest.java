package io.github.bulixengine.chrome_comparison.styles_and_resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 読み上げの木（役割・名前・説明・値・状態・親子）を、実機の Chrome の表（{@code chrome_comparison/accessibility/chrome-tree.txt}。{@code scripts/chrome-recordings/accessibility-tree.mjs} が書く）と
 * 突き合わせる（BX-222A）。残る違いは {@link #KNOWN} の頁だけで、そこではエンジンの木を理由と一緒に決めてある。
 *
 * <p>比べ方: Chrome だけにある内部の役割は、いちばん近い ARIA の役割へ読み替える（{@link #ROLES}）。文字は、続く節をつないで空白を除いて比べる（分け方は
 * ブラウザの行の箱で決まり、読む物は変わらない）。真偽の状態は、真の物だけを比べる。</p>
 */
class AccessibilityChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/accessibility/chrome-tree.txt");

    /** Chrome の内部の役割 → 公開の役割。 */
    private static final Map<String, AccessibilityRole> ROLES = Map.ofEntries(
            Map.entry("StaticText", AccessibilityRole.TEXT), Map.entry("ListMarker", AccessibilityRole.TEXT),
            Map.entry("LabelText", AccessibilityRole.GENERIC), Map.entry("Legend", AccessibilityRole.GENERIC), Map.entry("Figcaption", AccessibilityRole.GENERIC),
            Map.entry("DescriptionList", AccessibilityRole.GENERIC), Map.entry("MenuListPopup", AccessibilityRole.GENERIC),
            Map.entry("SvgRoot", AccessibilityRole.GENERIC),
            // 見出しや枠の無い表は、配置のための表と推し測る。推測は決まりに無いので、エンジンはどれも表と読む
            Map.entry("LayoutTable", AccessibilityRole.TABLE), Map.entry("LayoutTableRow", AccessibilityRole.ROW), Map.entry("LayoutTableCell", AccessibilityRole.CELL),
            Map.entry("Ruby", AccessibilityRole.GENERIC), Map.entry("Abbr", AccessibilityRole.GENERIC), Map.entry("Iframe", AccessibilityRole.GENERIC),
            Map.entry("PluginObject", AccessibilityRole.GENERIC), Map.entry("DisclosureTriangle", AccessibilityRole.BUTTON),
            Map.entry("ColorWell", AccessibilityRole.COLOR_WELL), Map.entry("Date", AccessibilityRole.TEXTBOX), Map.entry("DateTime", AccessibilityRole.TEXTBOX),
            Map.entry("InputTime", AccessibilityRole.TEXTBOX), Map.entry("Video", AccessibilityRole.VIDEO), Map.entry("Audio", AccessibilityRole.AUDIO),
            Map.entry("Canvas", AccessibilityRole.CANVAS), Map.entry("graphics-symbol", AccessibilityRole.IMAGE), Map.entry("graphics-object", AccessibilityRole.GROUP));
    /** 真のときだけ比べる状態。 */
    private static final Set<String> FLAGS = Set.of("focusable", "focused", "invalid", "required", "disabled", "readonly", "multiline", "multiselectable", "modal", "busy");

    /** 必須でも、Chrome の開発者の口が必須と書かない役割。 */
    private static final Set<AccessibilityRole> UNLISTED = Set.of(AccessibilityRole.CHECKBOX, AccessibilityRole.RADIO, AccessibilityRole.COMBOBOX);
    /** 名前の無い送信とリセットのボタンに付く、ブラウザの言語の文字 → エンジンの文字。 */
    private static final Map<String, String> DEFAULTS = Map.of("送信", "Submit", "リセット", "Reset");

    private static final Pattern FIELD = Pattern.compile(" ([a-zA-Z]+)=(\"(?:[^\"\\\\]|\\\\.)*\"|\\S+)");
    private static final Pattern ACT = Pattern.compile("<script>(\\w+)\\.(\\w+)(?:\\(\\)| = true)</script>");

    /** Chrome と違う頁の、エンジンの木（{@code #=} の行は理由）。 */
    private static final Path KNOWN = Path.of("core/src/test/resources/chrome_comparison/accessibility/known-differences.txt");

    @Test
    void theTreeMatchesChrome() throws IOException {
        List<String> wrong = new ArrayList<>();
        int cases = 0;
        Map<String, List<String>> known = table(KNOWN);
        for (Map.Entry<String, List<String>> e : table(TABLE).entrySet()) {
            cases++;
            String chrome = print(chrome(e.getKey(), e.getValue()), 0), ours = ours(e.getKey().replace("\\n", "\n"));
            List<String> pinned = known.remove(e.getKey());
            String want = chrome;
            if (pinned != null) {
                assertTrue(!pinned.isEmpty() && pinned.getFirst().startsWith("#= "), "理由が無い: " + e.getKey());
                want = pinned.subList(1, pinned.size()).stream().map(l -> l + "\n").collect(java.util.stream.Collectors.joining());
                if (want.equals(chrome)) wrong.add("# " + e.getKey() + "\n  もう Chrome と同じ（known-differences.txt から外す）");
            }
            if (!ours.equals(want)) wrong.add("# " + e.getKey() + "\n  " + (pinned != null ? "決めた木" : "Chrome") + "\n" + want.indent(4) + "  今\n" + ours.indent(4));
        }
        assertEquals(Set.of(), known.keySet(), "表に無い頁");
        assertTrue(cases >= 320, "表の件数が少ない: " + cases);
        assertEquals("", String.join("\n", wrong), wrong.size() + " / " + cases);
    }

    private static Map<String, List<String>> table(Path file) throws IOException {
        Map<String, List<String>> out = new java.util.LinkedHashMap<>();
        List<String> at = null;
        for (String line : Files.readString(file).replace("\r", "").split("\n")) {
            if (line.startsWith("#!")) continue;
            if (line.startsWith("# ")) out.put(line.substring(2), at = new ArrayList<>());
            else at.add(line);
        }
        return out;
    }

    // ---- 比べる形 ----

    private static final class Item {
        String role, name = "", description = "", value = "";
        final Map<String, String> states = new TreeMap<>();
        final List<Item> kids = new ArrayList<>();
    }

    private static String print(List<Item> items, int depth) {
        StringBuilder out = new StringBuilder();
        StringBuilder text = new StringBuilder();
        for (Item i : items) {
            if (i.role.equals("TEXT")) {
                text.append(i.name.replaceAll("\\s+", ""));
                continue;
            }
            flush(text, out, depth);
            out.append("  ".repeat(depth)).append(i.role).append(" \"").append(i.name.strip().replaceAll("\\s+", " ")).append('"');
            if (!i.description.isBlank()) out.append(" 説明=\"").append(i.description.strip().replaceAll("\\s+", " ")).append('"');
            if (!i.value.isBlank()) out.append(" 値=\"").append(i.value.strip()).append('"');
            i.states.forEach((k, v) -> out.append(' ').append(k).append('=').append(v));
            out.append('\n');
            String kids = print(i.kids, depth + 1), only = kids.strip();
            if (!only.isEmpty() && (only.equals("TEXT " + i.value.replaceAll("\\s+", "")) // 値と同じ文字だけの子は、値の写し
                    || i.role.equals("BUTTON") && (only.equals("TEXT " + i.name.replaceAll("\\s+", "")) || only.equals("TEXT " + i.description.replaceAll("\\s+", ""))))) continue;
            out.append(kids);
        }
        flush(text, out, depth);
        return out.toString();
    }

    private static void flush(StringBuilder text, StringBuilder out, int depth) {
        if (!text.isEmpty()) out.append("  ".repeat(depth)).append("TEXT ").append(text).append('\n');
        text.setLength(0);
    }

    // ---- Chrome ----

    private static List<Item> chrome(String html, List<String> lines) {
        Item root = new Item();
        List<Item> open = new ArrayList<>(List.of(root));
        for (String line : lines) {
            int depth = (line.length() - line.stripLeading().length()) / 2;
            String s = line.strip();
            String role = s.substring(0, s.indexOf(' '));
            if (role.equals("LineBreak")) continue;
            Item i = new Item();
            i.role = role(role).name();
            Matcher name = Pattern.compile("^\\S+ (\"(?:[^\"\\\\]|\\\\.)*\")").matcher(s);
            assertTrue(name.find(), line);
            i.name = text(name.group(1));
            i.name = DEFAULTS.getOrDefault(i.name, i.name);
            Map<String, String> fields = new HashMap<>();
            for (Matcher m = FIELD.matcher(s.substring(name.end())); m.find();) fields.put(m.group(1), text(m.group(2)));
            read(i, fields, role);
            while (open.size() > depth + 1) open.removeLast();
            open.getLast().kids.add(i);
            open.add(i);
        }
        return plain(root.kids, html.contains("<input type=image"));
    }

    /** 役割だけの入れ物（名前も状態も無い {@code GENERIC}。Chrome はラベルや凡例に作る）を、中身に替える。{@code pictures} なら、画像のボタンの中（画像と、その代わりの文字）も除く。 */
    private static List<Item> plain(List<Item> items, boolean pictures) {
        List<Item> out = new ArrayList<>();
        for (Item i : items) {
            List<Item> kids = plain(i.kids, pictures);
            if (i.role.equals("GENERIC") && i.name.isBlank() && i.description.isBlank() && i.states.isEmpty()) {
                out.addAll(kids);
                continue;
            }
            if (pictures && i.role.equals("BUTTON")) kids.clear();
            i.kids.clear();
            i.kids.addAll(kids);
            out.add(i);
        }
        return out;
    }

    private static AccessibilityRole role(String chrome) {
        AccessibilityRole r = ROLES.get(chrome);
        if (r != null) return r;
        for (AccessibilityRole a : AccessibilityRole.values()) if (a.ariaName().equals(chrome)) return a;
        throw new AssertionError("知らない役割 " + chrome);
    }

    private static void read(Item i, Map<String, String> f, String role) {
        i.description = f.getOrDefault("description", "");
        String said = f.getOrDefault("valuetext", ""), value = f.getOrDefault("value", "");
        i.value = !said.isBlank() ? said : f.containsKey("valuemin") && !value.isEmpty() ? number(value) : value;
        String min = f.getOrDefault("valuemin", ""), max = f.getOrDefault("valuemax", "");
        if (role.equals("spinbutton") && max.equals("0")) { // 無い端と無い値を 0 と書く
            max = "";
            if (min.equals("0")) min = "";
            if (value.equals("0")) value = i.value = "";
        }
        if (!(value + min + max).isEmpty() && f.containsKey("valuemin") && !(max.equals("0") && min.equals("0"))) {
            i.states.put("range", number(value) + " " + number(min) + " " + number(max));
        }
        f.forEach((k, v) -> {
            if (FLAGS.contains(k)) {
                if (!v.equals("false")) i.states.put(k, "true");
            } else {
                switch (k) {
                    case "checked", "pressed", "selected", "expanded", "level", "roledescription" -> i.states.put(k, v);
                    case "live" -> i.states.put(k, v.toUpperCase(Locale.ROOT));
                    case "hasPopup" -> i.states.put(k, v);
                    default -> { }
                }
            }
        });
        if (role.equals("option") || role.equals("dialog")) i.states.remove("focusable"); // 一覧の項目とダイアログは、部品の側が受ける
    }

    private static String number(String v) {
        return v == null || v.isEmpty() ? "-" : new java.math.BigDecimal(Float.toString((float) Double.parseDouble(v))).stripTrailingZeros().toPlainString();
    }

    /** JSON の文字列なら中身、そうでなければそのまま。 */
    private static String text(String json) {
        if (!json.startsWith("\"")) return json;
        return json.substring(1, json.length() - 1).replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\\\", "\\");
    }

    // ---- エンジン ----

    private static String ours(String body) {
        try (View v = BulixEngine.html("<!DOCTYPE html><title>P</title><body>" + body).size(800, 600).manualTime().build()) {
            v.frame(0, true);
            Matcher act = ACT.matcher(body);
            if (act.find()) act(v.window().getDocument(), act.group(1), act.group(2));
            List<Item> items = new ArrayList<>();
            for (AccessibilityNode n : v.accessibility().tree().root().children()) items.add(item(n));
            return print(items, 0);
        }
    }

    private static void act(Document doc, String id, String what) {
        HTMLElement el = (HTMLElement) doc.getElementById(id);
        switch (what) {
            case "focus" -> el.focus();
            case "showModal" -> ((HTMLDialogElement) el).showModal();
            case "showPopover" -> el.showPopover();
            case "indeterminate" -> el.setAttribute("indeterminate", "");
            default -> throw new AssertionError(what);
        }
    }

    private static Item item(AccessibilityNode n) {
        Item i = new Item();
        i.role = n.role().name();
        i.name = n.name();
        i.description = n.description();
        i.value = n.value().orElse("");
        if (n.valueNow().isPresent() || n.valueMin().isPresent() || n.valueMax().isPresent()) {
            i.states.put("range", number(n.valueNow()) + " " + number(n.valueMin()) + " " + number(n.valueMax()));
        }
        flag(i, "focusable", n.focusable() && n.role() != AccessibilityRole.OPTION && n.role() != AccessibilityRole.DIALOG);
        flag(i, "focused", n.focused());
        flag(i, "invalid", n.invalid());
        flag(i, "required", n.required() && !UNLISTED.contains(n.role()));
        flag(i, "disabled", n.disabled());
        flag(i, "readonly", n.readOnly());
        flag(i, "multiline", n.multiline());
        flag(i, "multiselectable", n.multiselectable());
        flag(i, "modal", n.modal());
        flag(i, "busy", n.busy());
        n.checked().ifPresent(t -> i.states.put("checked", toggle(t)));
        n.pressed().ifPresent(t -> i.states.put("pressed", toggle(t)));
        n.selected().ifPresent(s -> i.states.put("selected", s.toString()));
        n.expanded().ifPresent(s -> i.states.put("expanded", s.toString()));
        n.level().ifPresent(l -> i.states.put("level", Integer.toString(l)));
        n.live().ifPresent(l -> i.states.put("live", l.name()));
        n.popup().ifPresent(p -> i.states.put("hasPopup", p.ariaName()));
        if (!n.roleDescription().isEmpty()) i.states.put("roledescription", n.roleDescription());
        for (AccessibilityNode c : n.children()) i.kids.add(item(c));
        return i;
    }

    private static void flag(Item i, String name, boolean on) {
        if (on) i.states.put(name, "true");
    }

    private static String toggle(AccessibilityNode.Toggle t) {
        return switch (t) {
            case ON -> "true";
            case OFF -> "false";
            case MIXED -> "mixed";
        };
    }

    private static String number(java.util.OptionalDouble v) {
        return v.isPresent() ? number(Double.toString(v.getAsDouble())) : "-";
    }
}
