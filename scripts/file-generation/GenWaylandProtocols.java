import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * 計画書 §3.8 BX-258: Wayland のプロトコルの XML から、Wayland のホストが使う interface だけの呼び出しの表
 * （{@code :core-desktop} の {@code desktop.wayland.wire_protocol.WlProtocol}）を生成する。{@code wayland-scanner} の C の表と同じ中身
 * （interface の名前・版・要求と出来事の名前・署名・引数の interface）を Java の値で持ち、実行時に {@code WlInterfaces} が
 * {@code struct wl_interface} の形へ写す。要求と出来事の番号・列挙の値も定数にする。
 *
 * <p>実行: {@code java scripts/file-generation/GenWaylandProtocols.java scripts/file-generation/wayland scripts/file-generation/wayland/wayland-interfaces.txt
 * core-desktop/src/main/java/io/github/bulixengine/desktop/wayland/wire_protocol/WlProtocol.java}</p>
 *
 * <p>XML は {@code scripts/file-generation/wayland} に固定する（出所は一覧の頭書き。MIT）。生成物は手で直さない（{@code WlProtocolTest} が生成し直して
 * 比べる）。署名は {@code wayland-scanner} と同じ: 版の数（2 以上のとき）・{@code ?}（null を許す）・型の字（{@code i} 整数・{@code u} 符号なし・
 * {@code f} 固定小数・{@code s} 文字列・{@code o} 物・{@code n} 新しい物・{@code a} 配列・{@code h} ファイル記述子）。interface を決めない新しい物
 * （{@code wl_registry.bind}）は {@code sun}（interface の名前・版・番号）。引数の interface は一覧に無ければ持たない（null）。</p>
 */
public final class GenWaylandProtocols {
    private GenWaylandProtocols() {}

    private static final String PACKAGE = "io.github.bulixengine.desktop.wayland.wire_protocol";

    record Arg(String name, String type, String iface, boolean nullable) {}

    record Message(String name, int since, boolean destructor, List<Arg> args) {}

    record Entry(String name, long value) {}

    record Enum(String name, List<Entry> entries) {}

