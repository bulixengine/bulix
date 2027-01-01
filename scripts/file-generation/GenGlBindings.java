import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.SourceVersion;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 計画書 §3.8 BX-259 ③: Khronos の {@code gl.xml} から、GL の描画器が使う OpenGL の関数だけの FFM の呼び出しの部品
 * （{@code :core-desktop} の {@code desktop.gl.GlFunctions}）を生成する。
 *
 * <p>実行: {@code java scripts/file-generation/GenGlBindings.java scripts/file-generation/khronos/gl.xml scripts/file-generation/khronos/gl-functions.txt
 * core-desktop/src/main/java/io/github/bulixengine/desktop/gl/GlFunctions.java}</p>
 *
 * <p>{@code gl.xml} は KhronosGroup/OpenGL-Registry の {@code 6af574a14089ccfee87efe230ebcdd8742859813} の {@code xml/gl.xml}
 * （Apache-2.0）。使う関数の一覧は {@code gl-functions.txt}。生成物は手で直さない（{@code GlFunctionsTest} が生成し直して比べる）。</p>
 *
 * <p>型は C の呼び出しの規約のまま写す: 32 ビットの整数（{@code GLenum}・{@code GLint}・{@code GLuint}・{@code GLsizei}・
 * {@code GLbitfield}）は {@code int}、{@code GLboolean} は {@code byte}、{@code GLfloat} は {@code float}、{@code GLdouble} は
 * {@code double}、64 ビットの整数（{@code GLintptr}・{@code GLsizeiptr}・{@code GLint64}・{@code GLuint64}）と {@code GLsync}・
 * ポインタは {@code long}（64 ビットの環境だけ。ポインタは整数のレジスタで渡る）。</p>
 */
public final class GenGlBindings {
    private GenGlBindings() {}

    private static final String PACKAGE = "io.github.bulixengine.desktop.gl";
    private static final String REGISTRY_COMMIT = "6af574a14089ccfee87efe230ebcdd8742859813";

    /** C の型の名前 → {Java の型, FFM の配置}。 */
    private static final Map<String, String[]> SCALARS = Map.ofEntries(
            Map.entry("GLenum", new String[]{"int", "JAVA_INT"}),
            Map.entry("GLbitfield", new String[]{"int", "JAVA_INT"}),
            Map.entry("GLint", new String[]{"int", "JAVA_INT"}),
            Map.entry("GLuint", new String[]{"int", "JAVA_INT"}),
            Map.entry("GLsizei", new String[]{"int", "JAVA_INT"}),
            Map.entry("GLboolean", new String[]{"byte", "JAVA_BYTE"}),
            Map.entry("GLfloat", new String[]{"float", "JAVA_FLOAT"}),
            Map.entry("GLclampf", new String[]{"float", "JAVA_FLOAT"}),
            Map.entry("GLdouble", new String[]{"double", "JAVA_DOUBLE"}),
            Map.entry("GLclampd", new String[]{"double", "JAVA_DOUBLE"}),
            Map.entry("GLintptr", new String[]{"long", "JAVA_LONG"}),
            Map.entry("GLsizeiptr", new String[]{"long", "JAVA_LONG"}),
            Map.entry("GLint64", new String[]{"long", "JAVA_LONG"}),
            Map.entry("GLuint64", new String[]{"long", "JAVA_LONG"}),
            Map.entry("GLsync", new String[]{"long", "JAVA_LONG"}));

    record Param(String cType, String javaType, String layout, String name) {}

