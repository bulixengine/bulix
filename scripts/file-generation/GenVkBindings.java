import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 計画書 §3.8 BX-259 ⑤: Khronos の {@code vk.xml} から、Vulkan の描画器（{@code :core-vulkan}）が使う関数・構造体の配置・定数だけの
 * FFM の呼び出しの部品を生成する。出力は 3 つ: 関数 {@code VkFunctions}・構造体の大きさと欄の位置 {@code VkStructs}・定数 {@code VkConst}。
 *
 * <p>実行: {@code java scripts/file-generation/GenVkBindings.java scripts/file-generation/khronos/vk.xml scripts/file-generation/khronos/vk-bindings.txt
 * core-vulkan/src/main/java/io/github/bulixengine/vulkan/native_calls}</p>
 *
 * <p>{@code vk.xml} は KhronosGroup/Vulkan-Headers の {@code v1.3.296}（{@code 29f979ee5aa58b7b005f805ea8df7a855c39ff37}）の
 * {@code registry/vk.xml}（Apache-2.0 OR MIT）。使う物の一覧は {@code vk-bindings.txt}（{@code [functions]}・{@code [structs]}・
 * {@code [constants]} の 3 節）。生成物は手で直さない（{@code VkBindingsTest} が生成し直して比べる）。</p>
 *
 * <p>64 ビットの環境だけを扱う（ポインタ・ハンドル・{@code size_t} は 8 バイト）。関数の型は C の呼び出しの規約のまま写す: 32 ビットの
 * 整数（{@code uint32_t}・{@code VkBool32}・列挙・32 ビットの印）は {@code int}、64 ビットの整数（{@code VkDeviceSize}・{@code size_t}・
 * 64 ビットの印）・ハンドル・ポインタは {@code long}、{@code float} は {@code float}。構造体の欄の位置は C の並べ方の規則（各欄を自分の
 * 揃えに合わせ、全体を最大の揃えに丸める。共用体は全ての欄が 0）で求める。入れ子の構造体・共用体は一覧に無くても辿って足す。</p>
 */
public final class GenVkBindings {
    private GenVkBindings() {}

    private static final String PACKAGE = "io.github.bulixengine.vulkan.native_calls";
    private static final String HEADERS = "Vulkan-Headers v1.3.296（29f979ee）";

    /** C の基本の型 → {大きさ, Java の型}。 */
    private static final Map<String, Object[]> PRIMITIVES = Map.ofEntries(
            Map.entry("char", new Object[]{1, "byte"}), Map.entry("int8_t", new Object[]{1, "byte"}),
            Map.entry("uint8_t", new Object[]{1, "byte"}), Map.entry("int16_t", new Object[]{2, "short"}),
            Map.entry("uint16_t", new Object[]{2, "short"}), Map.entry("int32_t", new Object[]{4, "int"}),
            Map.entry("uint32_t", new Object[]{4, "int"}), Map.entry("int", new Object[]{4, "int"}),
            Map.entry("float", new Object[]{4, "float"}), Map.entry("double", new Object[]{8, "double"}),
            Map.entry("int64_t", new Object[]{8, "long"}), Map.entry("uint64_t", new Object[]{8, "long"}),
            Map.entry("size_t", new Object[]{8, "long"}),
            // OS の型（Win32）。ハンドルはポインタの大きさ
            Map.entry("HINSTANCE", new Object[]{8, "long"}), Map.entry("HWND", new Object[]{8, "long"}),
            Map.entry("HMONITOR", new Object[]{8, "long"}), Map.entry("HANDLE", new Object[]{8, "long"}),
            Map.entry("DWORD", new Object[]{4, "int"}), Map.entry("LPCWSTR", new Object[]{8, "long"}));

    record Param(String cType, String javaType, String layout, String name) {}

    record Command(String name, String cReturn, String javaReturn, String layoutReturn, List<Param> params, int level) {}

    record Member(String name, long offset, String cType) {}

    record Layout(String name, boolean union, long size, long align, List<Member> members) {}

    record Constant(String name, String javaType, String literal) {}

    /** 型の大きさ・揃え・Java の型（構造体なら Java の型は無い）。 */
    record TypeInfo(long size, long align, String javaType) {}

