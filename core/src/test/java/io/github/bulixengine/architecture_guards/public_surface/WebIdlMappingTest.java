package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Web IDL と Java の対応表 {@code web-idl-mapping.txt}（計画書 §2.5 の BX-361A の完了条件）の番人。
 *
 * <ul>
 *   <li>Web の標準の棚（{@link PublicFaces#WEB}）の公開の型・メンバーは全て表に 1 行を持つ（IDL に対応の無いメンバー、つまりホスト専用のメンバーをその棚に置かない）。
 *       消えたメンバーの行は残さない。</li>
 *   <li>型の行は IDL の宣言（{@code interface Text : CharacterData}・{@code Element includes ParentNode}）を書き、Java の型がその上位の型・
 *       mixin を実装していることを確かめる。</li>
 *   <li>メンバーの行は IDL のメンバー・JS の書き方・期待値・利用例の試験を持つ。名前が規約（属性 {@code x} は {@code getX/isX/setX}、
 *       操作 {@code f()} は {@code f}、定数は同じ名前）から外れるなら、差異の欄に理由を書く。</li>
 *   <li>試験の欄の試験は、コンパイルしたクラスがそのメンバー（型の行なら型）を参照する（{@link PublicApiMigrationTest#uses}）。</li>
 * </ul>
 * {@code -Dratchet.update=true} で、表に無いメンバーの行を規約から作って足す（期待値は PENDING。手で埋める）。
 */
class WebIdlMappingTest {
    static final Path TABLE = Path.of("core/src/test/resources/architecture_guards/web-idl-mapping.txt");
    private static final String HEADER = """
            # Web IDL と Java の対応表（計画書 §2.5 の BX-361A。WebIdlMappingTest が検査する）。
            # 形式: Java（型か 型#メンバー(引数の型)）| IDL | JS | 期待値 | 試験 | 差異（規約から外れる Java の表記の理由。無ければ -）""";

    record Row(String key, String idl, String js, String expected, String test, String difference) {}

    static Map<String, Row> rows() throws IOException {
        Map<String, Row> out = new TreeMap<>();
        RatchetSupport.read(TABLE, 6).forEach((k, v) -> out.put(k, new Row(k, v[0], v[1], v[2], v[3], v[4])));
        return out;
    }

    /** web の公開の型（入れ子を含む）。鍵は {@code web.} を除いた名前（入れ子は $）。 */
    static Map<String, Class<?>> webTypes() throws Exception {
        Map<String, Class<?>> out = new TreeMap<>();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            if (PublicFaces.isWeb(c.getName())) out.put(c.getName().substring(c.getPackageName().length() + 1), c);
        }
        return out;
    }

    /** 型が宣言する公開のメンバーの鍵（{@code 型#名前(引数の単純名)}・{@code 型#名前} は欄）。 */
    static Map<String, java.lang.reflect.Member> members(String type, Class<?> c) {
        Map<String, java.lang.reflect.Member> out = new TreeMap<>();
        for (Method m : c.getDeclaredMethods()) {
            if (!PublicFaces.exposed(m.getModifiers()) || m.isSynthetic() || m.isBridge()) continue;
            if (c.isEnum() && (m.getName().equals("values") || m.getName().equals("valueOf"))) continue;
            if (c.isRecord() && isRecordAccessor(c, m)) continue;
            if (!c.isInterface() && isObjectProtocol(m)) continue;
            out.put(type + "#" + m.getName() + params(m.getParameterTypes()), m);
        }
        for (Constructor<?> k : c.getDeclaredConstructors()) {
            if (PublicFaces.exposed(k.getModifiers()) && !k.isSynthetic()) out.put(type + "#<init>" + params(k.getParameterTypes()), k);
        }
        for (Field f : c.getDeclaredFields()) {
            if (PublicFaces.exposed(f.getModifiers()) && !f.isSynthetic()) out.put(type + "#" + f.getName(), f);
        }
        return out;
    }

    /** 類の equals・hashCode・toString は Java の値の約束で IDL のメンバーではない（インターフェースが宣言し直す toString は IDL の stringifier）。 */
    private static boolean isObjectProtocol(Method m) {
        return switch (m.getName()) {
            case "equals" -> m.getParameterCount() == 1 && m.getParameterTypes()[0] == Object.class;
            case "hashCode", "toString" -> m.getParameterCount() == 0;
            default -> false;
        };
    }

    private static boolean isRecordAccessor(Class<?> c, Method m) {
        return m.getParameterCount() == 0 && Arrays.stream(c.getRecordComponents()).anyMatch(rc -> rc.getName().equals(m.getName()));
    }

    static String params(Class<?>[] types) {
        return Arrays.stream(types).map(t -> t.getSimpleName()).collect(Collectors.joining(",", "(", ")"));
    }

    @Test
    void everyWebMemberHasAnIdlRow() throws Exception {
        Map<String, Row> rows = rows();
        Map<String, Class<?>> types = webTypes();
        Map<String, String> expected = new TreeMap<>();
        for (var e : types.entrySet()) {
            expected.put(e.getKey(), "type");
            members(e.getKey(), e.getValue()).keySet().forEach(k -> expected.put(k, "member"));
        }
        if (RatchetSupport.UPDATE) update(rows, expected.keySet(), types);
        List<String> bad = new ArrayList<>();
        for (String k : expected.keySet()) if (!rows.containsKey(k)) bad.add("IDL の行が無い web のメンバー（ホスト専用は web に置かない）: " + k);
        for (String k : rows.keySet()) if (!expected.containsKey(k)) bad.add("もう無い型・メンバーの行: " + k);
        for (Row r : rows.values()) {
            for (String v : List.of(r.idl(), r.js(), r.expected(), r.test(), r.difference())) {
                if (v.isBlank() || v.contains("PENDING")) bad.add("欄が埋まっていない: " + r.key());
            }
        }
        System.out.println("WEB_IDL_MAPPING rows=" + rows.size() + " types=" + types.size());
        assertEquals(List.of(), bad, "Web IDL と Java の対応表（" + TABLE + "）");
    }

    /** {@code interface X : Parent} と {@code X includes A, B}: 型の行の IDL の上位の型・mixin を Java の型が実装する。 */
    static final Pattern INHERITS = Pattern.compile(":\\s*(\\w+)");
    static final Pattern INCLUDES = Pattern.compile("includes\\s+([\\w,\\s]+)");

    @Test
    void typeRowsMatchTheJavaHierarchy() throws Exception {
        Map<String, Class<?>> types = webTypes();
        List<String> bad = new ArrayList<>();
        for (Row r : rows().values()) {
            if (r.key().contains("#")) continue;
            Class<?> c = types.get(r.key());
            if (c == null) continue;
            List<String> supers = new ArrayList<>();
            Matcher m = INHERITS.matcher(r.idl());
            if (m.find()) supers.add(m.group(1));
            Matcher inc = INCLUDES.matcher(r.idl());
            if (inc.find()) for (String s : inc.group(1).split(",")) supers.add(s.trim());
            for (String s : supers) {
                Class<?> sup = types.get(s);
                if (sup == null) bad.add(r.key() + ": IDL の上位 " + s + " が web に無い");
                else if (!sup.isAssignableFrom(c)) bad.add(r.key() + " は " + s + " を実装しない（IDL: " + r.idl() + "）");
            }
        }
        assertEquals(List.of(), bad, "型の関係（" + TABLE + "）");
    }

    /** IDL の名前から Java の名前を導く規約。外れるなら差異の欄に理由を書く。 */
    @Test
    void namesFollowTheConventionOrStateTheDifference() throws Exception {
        List<String> bad = new ArrayList<>();
        for (Row r : rows().values()) {
            if (!r.key().contains("#")) continue;
            if (!r.difference().equals("-")) continue;
            String javaName = r.key().substring(r.key().indexOf('#') + 1, r.key().contains("(") ? r.key().indexOf('(') : r.key().length());
            if (!conventional(javaName, r.idl())) bad.add(r.key() + " ↔ " + r.idl() + ": 規約の名前でないので差異の欄に理由を書く");
        }
        assertEquals(List.of(), bad, "Java 固有の表記差（" + TABLE + "）");
    }

    static boolean conventional(String javaName, String idl) {
        Matcher m = Pattern.compile("^(?:new\\s+(\\w+)\\(|(\\w+)\\.(\\w+)(\\(\\))?)").matcher(idl);
        if (!m.find()) return false;
        if (m.group(1) != null) return javaName.equals("<init>");
        String member = m.group(3);
        if (m.group(4) != null) return javaName.equals(member);
        if (member.equals(member.toUpperCase(Locale.ROOT))) return javaName.equals(member);
        if (member.startsWith("is") && member.length() > 2 && Character.isUpperCase(member.charAt(2))) return javaName.equals(member); // isTrusted・isComposing
        String cap = Character.toUpperCase(member.charAt(0)) + member.substring(1);
        return javaName.equals("get" + cap) || javaName.equals("is" + cap) || javaName.equals("set" + cap);
    }

    /**
     * 期待値の欄を Java の署名と照らす（BX-361B）: {@code → T} は戻り値の型（IDL の型から Java の型への規約）、{@code = N} は定数の値、
     * {@code 次の読み出しが書いた値を返す} は同じ型の読み出しがあること、{@code 新しい X}・{@code 組み立てた X}・{@code X の値} は作る型、
     * 組み立て口は自分か {@code Builder} を返すこと。照らせない形の期待値は落とす（書き方を増やすなら規則も足す）。
     */
    @Test
    void expectationsMatchTheJavaSignatures() throws Exception {
        Map<String, Class<?>> types = webTypes();
        Map<String, java.lang.reflect.Member> all = new TreeMap<>();
        types.forEach((k, c) -> all.putAll(members(k, c)));
        List<String> bad = new ArrayList<>();
        int checked = 0;
        for (Row r : rows().values()) {
            if (!r.key().contains("#")) continue; // 型の行は typeRowsMatchTheJavaHierarchy
            java.lang.reflect.Member m = all.get(r.key());
            if (m == null) continue; // everyWebMemberHasAnIdlRow が落とす
            String problem = expectationProblem(r.expected(), m, types);
            if (problem != null) bad.add(r.key() + "（" + r.expected() + "）: " + problem);
            checked++;
        }
        System.out.println("WEB_IDL_EXPECTATIONS checked=" + checked);
        assertTrue(checked >= 550, "照らした行が少なすぎる: " + checked);
        assertEquals(List.of(), bad, "対応表の期待値と Java の署名（" + TABLE + "）");
    }

    /** 期待値 {@code expected} がメンバー {@code m} の署名と合わなければ理由、合えば null。 */
    static @org.jetbrains.annotations.Nullable String expectationProblem(String expected, java.lang.reflect.Member m, Map<String, Class<?>> types) {
        Class<?> owner = m.getDeclaringClass();
        if (expected.startsWith("= ")) {
            if (!(m instanceof Field f) || !Modifier.isStatic(f.getModifiers()) || !Modifier.isFinal(f.getModifiers())) return "定数ではない";
            try {
                Object v = f.get(null);
                String want = expected.substring(2).trim();
                return v instanceof Number n && Long.toString(n.longValue()).equals(want) || String.valueOf(v).equals(want) ? null : "値は " + v;
            } catch (IllegalAccessException e) {
                return "読めない: " + e;
            }
        }
        if (expected.startsWith("→ ")) {
            if (!(m instanceof Method method)) return "メソッドではない";
            String t = expected.substring(2);
            int note = t.indexOf('（');
            if (note >= 0) t = t.substring(0, note);
            return idlTypeMatches(t.trim(), method.getReturnType(), types) ? null : "戻り値は " + method.getReturnType().getSimpleName();
        }
        if (expected.equals("次の読み出しが書いた値を返す")) {
            if (!(m instanceof Method setter) || setter.getParameterCount() != 1 || !setter.getName().startsWith("set")) return "1 引数の setX ではない";
            String attr = setter.getName().substring(3);
            Class<?> p = setter.getParameterTypes()[0];
            for (String prefix : List.of("get", "is")) {
                try {
                    Method getter = owner.getMethod(prefix + attr);
                    if (wrap(getter.getReturnType()).isAssignableFrom(wrap(p)) || wrap(p).isAssignableFrom(wrap(getter.getReturnType()))) return null;
                    if (p.isArray() && List.class.isAssignableFrom(getter.getReturnType())) return null; // 引数の sequence は配列でも受ける
                    return "読み出し " + getter.getName() + " の型 " + getter.getReturnType().getSimpleName() + " が " + p.getSimpleName() + " と違う";
                } catch (NoSuchMethodException ignored) {
                    // 次の接頭辞
                }
            }
            return "読み出し get" + attr + "/is" + attr + " が無い";
        }
        String made = expected.startsWith("新しい ") ? expected.substring(4)
                : expected.startsWith("組み立てた ") ? expected.substring(6)
                : expected.endsWith(" の値") ? expected.substring(0, expected.length() - 3) : null;
        if (made != null) {
            int note = made.indexOf('（');
            String name = (note >= 0 ? made.substring(0, note) : made).trim();
            Class<?> produced = m instanceof Constructor<?> ? owner : m instanceof Method method ? method.getReturnType() : null;
            return produced != null && produced.getSimpleName().equals(name) ? null : "作る型は " + (produced == null ? "無い" : produced.getSimpleName());
        }
        if (expected.equals("同じ組み立て口（続けて書ける）")) {
            return m instanceof Method method && method.getReturnType() == owner ? null : "組み立て口を返さない";
        }
        if (expected.equals("空の組み立て口")) {
            return m instanceof Method method && Modifier.isStatic(method.getModifiers()) && method.getReturnType().getSimpleName().equals("Builder")
                    ? null : "Builder を返す static の口ではない";
        }
        if (expected.equals("名前と値の組を順に")) {
            return m instanceof Method method && java.util.Iterator.class.isAssignableFrom(method.getReturnType()) ? null : "Iterator を返さない";
        }
        if (expected.startsWith("名前・値")) return m instanceof Constructor<?> && owner.isRecord() ? null : "record の作り方ではない";
        return "照らす規則の無い期待値の形";
    }

    /** IDL の型 {@code idl} の値を Java の型 {@code java} で返してよいか（差異の欄の規約: long は int、sequence は List、Promise は CompletionStage）。 */
    static boolean idlTypeMatches(String idl, Class<?> java, Map<String, Class<?>> types) {
        if (idl.equals("unsigned long?")) return java == Integer.class; // 無い値は null（null のある数は箱の型で返す）
        String t = idl.endsWith("?") ? idl.substring(0, idl.length() - 1) : idl;
        if (t.startsWith("sequence<") || t.startsWith("FrozenArray<")) return List.class.isAssignableFrom(java);
        if (t.startsWith("Promise<")) return java.util.concurrent.CompletionStage.class.isAssignableFrom(java);
        return switch (t) {
            case "undefined" -> java == void.class;
            case "boolean" -> java == boolean.class;
            case "DOMString", "USVString", "CSSOMString" -> java == String.class;
            case "long", "unsigned long", "long long", "unsigned long long" -> java == int.class || java == long.class;
            case "short", "unsigned short" -> java == short.class || java == int.class;
            case "double", "unrestricted double", "DOMHighResTimeStamp" -> java == double.class;
            case "float", "unrestricted float" -> java == float.class;
            case "any", "object" -> java == Object.class;
            case "DOMStringMap" -> Map.class.isAssignableFrom(java);
            default -> {
                Class<?> web = types.get(t);
                yield web != null ? web.isAssignableFrom(java) : java.getSimpleName().equals(t);
            }
        };
    }

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == boolean.class) return Boolean.class;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == double.class) return Double.class;
        if (c == float.class) return Float.class;
        if (c == short.class) return Short.class;
        return c;
    }

    @Test
    void idlTypesMapToTheJavaConvention() throws Exception {
        Map<String, Class<?>> types = webTypes();
        assertTrue(idlTypeMatches("long", int.class, types));
        assertTrue(idlTypeMatches("sequence<DOMString>", List.class, types));
        assertTrue(idlTypeMatches("Element?", types.get("HTMLElement"), types), "部分型を返してよい");
        assertTrue(!idlTypeMatches("Element", types.get("Node"), types), "上位の型は返せない");
        assertTrue(!idlTypeMatches("boolean", Boolean.class, types));
        assertTrue(!idlTypeMatches("DOMString", Object.class, types));
    }

    @Test
    void everyRowNamesATestThatUsesIt() throws Exception {
        Map<String, List<Path>> tests = PublicApiMigrationTest.testClassesBySimpleName();
        Map<String, ClassRefs.Refs> cache = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        for (Row r : rows().values()) {
            List<Path> files = tests.get(r.test());
            if (files == null) {
                bad.add("試験のクラスが無い: " + r.test() + " ← " + r.key());
                continue;
            }
            ClassRefs.Refs refs = cache.computeIfAbsent(r.test(), k -> readAll(files));
            if (!usesRow(refs, files, r)) bad.add(r.test() + " は " + r.key() + " を使わない");
        }
        assertEquals(List.of(), bad, "対応表の試験は、コンパイルしたクラスがその型・メンバーを参照する");
    }

    /** 試験がその行を使うか。コンパイル時の定数（IDL の const）は javac が値を埋めてクラスに参照が残らないので、試験のソースの {@code 型.名前} で照らす。 */
    private static boolean usesRow(ClassRefs.Refs refs, List<Path> classFiles, Row r) {
        String constant = constantName(r.key());
        if (constant != null) return sourceOf(classFiles).contains(constant);
        return PublicApiMigrationTest.uses(refs, asLedgerRow(r), WebIdlMappingTest::load);
    }

    /** 鍵がコンパイル時の定数の欄なら、ソースに書く {@code 単純名.名前}。そうでなければ null。 */
    private static @org.jetbrains.annotations.Nullable String constantName(String key) {
        int hash = key.indexOf('#');
        if (hash < 0 || key.contains("(")) return null;
        Class<?> owner = webType(key.substring(0, hash));
        if (owner == null) return null;
        try {
            Field f = owner.getDeclaredField(key.substring(hash + 1));
            boolean constant = Modifier.isStatic(f.getModifiers()) && Modifier.isFinal(f.getModifiers())
                    && (f.getType().isPrimitive() || f.getType() == String.class);
            return constant ? owner.getSimpleName() + "." + f.getName() : null;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** 試験のクラスのソース（{@code core/src/test/java} の下。最初のクラスファイルの位置から引く）。 */
    private static String sourceOf(List<Path> classFiles) {
        String path = classFiles.get(0).toString().replace('\\', '/');
        int at = path.indexOf("/io/github/");
        String rel = path.substring(at + 1).replaceAll("\\$.*", "").replace(".class", "") + ".java";
        try {
            return Files.readString(Path.of("core/src/test/java").resolve(rel));
        } catch (IOException e) {
            return "";
        }
    }

    /** 台帳の行の形（メンバーは名前だけで照らす。多重定義は同じ名前のどれかを呼べばよい）。 */
    private static PublicApiMigrationTest.Row asLedgerRow(Row r) {
        int member = r.key().indexOf('#');
        Class<?> owner = webType(member < 0 ? r.key() : r.key().substring(0, member));
        String shelf = owner == null ? "api.dom" : PublicFaces.shelfOf(PublicFaces.key(owner));
        String key = shelf + "." + r.key();
        int paren = key.indexOf('(');
        if (paren >= 0) key = key.substring(0, paren);
        return new PublicApiMigrationTest.Row(key, shelf, "BX-361A", "-", r.test());
    }

    /** 表の型の名前（パッケージを除く。入れ子は $）の型。どの棚にあるかは表に書かない。 */
    private static Class<?> webType(String name) {
        for (String shelf : PublicFaces.WEB) {
            Class<?> c = load(PublicFaces.ROOT + shelf + "." + name);
            if (c != null) return c;
        }
        return null;
    }

    private static Class<?> load(String internalName) {
        try {
            return Class.forName(internalName.replace('/', '.'), false, WebIdlMappingTest.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    private static ClassRefs.Refs readAll(List<Path> files) {
        ClassRefs.Refs acc = new ClassRefs.Refs(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
        for (Path f : files) {
            try (InputStream in = Files.newInputStream(f)) {
                ClassRefs.Refs r = ClassRefs.read(in);
                acc.members().addAll(r.members());
                acc.classes().addAll(r.classes());
                acc.strings().addAll(r.strings());
            } catch (IOException e) {
                throw new IllegalStateException(f.toString(), e);
            }
        }
        return acc;
    }

    // ---- 表を作り直す（-Dratchet.update=true） ----

    private static void update(Map<String, Row> rows, java.util.Set<String> keys, Map<String, Class<?>> types) throws Exception {
        Map<String, List<Path>> tests = PublicApiMigrationTest.testClassesBySimpleName();
        Map<String, ClassRefs.Refs> cache = new TreeMap<>();
        List<String> out = new ArrayList<>();
        for (String k : keys) {
            Row r = rows.get(k);
            if (r == null) r = derive(k, types);
            if (r.test().equals("PENDING")) r = new Row(r.key(), r.idl(), r.js(), r.expected(), findTest(r, tests, cache), r.difference());
            out.add(String.join(" | ", r.key(), r.idl(), r.js(), r.expected(), r.test(), r.difference()));
        }
        RatchetSupport.write(TABLE, HEADER, out);
        rows.clear();
        rows.putAll(rows());
    }

    private static String findTest(Row r, Map<String, List<Path>> tests, Map<String, ClassRefs.Refs> cache) {
        String best = "PENDING";
        for (var e : tests.entrySet()) {
            if (!e.getKey().endsWith("Test")) continue;
            ClassRefs.Refs refs = cache.computeIfAbsent(e.getKey(), k -> readAll(e.getValue()));
            if (usesRow(refs, e.getValue(), r)) {
                boolean preferred = e.getValue().get(0).toString().replace('\\', '/').contains("/api/");
                if (best.equals("PENDING") || preferred) best = e.getKey();
                if (preferred) break;
            }
        }
        return best;
    }

    /** 規約から行を作る（getX → 属性 x、setX → 属性 x への代入、ほかは同名の操作）。 */
    static Row derive(String key, Map<String, Class<?>> types) {
        int hash = key.indexOf('#');
        if (hash < 0) {
            Class<?> c = types.get(key);
            String kind = c.isInterface() ? "interface" : c.isEnum() ? "enum" : "dictionary";
            String sup = "";
            for (Class<?> i : c.getInterfaces()) {
                if (PublicFaces.isWeb(i.getName())) {
                    sup = " : " + i.getSimpleName();
                    break;
                }
            }
            return new Row(key, kind + " " + key.replace('$', '.') + sup, "-", "PENDING", "PENDING", "-");
        }
        String type = key.substring(0, hash).replace('$', '.');
        String rest = key.substring(hash + 1);
        String name = rest.contains("(") ? rest.substring(0, rest.indexOf('(')) : rest;
        String args = rest.contains("(") ? rest.substring(rest.indexOf('(') + 1, rest.length() - 1) : null;
        String obj = Character.toLowerCase(type.charAt(type.lastIndexOf('.') + 1)) + "";
        if (name.equals("<init>")) return new Row(key, "new " + type + "()", "new " + type + "(" + jsArgs(args) + ")", "PENDING", "PENDING", "-");
        if (args == null) return new Row(key, type + "." + name, type + "." + name, "PENDING", "PENDING", "-");
        for (String p : List.of("get", "is", "set")) {
            if (name.startsWith(p) && name.length() > p.length() && Character.isUpperCase(name.charAt(p.length()))) {
                String attr = Character.toLowerCase(name.charAt(p.length())) + name.substring(p.length() + 1);
                boolean setter = p.equals("set");
                if (setter && args.split(",").length != 1) break;
                if (!setter && !args.isEmpty()) break;
                return new Row(key, type + "." + attr, obj + "." + attr + (setter ? " = v" : ""), "PENDING", "PENDING", "-");
            }
        }
        return new Row(key, type + "." + name + "()", obj + "." + name + "(" + jsArgs(args) + ")", "PENDING", "PENDING", "-");
    }

    private static String jsArgs(String args) {
        if (args == null || args.isEmpty()) return "";
        String[] p = args.split(",");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length; i++) sb.append(i == 0 ? "" : ", ").append((char) ('a' + i));
        return sb.toString();
    }

    @Test
    void conventionAcceptsAttributesOperationsConstantsAndConstructors() {
        assertTrue(conventional("getTagName", "Element.tagName"));
        assertTrue(conventional("isTrusted", "Event.isTrusted"));
        assertTrue(conventional("isBubbles", "Event.bubbles"));
        assertTrue(conventional("setData", "CharacterData.data"));
        assertTrue(conventional("append", "ParentNode.append()"));
        assertTrue(conventional("ELEMENT_NODE", "Node.ELEMENT_NODE"));
        assertTrue(conventional("<init>", "new DOMRect()"));
        assertTrue(!conventional("newEvent", "new Event()"), "Window の生成口は差異の欄に理由が要る");
        assertTrue(!conventional("getChildren", "ParentNode.firstElementChild"));
    }
}