    record Command(String name, String cReturn, String javaReturn, String layoutReturn, List<Param> params, String since) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("usage: GenGlBindings <gl.xml> <gl-functions.txt> <out GlFunctions.java>");
            System.exit(2);
        }
        Path out = Path.of(args[2]);
        Files.writeString(out, generate(Path.of(args[0]), Path.of(args[1])), StandardCharsets.UTF_8);
        System.out.println("wrote " + out);
    }

    static String generate(Path xml, Path list) throws Exception {
        List<String> wanted = readList(list);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Element registry = factory.newDocumentBuilder().parse(xml.toFile()).getDocumentElement();
        Map<String, Element> commands = new HashMap<>();
        for (Element c : children(first(registry, "commands"), "command")) {
            commands.putIfAbsent(text(first(first(c, "proto"), "name")), c);
        }
        Map<String, String> since = firstFeature(registry);
        List<Command> out = new ArrayList<>();
        for (String name : wanted) {
            Element c = commands.get(name);
            if (c == null) throw new IllegalArgumentException("gl.xml に無い関数: " + name);
            out.add(command(name, c, since.getOrDefault(name, "拡張")));
        }
        return render(out);
    }

    private static List<String> readList(Path list) throws IOException {
        List<String> names = new ArrayList<>();
        for (String line : Files.readAllLines(list, StandardCharsets.UTF_8)) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (names.contains(s)) throw new IllegalArgumentException("一覧に 2 度ある関数: " + s);
            names.add(s);
        }
        return names;
    }

    /** 関数 → それを初めて含む GL（デスクトップ）の版（例 {@code GL 3.2}）。 */
    private static Map<String, String> firstFeature(Element registry) {
        Map<String, String> since = new HashMap<>();
        for (Element f : children(registry, "feature")) {
            if (!"gl".equals(f.getAttribute("api"))) continue;
            String version = "GL " + f.getAttribute("number");
            for (Element req : children(f, "require")) {
                for (Element c : children(req, "command")) since.putIfAbsent(c.getAttribute("name"), version);
            }
        }
        return since;
    }

    private static Command command(String name, Element c, String since) {
        String[] ret = type(protoType(first(c, "proto")), name);
        List<Param> params = new ArrayList<>();
        for (Element p : children(c, "param")) {
            String pname = text(first(p, "name"));
            String ctype = protoType(p);
            String[] t = type(ctype, name + " の " + pname);
            params.add(new Param(ctype, t[0], t[1], SourceVersion.isKeyword(pname) ? pname + "_" : pname));
        }
        return new Command(name, protoType(first(c, "proto")), ret[0], ret[1], params, since);
    }

    /** {@code <proto>}・{@code <param>} の名前を除いた C の型（例 {@code const GLchar *const*}）。 */
    private static String protoType(Element e) {
        StringBuilder sb = new StringBuilder();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element el && "name".equals(el.getTagName())) continue;
            sb.append(n.getTextContent());
        }
        return sb.toString().replaceAll("\\s+", " ").replace(" *", "*").strip();
    }

    private static String[] type(String ctype, String where) {
        if (ctype.contains("*")) return new String[]{"long", "JAVA_LONG"};
        if ("void".equals(ctype)) return new String[]{"void", null};
        String[] t = SCALARS.get(ctype.replace("const ", "").strip());
        if (t == null) throw new IllegalArgumentException("写し方を決めていない型: " + ctype + "（" + where + "）");
        return t;
    }

    private static String render(List<Command> commands) {
        StringBuilder sb = new StringBuilder();
        sb.append("// 生成物: scripts/file-generation/GenGlBindings.java が scripts/file-generation/khronos/gl.xml（KhronosGroup/OpenGL-Registry ")
          .append(REGISTRY_COMMIT, 0, 8).append("）と\n// scripts/file-generation/khronos/gl-functions.txt から作った。手で直さない（GlFunctionsTest が生成し直して比べる）。\n");
        sb.append("package ").append(PACKAGE).append(";\n\n");
        for (String l : List.of("JAVA_BYTE", "JAVA_DOUBLE", "JAVA_FLOAT", "JAVA_INT", "JAVA_LONG")) {
            sb.append("import static java.lang.foreign.ValueLayout.").append(l).append(";\n");
        }
        sb.append("\n");
        for (String i : List.of("java.lang.foreign.FunctionDescriptor", "java.lang.foreign.Linker", "java.lang.foreign.MemorySegment",
                "java.lang.invoke.MethodHandle", "java.util.List", "java.util.function.Function")) {
            sb.append("import ").append(i).append(";\n");
        }
        sb.append("\n/**\n");
        sb.append(" * GL の描画器が使う OpenGL の関数 ").append(commands.size()).append(" 個の FFM の呼び出しの部品（計画書 §3.8 BX-259 ③）。関数の形は Khronos の\n");
        sb.append(" * {@code gl.xml} のまま（整数は {@code int}、{@code GLboolean} は {@code byte}、64 ビットの整数・{@code GLsync}・ポインタは {@code long}）。\n");
        sb.append(" * 1 つの GL のコンテキストの関数の番地を持ち、そのコンテキストが現在のスレッドからだけ呼ぶ。配列・文字列・バッファを渡す形は\n");
        sb.append(" * {@link FfmGlApi} が持つ。\n");
        sb.append(" */\n");
        sb.append("public final class GlFunctions {\n");
        sb.append("    private static final Linker LINKER = Linker.nativeLinker();\n\n");
        sb.append("    /** 関数の名前（番地の配列の添え字の順）。 */\n");
        sb.append("    public static final List<String> NAMES = List.of(\n");
        for (int i = 0; i < commands.size(); i++) {
            if (i % 6 == 0) sb.append(i == 0 ? "            " : "\n            ");
            else sb.append(" ");
            sb.append('"').append(commands.get(i).name()).append('"').append(i + 1 < commands.size() ? "," : ");\n\n");
        }
        for (Command c : commands) {
            sb.append("    private static final MethodHandle MH_").append(c.name()).append(" = LINKER.downcallHandle(");
            sb.append(c.javaReturn().equals("void") ? "FunctionDescriptor.ofVoid(" : "FunctionDescriptor.of(" + c.layoutReturn() + (c.params().isEmpty() ? "" : ", "));
            sb.append(String.join(", ", c.params().stream().map(Param::layout).toList())).append("));\n");
        }
        sb.append("\n    private final MemorySegment[] fn = new MemorySegment[").append(commands.size()).append("];\n\n");
        sb.append("    /** 関数の番地を {@code resolve}（名前 → 番地。無ければ {@code null} か番地 0）で引く。 */\n");
        sb.append("    public GlFunctions(Function<String, MemorySegment> resolve) {\n");
        sb.append("        for (int i = 0; i < fn.length; i++) {\n");
        sb.append("            MemorySegment s = resolve.apply(NAMES.get(i));\n");
        sb.append("            fn[i] = s == null || s.address() == 0L ? MemorySegment.NULL : s;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    /** 関数 {@code name}（{@link #NAMES} にある名前）がこのコンテキストにあるか。 */\n");
        sb.append("    public boolean has(String name) {\n");
        sb.append("        int i = NAMES.indexOf(name);\n");
        sb.append("        if (i < 0) throw new IllegalArgumentException(\"一覧に無い関数: \" + name);\n");
        sb.append("        return fn[i].address() != 0L;\n");
        sb.append("    }\n\n");
        sb.append("    /** このコンテキストに無い関数の名前。 */\n");
        sb.append("    public List<String> missing() {\n");
        sb.append("        return NAMES.stream().filter(n -> !has(n)).toList();\n");
        sb.append("    }\n\n");
        sb.append("    private MemorySegment need(int i) {\n");
        sb.append("        MemorySegment s = fn[i];\n");
        sb.append("        if (s.address() == 0L) throw new UnsupportedOperationException(\"この GL のコンテキストに無い関数: \" + NAMES.get(i));\n");
        sb.append("        return s;\n");
        sb.append("    }\n\n");
        sb.append("    private static RuntimeException rethrow(Throwable t) {\n");
        sb.append("        if (t instanceof RuntimeException r) return r;\n");
        sb.append("        if (t instanceof Error e) throw e;\n");
        sb.append("        return new IllegalStateException(t);\n");
        sb.append("    }\n");
        // 1 関数の呼び出しを 1 行に詰める（約 100 関数でクラスが大きくならないように。クラスの規模の約束）
        for (int i = 0; i < commands.size(); i++) {
            Command c = commands.get(i);
            sb.append("\n    /** {@code ").append(c.cReturn()).append(" ").append(c.name()).append("(");
            sb.append(String.join(", ", c.params().stream().map(p -> p.cType() + " " + p.name()).toList()));
            sb.append(")}（").append(c.since()).append("）。 */\n");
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

    private static Element first(Element parent, String tag) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && tag.equals(e.getTagName())) return e;
        }
        throw new IllegalArgumentException("<" + parent.getTagName() + "> に <" + tag + "> が無い");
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