    private final Map<String, Element> types = new HashMap<>();
    private final Map<String, String> typeAlias = new HashMap<>();
    private final Map<String, Layout> layouts = new LinkedHashMap<>();
    private final Map<String, String> apiConstants = new HashMap<>();
    private final Map<String, Constant> constants = new HashMap<>();
    private final Map<String, String> enumAlias = new HashMap<>();
    private final Map<String, Boolean> bitmask64 = new HashMap<>();

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: GenVkBindings <vk.xml> <vk-bindings.txt> <out dir>");
            System.exit(2);
        }
        Map<String, String> out = generate(Path.of(args[0]), Path.of(args[1]));
        for (Map.Entry<String, String> e : out.entrySet()) {
            Path p = Path.of(args[2]).resolve(e.getKey());
            Files.writeString(p, e.getValue(), StandardCharsets.UTF_8);
            System.out.println("wrote " + p);
        }
    }

    /** ファイル名 → 中身（{@code VkFunctions.java}・{@code VkStructs.java}・{@code VkConst.java}）。 */
    static Map<String, String> generate(Path xml, Path list) throws Exception {
        Map<String, List<String>> wanted = readList(list);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Element registry = factory.newDocumentBuilder().parse(xml.toFile()).getDocumentElement();
        GenVkBindings g = new GenVkBindings();
        g.readTypes(registry);
        g.readConstants(registry);
        List<Command> commands = g.commands(registry, wanted.get("functions"));
        for (String s : wanted.get("structs")) g.layout(s);
        List<Constant> consts = new ArrayList<>();
        for (String c : wanted.get("constants")) {
            Constant k = g.constant(c);
            if (k == null) throw new IllegalArgumentException("vk.xml に値の無い定数: " + c);
            consts.add(k);
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put("VkFunctions.java", renderFunctions(commands));
        out.put("VkStructs.java", renderStructs(new ArrayList<>(g.layouts.values())));
        out.put("VkConst.java", renderConstants(consts));
        return out;
    }

    private static Map<String, List<String>> readList(Path list) throws IOException {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String s : List.of("functions", "structs", "constants")) out.put(s, new ArrayList<>());
        List<String> current = null;
        Set<String> seen = new LinkedHashSet<>();
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (s.startsWith("[") && s.endsWith("]")) {
                current = out.get(s.substring(1, s.length() - 1));
                if (current == null) throw new IllegalArgumentException("知らない節: " + s);
                continue;
            }
            if (current == null) throw new IllegalArgumentException("節の前の行: " + s);
            if (!seen.add(s)) throw new IllegalArgumentException("一覧に 2 度ある名前: " + s);
            current.add(s);
        }
        return out;
    }

    // ---- 型 ----

    /** {@code api} の属性が無いか、Vulkan（vulkansc でない）を含む要素だけを使う。 */
    private static boolean forVulkan(Element e) {
        String api = e.getAttribute("api");
        if (api.isEmpty()) return true;
        for (String a : api.split(",")) if (a.strip().equals("vulkan")) return true;
        return false;
    }

    private void readTypes(Element registry) {
        for (Element t : children(first(registry, "types"), "type")) {
            if (!forVulkan(t)) continue;
            String name = t.hasAttribute("name") ? t.getAttribute("name") : textOf(t, "name");
            if (name == null) continue;
            if (t.hasAttribute("alias")) {
                typeAlias.put(name, t.getAttribute("alias"));
                continue;
            }
            types.putIfAbsent(name, t);
        }
    }

    private String resolveType(String name) {
        String n = name;
        for (int guard = 0; typeAlias.containsKey(n) && guard < 8; guard++) n = typeAlias.get(n);
        return n;
    }

    /** 型 {@code name}（ポインタでない）の大きさ・揃え・Java の型。 */
    private TypeInfo typeInfo(String rawName, String where) {
        String name = resolveType(rawName);
        Object[] prim = PRIMITIVES.get(name);
        if (prim != null) {
            int size = (Integer) prim[0];
            return new TypeInfo(size, size, (String) prim[1]);
        }
        Element t = types.get(name);
        if (t == null) throw new IllegalArgumentException("写し方を決めていない型: " + name + "（" + where + "）");
        String cat = t.getAttribute("category");
        switch (cat) {
            case "enum":
                return new TypeInfo(4, 4, "int");
            case "bitmask": {
                String base = textOf(t, "type");
                boolean wide = "VkFlags64".equals(base);
                return wide ? new TypeInfo(8, 8, "long") : new TypeInfo(4, 4, "int");
            }
            case "handle":
                return new TypeInfo(8, 8, "long"); // 64 ビットでは振り分けるハンドルも振り分けないハンドルも 8 バイト
            case "funcpointer":
                return new TypeInfo(8, 8, "long");
            case "basetype": {
                String inner = textOf(t, "type");
                if (inner == null || t.getTextContent().contains("*")) return new TypeInfo(8, 8, "long");
                return typeInfo(inner, where + " の " + name);
            }
            case "struct":
            case "union": {
                Layout l = layout(name);
                return new TypeInfo(l.size(), l.align(), null);
            }
            default:
                throw new IllegalArgumentException("写し方を決めていない型の種類: " + cat + " " + name + "（" + where + "）");
        }
    }

    /** 構造体・共用体 {@code name} の配置（入れ子も辿って {@link #layouts} に足す）。 */
    private Layout layout(String rawName) {
        String name = resolveType(rawName);
        Layout done = layouts.get(name);
        if (done != null) return done;
        Element t = types.get(name);
        if (t == null || !(t.getAttribute("category").equals("struct") || t.getAttribute("category").equals("union"))) {
            throw new IllegalArgumentException("vk.xml に無い構造体: " + name);
        }
        boolean union = t.getAttribute("category").equals("union");
        long offset = 0;
        long align = 1;
        long size = 0;
        List<Member> members = new ArrayList<>();
        for (Element m : children(t, "member")) {
            if (!forVulkan(m)) continue;
            String mname = textOf(m, "name");
            String mtype = textOf(m, "type");
            String full = memberText(m);
            if (full.matches(".*\\b" + Pattern.quote(mname) + "\\s*:\\s*\\d+.*")) {
                throw new IllegalArgumentException("ビット欄は扱わない: " + name + "." + mname);
            }
            boolean pointer = full.contains("*");
            TypeInfo ti = pointer ? new TypeInfo(8, 8, "long") : typeInfo(mtype, name + "." + mname);
            long count = arrayCount(m, name + "." + mname);
            long a = ti.align();
            long s = ti.size() * count;
            long at = union ? 0 : (offset + a - 1) / a * a;
            members.add(new Member(mname, at, full));
            align = Math.max(align, a);
            if (union) size = Math.max(size, s);
            else offset = at + s;
        }
        if (!union) size = offset;
        size = (size + align - 1) / align * align;
        Layout l = new Layout(name, union, size, align, members);
        layouts.put(name, l);
        return l;
    }

    /** 欄の C の宣言（{@code <comment>} を除く。例 {@code const VkExtent3D* pRegions}・{@code char layerName[VK_MAX_EXTENSION_NAME_SIZE]}）。 */
    private static String memberText(Element m) {
        StringBuilder sb = new StringBuilder();
        for (Node n = m.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element el && "comment".equals(el.getTagName())) continue;
            sb.append(n.getTextContent());
        }
        return sb.toString().replaceAll("\\s+", " ").replace(" *", "*").strip();
    }

    private static final Pattern DIM = Pattern.compile("\\[\\s*(\\w+)\\s*]");

    private long arrayCount(Element m, String where) {
        StringBuilder after = new StringBuilder();
        boolean pastName = false;
        for (Node n = m.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element el && "name".equals(el.getTagName())) {
                pastName = true;
                continue;
            }
            if (n instanceof Element el && "comment".equals(el.getTagName())) continue;
            if (pastName) after.append(n.getTextContent());
        }
        long count = 1;
        Matcher dm = DIM.matcher(after);
        while (dm.find()) {
            String d = dm.group(1);
            if (d.matches("\\d+")) count *= Long.parseLong(d);
            else {
                String v = apiConstants.get(d);
                if (v == null) throw new IllegalArgumentException("配列の長さが分からない: " + d + "（" + where + "）");
                count *= Long.parseLong(v);
            }
        }
        return count;
    }

    // ---- 定数 ----

    private void readConstants(Element registry) {
        for (Element es : children(registry, "enums")) {
            String type = es.getAttribute("type");
            boolean wide = "64".equals(es.getAttribute("bitwidth"));
            if (type.equals("bitmask")) bitmask64.put(es.getAttribute("name"), wide);
            for (Element e : children(es, "enum")) {
                if (!forVulkan(e)) continue;
                String name = e.getAttribute("name");
                if (e.hasAttribute("alias")) {
                    enumAlias.put(name, e.getAttribute("alias"));
                    continue;
                }
                if (type.equals("constants")) {
                    apiConstants.put(name, apiConstantNumber(e.getAttribute("value")));
                    constants.put(name, apiConstant(name, e.getAttribute("type"), e.getAttribute("value")));
                } else {
                    put(name, e, 0, wide);
                }
            }
        }
        List<Element> requires = new ArrayList<>();
        for (Element f : children(registry, "feature")) {
            if (!forVulkan(f)) continue;
            requires.addAll(children(f, "require"));
        }
        Map<Element, Integer> extNumber = new HashMap<>();
        for (Element ext : children(first(registry, "extensions"), "extension")) {
            int number = ext.getAttribute("number").isEmpty() ? 0 : Integer.parseInt(ext.getAttribute("number"));
            for (Element r : children(ext, "require")) {
                requires.add(r);
                extNumber.put(r, number);
            }
        }
        for (Element r : requires) {
            for (Element e : children(r, "enum")) {
                if (!forVulkan(e)) continue;
                String name = e.getAttribute("name");
                if (e.hasAttribute("alias")) {
                    enumAlias.putIfAbsent(name, e.getAttribute("alias"));
                    continue;
                }
                boolean wide = Boolean.TRUE.equals(bitmask64.get(e.getAttribute("extends")));
                put(name, e, extNumber.getOrDefault(r, 0), wide);
            }
        }
    }

    private void put(String name, Element e, int extNumber, boolean wide) {
        Constant c;
        if (e.hasAttribute("bitpos")) {
            long v = 1L << Integer.parseInt(e.getAttribute("bitpos"));
            c = wide ? new Constant(name, "long", "0x" + Long.toHexString(v) + "L") : new Constant(name, "int", "0x" + Integer.toHexString((int) v));
        } else if (e.hasAttribute("offset")) {
            int number = e.hasAttribute("extnumber") ? Integer.parseInt(e.getAttribute("extnumber")) : extNumber;
            long v = 1_000_000_000L + (number - 1) * 1000L + Long.parseLong(e.getAttribute("offset"));
            if ("-".equals(e.getAttribute("dir"))) v = -v;
            c = new Constant(name, "int", Long.toString(v));
        } else if (e.hasAttribute("value")) {
            String v = e.getAttribute("value");
            if (v.startsWith("\"")) c = new Constant(name, "String", v);
            else {
                long n = v.startsWith("0x") ? Long.parseLong(v.substring(2), 16) : Long.parseLong(v);
                c = wide ? new Constant(name, "long", n + "L") : new Constant(name, "int", Long.toString((int) n));
            }
        } else {
            return; // 名前だけの参照（値はほかで決まる）
        }
        Constant prev = constants.putIfAbsent(name, c);
        if (prev != null && !prev.equals(c)) throw new IllegalArgumentException("値が 2 通りある定数: " + name + " " + prev + " / " + c);
    }

    private static String apiConstantNumber(String v) {
        String s = v.replace("(", "").replace(")", "").strip();
        if (s.matches("\\d+")) return s;
        return "-1"; // ~0U などは配列の長さに使わない
    }

    private static Constant apiConstant(String name, String type, String value) {
        String v = value.replace("(", "").replace(")", "").strip();
        switch (type) {
            case "uint32_t": {
                if (v.startsWith("~")) {
                    long n = Long.parseLong(v.substring(1).replace("U", ""));
                    return new Constant(name, "int", Integer.toString(~(int) n));
                }
                return new Constant(name, "int", v.replace("U", ""));
            }
            case "uint64_t": {
                if (v.startsWith("~")) {
                    long n = Long.parseLong(v.substring(1).replace("ULL", ""));
                    return new Constant(name, "long", (~n) + "L");
                }
                return new Constant(name, "long", v.replace("ULL", "") + "L");
            }
            case "float":
                return new Constant(name, "float", v.replace("F", "") + "f");
            default:
                throw new IllegalArgumentException("写し方を決めていない定数の型: " + type + " " + name);
        }
    }

    private Constant constant(String rawName) {
        String n = rawName;
        for (int guard = 0; enumAlias.containsKey(n) && guard < 8; guard++) n = enumAlias.get(n);
        Constant c = constants.get(n);
        return c == null ? null : new Constant(rawName, c.javaType(), c.literal());
    }

    // ---- 関数 ----

    private List<Command> commands(Element registry, List<String> wanted) {
        Map<String, Element> defs = new HashMap<>();
        Map<String, String> alias = new HashMap<>();
        for (Element c : children(first(registry, "commands"), "command")) {
            if (!forVulkan(c)) continue;
            if (c.hasAttribute("alias")) {
                alias.put(c.getAttribute("name"), c.getAttribute("alias"));
                continue;
            }
            defs.putIfAbsent(text(first(first(c, "proto"), "name")), c);
        }
        List<Command> out = new ArrayList<>();
        for (String name : wanted) {
            String target = name;
            for (int guard = 0; !defs.containsKey(target) && alias.containsKey(target) && guard < 8; guard++) target = alias.get(target);
            Element c = defs.get(target);
            if (c == null) throw new IllegalArgumentException("vk.xml に無い関数: " + name);
            out.add(command(name, c));
        }
        return out;
    }

    private Command command(String name, Element c) {
        Element proto = first(c, "proto");
        String[] ret = scalar(declType(proto), textOf(proto, "type"), name);
        List<Param> params = new ArrayList<>();
        for (Element p : children(c, "param")) {
            if (!forVulkan(p)) continue;
            String pname = text(first(p, "name"));
            String ctype = declType(p);
            String[] t = scalar(ctype, textOf(p, "type"), name + " の " + pname);
            params.add(new Param(ctype, t[0], t[1], SourceVersion.isKeyword(pname) ? pname + "_" : pname));
        }
        String firstType = params.isEmpty() ? "" : textOf(children(c, "param").get(0), "type");
        boolean firstIsPointer = !params.isEmpty() && params.get(0).cType().contains("*");
        int level = 0;
        if (!firstIsPointer && (firstType.equals("VkInstance") || firstType.equals("VkPhysicalDevice"))) level = 1;
        if (!firstIsPointer && (firstType.equals("VkDevice") || firstType.equals("VkQueue") || firstType.equals("VkCommandBuffer"))) level = 2;
        return new Command(name, declType(proto), ret[0], ret[1], params, level);
    }

    /** 名前を除いた C の型（例 {@code const VkAllocationCallbacks*}）。 */
    private static String declType(Element e) {
        StringBuilder sb = new StringBuilder();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element el && ("name".equals(el.getTagName()) || "comment".equals(el.getTagName()))) continue;
            sb.append(n.getTextContent());
        }
        return sb.toString().replaceAll("\\s+", " ").replace(" *", "*").strip();
    }

    /** 引数・戻り値の {Java の型, FFM の配置}（ポインタは {@code long}）。 */
    private String[] scalar(String ctype, String base, String where) {
        if (ctype.contains("*") || ctype.contains("[")) return new String[]{"long", "JAVA_LONG"};
        if ("void".equals(base)) return new String[]{"void", null};
        TypeInfo ti = typeInfo(base, where);
        if (ti.javaType() == null) throw new IllegalArgumentException("構造体を値で渡す関数は扱わない: " + where);
        return switch (ti.javaType()) {
            case "int" -> new String[]{"int", "JAVA_INT"};
            case "long" -> new String[]{"long", "JAVA_LONG"};
            case "float" -> new String[]{"float", "JAVA_FLOAT"};
            case "double" -> new String[]{"double", "JAVA_DOUBLE"};
            default -> throw new IllegalArgumentException("写し方を決めていない引数の型: " + ti.javaType() + "（" + where + "）");
        };
    }

    // ---- 出力 ----

    private static String header(String list) {
        return "// 生成物: scripts/file-generation/GenVkBindings.java が scripts/file-generation/khronos/vk.xml（KhronosGroup/" + HEADERS + "）と\n"
                + "// scripts/file-generation/khronos/vk-bindings.txt の " + list + " から作った。手で直さない（VkBindingsTest が生成し直して比べる）。\n"
                + "package " + PACKAGE + ";\n\n";
    }

    private static String renderFunctions(List<Command> commands) {
        StringBuilder sb = new StringBuilder(header("[functions]"));
        for (String l : List.of("JAVA_DOUBLE", "JAVA_FLOAT", "JAVA_INT", "JAVA_LONG")) {
            sb.append("import static java.lang.foreign.ValueLayout.").append(l).append(";\n");
        }
        sb.append("\n");
        for (String i : List.of("java.lang.foreign.FunctionDescriptor", "java.lang.foreign.Linker", "java.lang.foreign.MemorySegment",
                "java.lang.invoke.MethodHandle", "java.util.List", "java.util.function.BiFunction")) {
            sb.append("import ").append(i).append(";\n");
        }
        sb.append("\n/**\n");
        sb.append(" * Vulkan の描画器が使う関数 ").append(commands.size()).append(" 個の FFM の呼び出しの部品（計画書 §3.8 BX-259 ⑤）。関数の形は Khronos の\n");
        sb.append(" * {@code vk.xml} のまま（32 ビットの整数・列挙・印は {@code int}、64 ビットの整数・ハンドル・ポインタは {@code long}）。\n");
        sb.append(" * 1 つのインスタンスとデバイスの関数の番地を持つ。番地は {@link #LEVELS} の段（0 = ローダ、1 = インスタンス、2 = デバイス）ごとに\n");
        sb.append(" * 引く。構造体と配列は呼ぶ側が番地にして渡す（{@link VkStructs}・{@link VkStack}）。\n");
        sb.append(" */\n");
        sb.append("public final class VkFunctions {\n");
        sb.append("    private static final Linker LINKER = Linker.nativeLinker();\n\n");
        sb.append("    /** 関数の名前（番地の配列の添え字の順）。 */\n");
        sb.append("    public static final List<String> NAMES = List.of(\n");
        for (int i = 0; i < commands.size(); i++) {
            if (i % 4 == 0) sb.append(i == 0 ? "            " : "\n            ");
            else sb.append(" ");
            sb.append('"').append(commands.get(i).name()).append('"').append(i + 1 < commands.size() ? "," : ");\n\n");
        }
        sb.append("    /** 関数ごとの番地の引き方（0 = ローダ、1 = インスタンス、2 = デバイス。{@link #NAMES} の順）。 */\n");
        sb.append("    public static final String LEVELS = \"");
        for (Command c : commands) sb.append(c.level());
        sb.append("\";\n\n");
        for (Command c : commands) {
            sb.append("    private static final MethodHandle MH_").append(c.name()).append(" = LINKER.downcallHandle(");
            sb.append(c.javaReturn().equals("void") ? "FunctionDescriptor.ofVoid(" : "FunctionDescriptor.of(" + c.layoutReturn() + (c.params().isEmpty() ? "" : ", "));
            sb.append(String.join(", ", c.params().stream().map(Param::layout).toList())).append("));\n");
        }
        sb.append("\n    private final MemorySegment[] fn = new MemorySegment[").append(commands.size()).append("];\n\n");
        sb.append("    /** 関数の番地を {@code resolve}（名前と段 → 番地。無ければ {@code null} か番地 0）で引く。 */\n");
        sb.append("    public VkFunctions(BiFunction<String, Integer, MemorySegment> resolve) {\n");
        sb.append("        for (int i = 0; i < fn.length; i++) {\n");
        sb.append("            MemorySegment s = resolve.apply(NAMES.get(i), LEVELS.charAt(i) - '0');\n");
        sb.append("            fn[i] = s == null || s.address() == 0L ? MemorySegment.NULL : s;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    /** 関数 {@code name}（{@link #NAMES} にある名前）を引けたか（拡張を有効にしていなければ無い）。 */\n");
        sb.append("    public boolean has(String name) {\n");
        sb.append("        int i = NAMES.indexOf(name);\n");
        sb.append("        if (i < 0) throw new IllegalArgumentException(\"一覧に無い関数: \" + name);\n");
        sb.append("        return fn[i].address() != 0L;\n");
        sb.append("    }\n\n");
        sb.append("    private MemorySegment need(int i) {\n");
        sb.append("        MemorySegment s = fn[i];\n");
        sb.append("        if (s.address() == 0L) throw new UnsupportedOperationException(\"引けなかった Vulkan の関数: \" + NAMES.get(i));\n");
        sb.append("        return s;\n");
        sb.append("    }\n\n");
        sb.append("    private static RuntimeException rethrow(Throwable t) {\n");
        sb.append("        if (t instanceof RuntimeException r) return r;\n");
        sb.append("        if (t instanceof Error e) throw e;\n");
        sb.append("        return new IllegalStateException(t);\n");
        sb.append("    }\n");
        for (int i = 0; i < commands.size(); i++) {
            Command c = commands.get(i);
            sb.append("\n    /** {@code ").append(c.cReturn()).append(" ").append(c.name()).append("(");
            sb.append(String.join(", ", c.params().stream().map(p -> p.cType() + " " + p.name()).toList()));
            sb.append(")}。 */\n");
            sb.append("    public ").append(c.javaReturn()).append(" ").append(c.name()).append("(");
            sb.append(String.join(", ", c.params().stream().map(p -> p.javaType() + " " + p.name()).toList())).append(") {\n");
            sb.append("        try { ");
            if (!c.javaReturn().equals("void")) sb.append("return (").append(c.javaReturn()).append(") ");
            sb.append("MH_").append(c.name()).append(".invokeExact(need(").append(i).append(")");
            for (Param p : c.params()) sb.append(", ").append(p.name());
            sb.append("); } catch (Throwable t) { throw rethrow(t); }\n");
            sb.append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String renderStructs(List<Layout> layouts) {
        layouts.sort((a, b) -> a.name().compareTo(b.name()));
        StringBuilder sb = new StringBuilder(header("[structs]"));
        sb.append("/**\n");
        sb.append(" * Vulkan の描画器が使う構造体・共用体 ").append(layouts.size()).append(" 個の大きさ（{@code SIZEOF}）・揃え（{@code ALIGNOF}）と欄の位置（バイト。欄の名前は\n");
        sb.append(" * {@code vk.xml} のまま）。64 ビットの環境の C の並べ方。番地へは {@link VkStack} の呼び出し・{@code MemorySegment#set} で書く。\n");
        sb.append(" */\n");
        sb.append("public final class VkStructs {\n");
        sb.append("    private VkStructs() {}\n");
        for (Layout l : layouts) {
            sb.append("\n    /** {@code ").append(l.union() ? "union " : "struct ").append(l.name()).append("}: ");
            sb.append(String.join("; ", l.members().stream().map(m -> m.cType()).toList()).replace("*/", "* /").replace("@", "&#64;"));
            sb.append("。 */\n");
            sb.append("    public static final class ").append(l.name()).append(" {\n");
            sb.append("        public static final long SIZEOF = ").append(l.size()).append(", ALIGNOF = ").append(l.align());
            int col = 0;
            for (Member m : l.members()) {
                sb.append(col % 5 == 0 ? ",\n                " : ", ");
                sb.append(SourceVersion.isKeyword(m.name()) ? m.name() + "_" : m.name()).append(" = ").append(m.offset());
                col++;
            }
            sb.append(";\n    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static String renderConstants(List<Constant> consts) {
        StringBuilder sb = new StringBuilder(header("[constants]"));
        sb.append("/** Vulkan の描画器が使う定数 ").append(consts.size()).append(" 個（値は {@code vk.xml} の列挙・印・API の定数・拡張の番号から求めた）。 */\n");
        sb.append("public final class VkConst {\n");
        sb.append("    private VkConst() {}\n\n");
        for (Constant c : consts) {
            sb.append("    public static final ").append(c.javaType()).append(" ").append(c.name()).append(" = ").append(c.literal()).append(";\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    // ---- XML ----

    private static Element first(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) return e;
        }
        throw new IllegalArgumentException("<" + parent.getTagName() + "> に <" + tag + "> が無い");
    }

    private static String textOf(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) return e.getTextContent().strip();
        }
        return null;
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element e && tag.equals(e.getTagName())) out.add(e);
        }
        return out;
    }

    private static String text(Element e) {
        return e.getTextContent().strip();
    }
}
