package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 公開 API の署名のラチェット（ENGINE_REARCHITECTURE_PLAN BX-135）。公開のパッケージ（{@link PublicFaces#PACKAGES}。今は {@code api.*}）の公開・protected の型と、そのコンストラクタ・メソッド・欄の
 * 署名（総称型・throws・修飾子を含む）を {@code api-signatures.txt} と比べ、1 行でも違えば失敗する。
 *
 * <p>{@code ApiBoundaryTest}（内部型が漏れていないか）とは別に、意図しない破壊的変更（引数の型・戻り値・修飾子の変化、型や
 * メソッドの削除）と、気付かない追加を止める。意図した変更なら {@code ./gradlew :core:test --tests '*ApiSignatureTest' -Papi.update}
 * で表を書き直し、差分を目で見てからコミットする。</p>
 */
class ApiSignatureTest {

    static final Path SOURCE_ROOT = Path.of("core/src/main/java");
    static final String API_PACKAGE = "io.github.bulixengine.api";
    /** 表では、読みやすさのために型の名前からこの接頭辞を除く（{@code api.dom.Element} のように書く）。 */
    static final String PREFIX = "io.github.bulixengine.";
    static final Path TABLE = Path.of("core/src/test/resources/architecture_guards/api-signatures.txt");
    static final String HEADER = "# 公開 API の署名（ENGINE_REARCHITECTURE_PLAN BX-135。ApiSignatureTest が生成・検査する）。手で書き換えない。\n"
            + "# 更新: ./gradlew :core:test --tests '*ApiSignatureTest' -Papi.update（差分を目で見てからコミット）。\n"
            + "# 形式: 型の行（総称の宣言・上位の型・sealed の許可リスト）の下に、字下げしてメンバーの行（Java の toGenericString。名前の io.github.bulixengine. は省く）。型もメンバーも名前順。\n"
            + "# record は要素（型と名前）を、列挙は定数を宣言の順に 1 行で書く。公開の定数（基本型・文字列）は値を添える。\n"
            + "# 型の行の [実装: 利用者|装置] は外が実装する口（抽象メソッドの追加・戻り値の変更は実装者を壊す）、[実装: エンジン] は @ApiStatus.NonExtendable、[試験中] は @ApiStatus.Experimental（BX-367C）。";

    /** 宣言の表からビルドが生成する本体のソース（BX-316。公開の型付き CSS の {@code api.ui.css.Css}・{@code Keyword}。BX-364B）。 */
    static final Path GENERATED_ROOT = Path.of("core/build/generated/sources/css/java/main");

    /**
     * 公開のパッケージ（{@link PublicFaces#PACKAGES}。移行の前の {@code api} と BX-359 で決めた面）のソース（手書きと生成物）から、
     * 最上位の型の完全名を集める。どちらの根にも公開のパッケージの木が必ずある（無ければ作業ディレクトリか生成の誤り）。
     */
    static List<String> topLevelTypeNames() throws IOException {
        List<String> out = new java.util.ArrayList<>();
        for (Path root : List.of(SOURCE_ROOT, GENERATED_ROOT)) {
            List<Path> dirs = PublicFaces.existingPackageDirs(root);
            if (dirs.isEmpty()) throw new IOException("公開のパッケージのソースが無い: " + root);
            for (Path dir : dirs) {
                try (Stream<Path> files = Files.walk(dir)) {
                    files.filter(p -> p.toString().endsWith(".java") && !p.getFileName().toString().equals("package-info.java"))
                            .map(p -> root.relativize(p).toString().replace('\\', '/').replace('/', '.'))
                            .map(n -> n.substring(0, n.length() - ".java".length()))
                            .forEach(out::add);
                }
            }
        }
        return out.stream().sorted().toList();
    }

    /** 公開・protected の型（入れ子を含む）を名前順に。鍵は完全名。 */
    static TreeMap<String, Class<?>> exposedTypes() throws IOException, ClassNotFoundException {
        TreeMap<String, Class<?>> types = new TreeMap<>();
        ClassLoader loader = ApiSignatureTest.class.getClassLoader();
        for (String name : topLevelTypeNames()) collect(Class.forName(name, false, loader), types);
        return types;
    }

    private static boolean exposed(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    /** 公開・protected の型を、入れ子も含めて集める（外側が公開でない入れ子は外から見えないので入れない）。 */
    private static void collect(Class<?> c, TreeMap<String, Class<?>> out) {
        if (!exposed(c.getModifiers()) || c.isSynthetic() || c.isAnonymousClass()) return;
        out.put(c.getName(), c);
        for (Class<?> nested : c.getDeclaredClasses()) collect(nested, out);
    }

    /** 1 つの型の署名の行（型の行 1 行と、名前順のメンバーの行）。 */
    static List<String> signatureOf(Class<?> c) {
        StringBuilder head = new StringBuilder(c.toGenericString());
        Type sup = c.getGenericSuperclass();
        if (sup != null && sup != Object.class && !c.isEnum() && !c.isRecord()) head.append(" extends ").append(sup.getTypeName());
        Type[] ifs = c.getGenericInterfaces();
        if (ifs.length > 0) {
            head.append(c.isInterface() ? " extends " : " implements ");
            for (int i = 0; i < ifs.length; i++) head.append(i == 0 ? "" : ", ").append(ifs[i].getTypeName());
        }
        if (c.isSealed()) {
            // toGenericString は sealed を書かない。許可リストが変われば外の switch の網羅が変わる
            head.append(" sealed permits ").append(String.join(", ",
                    Stream.of(c.getPermittedSubclasses()).map(Class::getName).sorted().toList()));
        }
        List<String> ordered = new ArrayList<>(); // 宣言の順に意味がある並び（名前順に並べ替えない）
        if (c.isRecord()) {
            // 要素の宣言の順は正準のコンストラクタの引数の順と分解のパターンの順。同じ型の要素の入れ替えはコンストラクタの型の並びでは見えない
            ordered.add("record (" + String.join(", ", Stream.of(c.getRecordComponents())
                    .map(rc -> rc.getGenericType().getTypeName() + " " + rc.getName()).toList()) + ")");
        }
        if (c.isEnum()) {
            // 定数の順は ordinal・compareTo・values() の順
            ordered.add("enum (" + String.join(", ", Stream.of(c.getEnumConstants()).map(e -> ((Enum<?>) e).name()).toList()) + ")");
        }
        List<String> members = new ArrayList<>();
        for (Constructor<?> k : c.getDeclaredConstructors()) {
            if (exposed(k.getModifiers()) && !k.isSynthetic()) members.add(k.toGenericString());
        }
        for (Method m : c.getDeclaredMethods()) {
            if (exposed(m.getModifiers()) && !m.isSynthetic() && !m.isBridge()) members.add(m.toGenericString());
        }
        for (Field f : c.getDeclaredFields()) {
            if (exposed(f.getModifiers()) && !f.isSynthetic()) members.add(f.toGenericString() + constantValue(f));
        }
        members.sort(null);
        List<String> out = new ArrayList<>(members.size() + ordered.size() + 1);
        out.add(head.toString());
        for (String m : ordered) out.add("    " + m);
        for (String m : members) out.add("    " + m);
        return out;
    }

    /** 公開の定数（static final の基本型・文字列）の値（{@code " = 値"}）。値は呼び手のクラスへ埋め込まれるので、変えれば再コンパイルまで食い違う。 */
    static String constantValue(Field f) {
        int mod = f.getModifiers();
        if (!Modifier.isStatic(mod) || !Modifier.isFinal(mod) || !(f.getType().isPrimitive() || f.getType() == String.class)) return "";
        try {
            f.setAccessible(true);
            Object v = f.get(null);
            return " = " + (v instanceof String str ? '"' + str.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"' : v);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("定数の値を読めない: " + f, e);
        }
    }

    /** 今のコードの署名の表（ヘッダを除く行）。 */
    static List<String> currentSignatures() throws IOException, ClassNotFoundException {
        TreeMap<String, Class<?>> types = exposedTypes();
        var ledger = ApiImplementersTest.ledger();
        var marks = ApiMarks.all();
        List<String> lines = new ArrayList<>();
        for (Class<?> c : types.values()) {
            List<String> sig = signatureOf(c);
            ApiMarks.Marks m = marks.getOrDefault(c.getName(), ApiMarks.Marks.NONE);
            sig.set(0, sig.get(0) + ApiImplementersTest.implementerTag(c, ledger, marks) + (m.experimental() ? " [試験中]" : ""));
            for (String l : sig) lines.add(l.replace(PREFIX, ""));
        }
        return lines;
    }

    /** 表とコードの差（表にだけある行は「-」、コードにだけある行は「+」）。順序は表とコードの並び順。 */
    static List<String> diff(List<String> expected, List<String> actual) {
        Set<String> exp = new LinkedHashSet<>(expected), act = new LinkedHashSet<>(actual);
        List<String> out = new ArrayList<>();
        for (String l : exp) if (!act.contains(l)) out.add("- " + l.strip());
        for (String l : act) if (!exp.contains(l)) out.add("+ " + l.strip());
        return out;
    }

    @Test
    void publicApiSignaturesMatchTheTable() throws Exception {
        List<String> actual = currentSignatures();
        assertTrue(actual.size() > 300, "api.* の署名が集まっている: " + actual.size());
        if (Boolean.getBoolean("api.update")) {
            Files.writeString(TABLE, HEADER + "\n" + String.join("\n", actual) + "\n", StandardCharsets.UTF_8);
            System.out.println("api-signatures.txt を書き直した（" + actual.size() + " 行）");
            return;
        }
        assertTrue(Files.exists(TABLE), "表が無い。-Papi.update で作る: " + TABLE);
        List<String> expected = Files.readAllLines(TABLE, StandardCharsets.UTF_8).stream().filter(l -> !l.startsWith("#") && !l.isBlank()).toList();
        if (!expected.equals(actual)) {
            List<String> d = diff(expected, actual);
            fail("公開 API の署名が表と違う（" + d.size() + " 行）。意図した変更なら -Papi.update で表を書き直し、差分を見てからコミットする:\n"
                    + String.join("\n", d.isEmpty() ? List.of("（行は同じで並びだけが違う）") : d));
        }
    }

    // ---- 検査そのものの検査: 署名の変化を見落とさない ----

    @SuppressWarnings("unused")
    public static class FixtureA {
        public void take(int value) { }
        public <T extends Number> List<T> generic(List<? super T> in) { return null; }
        public static final int K = 1;
    }

    @SuppressWarnings("unused")
    public static class FixtureB {
        public void take(long value) { }
        public <T extends Number> List<T> generic(List<? super T> in) { return null; }
        public static final int K = 1;
    }

    @SuppressWarnings("unused")
    public static class FixtureC {
        public void take(int value) throws IOException { }
        public <T extends Number> List<T> generic(List<? super T> in) { return null; }
        public static final int K = 1;
        protected void hook() { }
        void packagePrivateIsNotApi() { }
        private void privateIsNotApi() { }
    }

    private static List<String> members(Class<?> c) {
        return signatureOf(c).stream().skip(1).map(l -> l.strip().replace(c.getName(), "X")).toList();
    }

    @Test
    void changingOneParameterTypeChangesTheSignature() {
        List<String> a = members(FixtureA.class), b = members(FixtureB.class);
        assertNotEquals(a, b);
        assertEquals(List.of("- public void X.take(int)", "+ public void X.take(long)"), diff(a, b));
    }

    @Test
    void throwsGenericsAndVisibilityAreCaptured() {
        List<String> c = members(FixtureC.class);
        assertTrue(c.contains("public void X.take(int) throws java.io.IOException"), c.toString());
        assertTrue(c.contains("public <T extends java.lang.Number> java.util.List<T> X.generic(java.util.List<? super T>)"), c.toString());
        assertTrue(c.contains("protected void X.hook()"), c.toString());
        assertTrue(c.contains("public static final int X.K = 1"), c.toString());
        assertFalse(c.stream().anyMatch(l -> l.contains("IsNotApi")), "package-private と private は API ではない: " + c);
    }

    // ---- record の要素の順・sealed の許可リスト・列挙の順・定数の値（BX-367C） ----

    /** {@code HostTextRun} の同じ型の要素（{@code bold}・{@code italic}）を入れ替えた形。 */
    public record RunA(String text, boolean bold, boolean italic) {}

    public record RunB(String text, boolean italic, boolean bold) {}

    @Test
    void swappingTwoRecordComponentsOfTheSameTypeChangesTheSignature() {
        List<String> a = members(RunA.class), b = members(RunB.class);
        assertEquals(signatureOf(RunA.class).stream().filter(l -> l.contains("(java.lang.String,boolean,boolean)")).count(),
                signatureOf(RunB.class).stream().filter(l -> l.contains("(java.lang.String,boolean,boolean)")).count(),
                "コンストラクタの型の並びは同じ（これだけでは入れ替えが見えない）");
        assertTrue(a.contains("record (java.lang.String text, boolean bold, boolean italic)"), a.toString());
        assertEquals(List.of("- record (java.lang.String text, boolean bold, boolean italic)",
                "+ record (java.lang.String text, boolean italic, boolean bold)"), diff(a, b));
    }

    public sealed interface ShapeA permits Circle, Square {}

    public sealed interface ShapeB permits Circle {}

    public record Circle(double r) implements ShapeA, ShapeB {}

    public record Square(double side) implements ShapeA {}

    public enum OrderA { FIRST, SECOND }

    public enum OrderB { SECOND, FIRST }

    public static final class ConstA { public static final int LIMIT = 16; public static final String NAME = "a\"b"; }

    public static final class ConstB { public static final int LIMIT = 32; public static final String NAME = "a\"b"; }

    @Test
    void permittedSubclassesEnumOrderAndConstantValuesAreCaptured() {
        String a = signatureOf(ShapeA.class).get(0), b = signatureOf(ShapeB.class).get(0);
        assertTrue(a.endsWith(" sealed permits " + Circle.class.getName() + ", " + Square.class.getName()), a);
        assertTrue(b.endsWith(" sealed permits " + Circle.class.getName()), b);
        assertEquals(List.of("- enum (FIRST, SECOND)", "+ enum (SECOND, FIRST)"), diff(members(OrderA.class), members(OrderB.class)));
        List<String> ca = members(ConstA.class);
        assertTrue(ca.contains("public static final java.lang.String X.NAME = \"a\\\"b\""), ca.toString());
        assertEquals(List.of("- public static final int X.LIMIT = 16", "+ public static final int X.LIMIT = 32"),
                diff(ca, members(ConstB.class).stream().map(l -> l.replace("ConstB", "X")).toList()));
    }
}