    record Iface(String file, String name, int version, List<Message> requests, List<Message> events, List<Enum> enums) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: GenWaylandProtocols <xml dir> <wayland-interfaces.txt> <out WlProtocol.java>");
            System.exit(2);
        }
        Path out = Path.of(args[2]);
        Files.writeString(out, generate(Path.of(args[0]), Path.of(args[1])), StandardCharsets.UTF_8);
        System.out.println("wrote " + out);
    }

    static String generate(Path dir, Path list) throws Exception {
        Map<String, List<String>> wanted = readList(list);
        List<Iface> out = new ArrayList<>();
        Set<String> names = new TreeSet<>();
        for (Map.Entry<String, List<String>> file : wanted.entrySet()) {
            Map<String, Element> all = interfaces(dir.resolve(file.getKey()));
            for (String n : file.getValue()) {
                Element e = all.get(n);
                if (e == null) throw new IllegalArgumentException(file.getKey() + " に無い interface: " + n);
                if (!names.add(n)) throw new IllegalArgumentException("一覧に 2 度ある interface: " + n);
                out.add(iface(file.getKey(), e));
            }
        }
        return render(out, names);
    }

    private static Map<String, List<String>> readList(Path list) throws IOException {
        Map<String, List<String>> files = new LinkedHashMap<>();
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            int colon = s.indexOf(':');
            if (colon < 0) throw new IllegalArgumentException("「XML: interface ...」の形でない行: " + s);
            String file = s.substring(0, colon).strip();
            if (files.containsKey(file)) throw new IllegalArgumentException("一覧に 2 度ある XML: " + file);
            files.put(file, List.of(s.substring(colon + 1).strip().split("\\s+")));
        }
        return files;
    }

    private static Map<String, Element> interfaces(Path xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Element protocol = factory.newDocumentBuilder().parse(xml.toFile()).getDocumentElement();
        Map<String, Element> all = new LinkedHashMap<>();
        for (Element i : children(protocol, "interface")) all.put(i.getAttribute("name"), i);
        return all;
    }

    private static Iface iface(String file, Element e) {
        List<Message> requests = new ArrayList<>(), events = new ArrayList<>();
        for (Element r : children(e, "request")) requests.add(message(r));
        for (Element v : children(e, "event")) events.add(message(v));
        List<Enum> enums = new ArrayList<>();
        for (Element en : children(e, "enum")) {
            List<Entry> entries = new ArrayList<>();
            for (Element x : children(en, "entry")) entries.add(new Entry(x.getAttribute("name"), Long.decode(x.getAttribute("value"))));
            enums.add(new Enum(en.getAttribute("name"), entries));
        }
        return new Iface(file, e.getAttribute("name"), Integer.parseInt(e.getAttribute("version")), requests, events, enums);
    }

    private static Message message(Element m) {
        List<Arg> args = new ArrayList<>();
        for (Element a : children(m, "arg")) {
            args.add(new Arg(a.getAttribute("name"), a.getAttribute("type"), a.getAttribute("interface"),
                    "true".equals(a.getAttribute("allow-null"))));
        }
        String since = m.getAttribute("since");
        return new Message(m.getAttribute("name"), since.isEmpty() ? 1 : Integer.parseInt(since),
                "destructor".equals(m.getAttribute("type")), args);
    }

    /** {@code wayland-scanner} と同じ署名。 */
    static String signature(Message m) {
        StringBuilder sb = new StringBuilder();
        if (m.since() > 1) sb.append(m.since());
        for (Arg a : m.args()) {
            if (a.nullable()) sb.append('?');
            switch (a.type()) {
                case "int" -> sb.append('i');
                case "uint" -> sb.append('u');
                case "fixed" -> sb.append('f');
                case "string" -> sb.append('s');
                case "object" -> sb.append('o');
                case "new_id" -> sb.append(a.iface().isEmpty() ? "sun" : "n");
                case "array" -> sb.append('a');
                case "fd" -> sb.append('h');
                default -> throw new IllegalArgumentException("知らない引数の型: " + a.type() + "（" + m.name() + "）");
            }
        }
        return sb.toString();
    }

    /** 引数ごとの interface（署名の字の順。無ければ {@code .}）を空白で区切る。 */
    private static String types(Message m, Set<String> known) {
        List<String> t = new ArrayList<>();
        for (Arg a : m.args()) {
            if ("new_id".equals(a.type()) && a.iface().isEmpty()) {
                t.add(".");
                t.add(".");
                t.add(".");
            } else {
                t.add(!a.iface().isEmpty() && known.contains(a.iface()) ? a.iface() : ".");
            }
        }
        return String.join(" ", t);
    }

    private static String render(List<Iface> ifaces, Set<String> known) {
        StringBuilder sb = new StringBuilder();
        sb.append("// 生成物: scripts/file-generation/GenWaylandProtocols.java が scripts/file-generation/wayland の XML と scripts/file-generation/wayland/wayland-interfaces.txt から作った。\n");
        sb.append("// 手で直さない（WlProtocolTest が生成し直して比べる）。\n");
        sb.append("package ").append(PACKAGE).append(";\n\n");
        sb.append("import java.util.List;\n\n");
        sb.append("/**\n");
        sb.append(" * Wayland のホストが使う interface ").append(ifaces.size()).append(" 個の呼び出しの表（計画書 §3.8 BX-258）: 名前・版・要求と出来事（名前・署名・\n");
        sb.append(" * 引数の interface・壊す要求か。{@link WlMessage#list} の 4 つ組）と、要求の番号（{@code 名前_要求}）・出来事の番号（{@code 名前_EV_出来事}）・\n");
        sb.append(" * 列挙の値（{@code 名前_列挙_値}）。{@link WlInterfaces} がこの表から {@code struct wl_interface} を作る。\n");
        sb.append(" */\n");
        sb.append("public final class WlProtocol {\n");
        sb.append("    private WlProtocol() {}\n");
        for (Iface i : ifaces) {
            String up = i.name().toUpperCase(Locale.ROOT);
            sb.append("\n    // ---- ").append(i.name()).append("（").append(i.file()).append("）\n");
            sb.append("    public static final WlInterface ").append(up).append(" = new WlInterface(\"").append(i.name()).append("\", ")
              .append(i.version()).append(",\n");
            sb.append("            ").append(messages(i.requests(), known)).append(",\n");
            sb.append("            ").append(messages(i.events(), known)).append(");\n");
            constants(sb, up, "", i.requests().stream().map(Message::name).toList());
            constants(sb, up, "EV_", i.events().stream().map(Message::name).toList());
            for (Enum e : i.enums()) {
                List<String> parts = new ArrayList<>();
                for (Entry x : e.entries()) {
                    String id = up + "_" + e.name().toUpperCase(Locale.ROOT) + "_" + x.name().toUpperCase(Locale.ROOT);
                    String v = x.value() > Integer.MAX_VALUE ? "(int) 0x" + Long.toHexString(x.value()).toUpperCase(Locale.ROOT) + "L"
                            : x.value() >= 0x10000 ? "0x" + Long.toHexString(x.value()).toUpperCase(Locale.ROOT) : Long.toString(x.value());
                    parts.add(id + " = " + v);
                }
                declare(sb, parts);
            }
        }
        sb.append("\n    /** 生成した interface の全て（{@link WlInterfaces} が native の表を作る）。 */\n");
        sb.append("    public static final List<WlInterface> ALL = List.of(");
        for (int k = 0; k < ifaces.size(); k++) {
            sb.append(k % 4 == 0 ? "\n            " : " ").append(ifaces.get(k).name().toUpperCase(Locale.ROOT)).append(k + 1 < ifaces.size() ? "," : ");\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String messages(List<Message> ms, Set<String> known) {
        if (ms.isEmpty()) return "WlMessage.list()";
        List<String> quads = new ArrayList<>();
        for (Message m : ms) {
            quads.add("\"" + m.name() + "\", \"" + signature(m) + "\", \"" + types(m, known) + "\", " + (m.destructor() ? "\"d\"" : "\"\""));
        }
        return "WlMessage.list(\n                    " + String.join(",\n                    ", quads) + ")";
    }

    private static void constants(StringBuilder sb, String up, String infix, List<String> names) {
        List<String> parts = new ArrayList<>();
        for (int k = 0; k < names.size(); k++) parts.add(up + "_" + infix + names.get(k).toUpperCase(Locale.ROOT) + " = " + k);
        declare(sb, parts);
    }

    /** {@code static final int a = 0, b = 1;} を 1 行 130 字ほどで折る。 */
    private static void declare(StringBuilder sb, List<String> parts) {
        if (parts.isEmpty()) return;
        StringBuilder line = new StringBuilder("    public static final int ");
        for (int k = 0; k < parts.size(); k++) {
            String p = parts.get(k) + (k + 1 < parts.size() ? "," : ";");
            if (line.length() + p.length() + 1 > 132 && !line.toString().endsWith("int ")) {
                sb.append(line.toString().stripTrailing()).append('\n');
                line = new StringBuilder("            ");
            }
            line.append(p).append(' ');
        }
        sb.append(line.toString().stripTrailing()).append('\n');
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) out.add(e);
        }
        return out;
    }
}
