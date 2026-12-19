package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.ClassRefs;
import io.github.bulixengine.core.RatchetSupport;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Member;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 公開範囲と移行先の台帳 {@code public-api-migration.txt}（計画書 PUBLIC_API_DESIGN の M6f-1）の番人。
 *
 * <ul>
 *   <li>公開の最上位の型は全て台帳に行を持つ（未分類 0）。入れ子の型とメンバーは外側の行に従い、移す先が違うものだけ
 *       {@code 型$入れ子}・{@code 型#メンバー} の行を足す。消えた型・メンバーの行は残さない。</li>
 *   <li>行は「面・移す段・移行先（削除なら {@code 削除:} と理由）・利用例の試験」を持つ。試験はコンパイルしたクラスがその型
 *       （メンバーの行ならそのメンバー）を実際に参照する（名前だけの割り当てを許さない）。段で型を移すときは、この試験も一緒に移す。</li>
 *   <li>署名の依存は面の向き（{@link PublicFaces#ALLOWED}）に従う: 例えば {@code ui} は {@code web} だけを、{@code web} はどの面も見ない。</li>
 * </ul>
 */
class PublicApiMigrationTest {
    static final Path TABLE = Path.of("core/src/test/resources/public-api-migration.txt");

    /** 台帳の 1 行。{@code key} は {@code api.dom.Element}・{@code api.dom.Document$LayoutObserver}・{@code api.dom.Element#play}。 */
    record Row(String key, String face, String stage, String destination, String test) {
        String type() {
            int hash = key.indexOf('#');
            return hash < 0 ? key : key.substring(0, hash);
        }

        String member() {
            int hash = key.indexOf('#');
            return hash < 0 ? null : key.substring(hash + 1);
        }
    }

    static Map<String, Row> rows() throws IOException {
        Map<String, Row> out = new TreeMap<>();
        RatchetSupport.read(TABLE, 5).forEach((k, v) -> out.put(k, new Row(k, v[0], v[1], v[2], v[3])));
        return out;
    }

    /** 型の面: 自分の行、無ければ外側の型の行の面。 */
    static String faceOf(Class<?> c, Map<String, Row> rows) {
        for (Class<?> t = c; t != null; t = t.getEnclosingClass()) {
            Row r = rows.get(PublicFaces.key(t));
            if (r != null) return r.face();
        }
        return null;
    }

    @Test
    void everyPublicTypeHasAMigrationRow() throws Exception {
        Map<String, Row> rows = rows();
        Map<String, Class<?>> types = new TreeMap<>();
        ApiSignatureTest.exposedTypes().values().forEach(c -> types.put(PublicFaces.key(c), c));
        List<String> bad = new ArrayList<>();
        for (var e : types.entrySet()) {
            if (e.getValue().getEnclosingClass() == null && !rows.containsKey(e.getKey())) bad.add("未分類の公開の型: " + e.getKey());
        }
        Map<String, Integer> byStage = new TreeMap<>();
        for (Row r : rows.values()) {
            Class<?> c = types.get(r.type());
            if (c == null) bad.add("もう無い型の行: " + r.key());
            else if (r.member() != null && !hasMember(c, r.member())) bad.add("もう無いメンバーの行: " + r.key());
            if (!PublicFaces.ALLOWED.containsKey(r.face())) bad.add("知らない面 " + r.face() + ": " + r.key());
            if (!PublicFaces.STAGES.contains(r.stage())) bad.add("知らない段 " + r.stage() + ": " + r.key());
            if (r.destination().isBlank() || r.destination().equals("PENDING")) bad.add("移行先か削除の理由が無い: " + r.key());
            if (r.destination().startsWith("削除") && !r.destination().startsWith("削除:")) bad.add("削除は「削除: 理由」と書く: " + r.key());
            if (r.test().isBlank()) bad.add("利用例の試験が無い: " + r.key());
            if (PublicFaces.DONE_STAGES.contains(r.stage())) {
                if (!r.key().startsWith(r.face() + ".")) bad.add("済んだ段 " + r.stage() + " の型が面 " + r.face() + " のパッケージに無い: " + r.key());
                if (!r.destination().startsWith("済み")) bad.add("済んだ段 " + r.stage() + " の移行先は「済み」で始める: " + r.key());
            }
            byStage.merge(r.stage(), 1, Integer::sum);
        }
        System.out.println("PUBLIC_API_MIGRATION rows=" + rows.size() + " types=" + types.size() + " byStage=" + byStage);
        assertEquals(List.of(), bad, "公開 API の台帳（" + TABLE + "。M6f-1）");
    }

    /** {@code @ApiStatus.Internal} の付いた宣言（修飾子・注釈を挟んで、型ならその名前、メンバーなら {@code (} の前の名前）。 */
    static final Pattern INTERNAL_MARK = Pattern.compile("@ApiStatus\\.Internal\\s+"
            + "(?:@[\\w.]+(?:\\([^)]*\\))?\\s+|(?:public|protected|static|final|abstract|default|sealed)\\s+)*"
            + "(?:(?:class|interface|record|enum)\\s+(\\w+)|[\\w<>\\[\\],.?\\s]+?\\s(\\w+)\\s*\\()");

    /**
     * {@code @ApiStatus.Internal} を付けた公開の宣言（公開の型に漏れた内部の口）は、外側の型の行に頼らず自分の行を持つ: 移す先か
     * 削除を 1 つずつ明示する（公開のまま残る内部の口を「外側と同じ面」で黙って移さない）。
     */
    @Test
    void internalMarkedDeclarationsHaveTheirOwnRow() throws IOException {
        Map<String, Row> rows = rows();
        List<String> keys = internalMarked();
        // M6f-3A で api.dom・api.event の内部の口（LayoutObserver・MutationObserver.Factory・StyleRule ほか）を消し、残りは 2 つ。
        // 拾う式そのものは internalMarkFindsTypesAndMembersPastAnnotations が見張る。
        assertTrue(keys.size() >= 2, "印の付いた宣言を拾えていない: " + keys);
        List<String> bad = new ArrayList<>();
        for (String k : keys) if (!rows.containsKey(k)) bad.add("@ApiStatus.Internal の宣言に自分の行が無い: " + k);
        assertEquals(List.of(), bad, "公開の型に漏れた内部の口（" + TABLE + "）");
    }

    /** 公開のパッケージのソース（手書きと生成物）で {@code @ApiStatus.Internal} を付けた宣言の台帳の鍵。 */
    static List<String> internalMarked() throws IOException {
        List<String> out = new ArrayList<>();
        for (Path root : List.of(ApiSignatureTest.SOURCE_ROOT, ApiSignatureTest.GENERATED_ROOT)) {
            for (Path dir : PublicFaces.existingPackageDirs(root)) {
                List<Path> files;
                try (Stream<Path> w = Files.walk(dir)) {
                    files = w.filter(p -> p.toString().endsWith(".java")).sorted().toList();
                }
                for (Path f : files) out.addAll(internalMarked(root.relativize(f).toString().replace('\\', '/'), Files.readString(f)));
            }
        }
        return out;
    }

    /** 1 つのソース（{@code rel} は根からの道 {@code io/github/bulixengine/api/X.java}）の印の付いた宣言の鍵。 */
    static List<String> internalMarked(String rel, String source) {
        String top = rel.substring(0, rel.length() - ".java".length()).replace('/', '.');
        top = top.startsWith(PublicFaces.ROOT) ? top.substring(PublicFaces.ROOT.length()) : top;
        String simple = top.substring(top.lastIndexOf('.') + 1);
        String code = source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
        List<String> out = new ArrayList<>();
        Matcher m = INTERNAL_MARK.matcher(code);
        while (m.find()) {
            if (m.group(1) != null) out.add(m.group(1).equals(simple) ? top : top + "$" + m.group(1));
            else out.add(top + "#" + m.group(2));
        }
        return out;
    }

    private static boolean hasMember(Class<?> c, String name) {
        List<Member> all = new ArrayList<>();
        all.addAll(List.of(c.getDeclaredMethods()));
        all.addAll(List.of(c.getDeclaredFields()));
        for (Member m : all) if (PublicFaces.exposed(m.getModifiers()) && m.getName().equals(name)) return true;
        return name.equals("<init>") && c.getDeclaredConstructors().length > 0;
    }

    @Test
    void everyRowNamesAUsageTestThatUsesIt() throws Exception {
        Map<String, List<Path>> tests = testClassesBySimpleName();
        assertTrue(tests.size() > 500, "試験のクラスが少なすぎる（場所の誤り）: " + tests.size());
        Map<String, ClassRefs.Refs> cache = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        for (Row r : rows().values()) {
            List<Path> files = tests.get(r.test());
            if (files == null) {
                bad.add("試験のクラスが無い: " + r.test() + " ← " + r.key());
                continue;
            }
            ClassRefs.Refs refs = cache.computeIfAbsent(r.test(), k -> readAll(files));
            if (!uses(refs, r, PublicApiMigrationTest::loadable)) bad.add(r.test() + " は " + r.key() + " を使わない");
        }
        assertEquals(List.of(), bad, "台帳の利用例の試験は、コンパイルしたクラスがその型・メンバーを参照する");
    }

    /** 試験のクラス（とその入れ子・ラムダの持ち主）が行の型を名指すか、メンバーの行ならそのメンバー（持ち主はその型か派生）を呼ぶか。 */
    static boolean uses(ClassRefs.Refs refs, Row r, Function<String, Class<?>> load) {
        String internal = (PublicFaces.ROOT + r.type()).replace('.', '/');
        if (r.member() == null) {
            for (String s : refs.strings()) if (names(s, internal)) return true;
            return false;
        }
        Class<?> owner = load.apply(internal);
        for (ClassRefs.Member m : refs.members()) {
            if (!m.name().equals(r.member())) continue;
            if (m.owner().equals(internal)) return true;
            Class<?> c = load.apply(m.owner());
            if (owner != null && c != null && owner.isAssignableFrom(c)) return true;
        }
        return false;
    }

    /**
     * {@code s}（型の参照・記述子 {@code (Lio/…/Node;)V}・総称の署名）が内部名 {@code internal} を名指すか。{@code Node} が
     * {@code NodeList} に当たらないよう後ろの境だけを見る（内部名は {@code io/github/…} で始まるので前は記述子の {@code L} などでよい）。
     */
    static boolean names(String s, String internal) {
        for (int i = s.indexOf(internal); i >= 0; i = s.indexOf(internal, i + 1)) {
            int end = i + internal.length();
            if (end == s.length() || !Character.isJavaIdentifierPart(s.charAt(end)) || s.charAt(end) == '$') return true;
        }
        return false;
    }

    private static Class<?> loadable(String internalName) {
        try {
            return Class.forName(internalName.replace('/', '.'), false, PublicApiMigrationTest.class.getClassLoader());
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

    /** 試験の出力のクラスファイルを、最上位の型の単純名ごとに（入れ子 {@code X$Y.class} は {@code X} へ）。 */
    static Map<String, List<Path>> testClassesBySimpleName() throws IOException, URISyntaxException {
        Path root = Path.of(PublicApiMigrationTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Map<String, List<Path>> out = new TreeMap<>();
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                String n = p.getFileName().toString();
                n = n.substring(0, n.length() - ".class".length());
                int dollar = n.indexOf('$');
                out.computeIfAbsent(dollar < 0 ? n : n.substring(0, dollar), k -> new ArrayList<>()).add(p);
            });
        }
        return out;
    }

    @Test
    void faceDependenciesPointOneWay() throws Exception {
        Map<String, Row> rows = rows();
        List<String> bad = new ArrayList<>();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            bad.addAll(directionViolations(c, t -> faceOf(t, rows), (t, member) -> {
                Row r = rows.get(PublicFaces.key(t) + "#" + member);
                return r == null ? faceOf(t, rows) : r.face();
            }));
        }
        assertEquals(List.of(), bad, "公開の面の依存の向き（PUBLIC_API_DESIGN の M6f-1 の表。PublicFaces#ALLOWED）");
    }

    /**
     * 1 つの型の署名が面の向きを破る所。{@code typeFace} は型の面、{@code memberFace} はメンバーの面（台帳の {@code 型#メンバー} の行。
     * 無ければ型の面）。公開のパッケージの外の型は {@link PublicApiLeakTest} が見るので、ここでは数えない。
     */
    static List<String> directionViolations(Class<?> c, Function<Class<?>, String> typeFace, BiFunction<Class<?>, String, String> memberFace) {
        List<String> out = new ArrayList<>();
        if (typeFace.apply(c) == null) return List.of("面の無い型（台帳に行が無い）: " + PublicFaces.key(c));
        for (var part : PublicFaces.signatureParts(c).entrySet()) {
            String from = part.getKey().isEmpty() ? typeFace.apply(c) : memberFace.apply(c, part.getKey());
            Set<String> allowed = PublicFaces.ALLOWED.getOrDefault(from, Set.of());
            for (Class<?> ref : part.getValue()) {
                if (!PublicFaces.isPublic(ref.getName()) || ref == c || ref.getName().startsWith(c.getName() + "$")) continue;
                String to = typeFace.apply(ref);
                if (to != null && !to.equals(from) && !allowed.contains(to)) {
                    out.add(PublicFaces.key(c) + (part.getKey().isEmpty() ? "" : "#" + part.getKey()) + "（" + from + "）→ "
                            + PublicFaces.key(ref) + "（" + to + "）");
                }
            }
        }
        return out;
    }

    // ---- 検査そのものの検査 ----

    public interface FixtureWeb {}

    public interface FixtureHost {}

    public interface FixtureUi {
        FixtureWeb ok();

        java.util.List<FixtureHost> wrongWay();
    }

    public interface FixtureWebSeesUi extends FixtureUi {}

    @Test
    void directionCheckCatchesReturnGenericAndSupertype() {
        Map<Class<?>, String> face = Map.of(FixtureWeb.class, "web", FixtureHost.class, "host", FixtureUi.class, "ui", FixtureWebSeesUi.class, "web");
        Function<Class<?>, String> tf = face::get;
        List<String> ui = directionViolations(FixtureUi.class, tf, (t, m) -> tf.apply(t));
        assertEquals(1, ui.size(), ui.toString());
        assertTrue(ui.get(0).contains("#wrongWay（ui）→") && ui.get(0).contains("FixtureHost（host）"), ui.toString());
        List<String> web = directionViolations(FixtureWebSeesUi.class, tf, (t, m) -> tf.apply(t));
        assertEquals(1, web.size(), "web が上位の型で ui を見る: " + web);
        // メンバーの行で面を替えれば、そのメンバーの依存はその面で見る（host は web を見てよい）
        assertEquals(List.of(), directionViolations(FixtureUi.class, tf, (t, m) -> m.equals("wrongWay") ? "host" : tf.apply(t)));
    }

    @Test
    void internalMarkFindsTypesAndMembersPastAnnotations() {
        String src = """
                public interface Doc {
                    /** @ApiStatus.Internal in a comment is not a mark */
                    @ApiStatus.Internal
                    interface Hook { void run(); }
                    @ApiStatus.Internal
                    @Nullable
                    java.util.List<String> rules(String owner);
                    @ApiStatus.Internal static void wire(Hook h) {}
                }""";
        assertEquals(List.of("api.x.Doc$Hook", "api.x.Doc#rules", "api.x.Doc#wire"), internalMarked("io/github/bulixengine/api/x/Doc.java", src));
        assertEquals(List.of("api.x.Doc"), internalMarked("io/github/bulixengine/api/x/Doc.java", "@ApiStatus.Internal\npublic record Doc(int a) {}"));
    }

    @Test
    void usageCheckNeedsARealReference() {
        Row type = new Row("api.dom.Node", "web", "M6f-3A", "x", "T");
        assertTrue(names("(Lio/github/bulixengine/api/dom/Node;)V", "io/github/bulixengine/api/dom/Node"));
        assertTrue(!names("Lio/github/bulixengine/api/dom/NodeList;", "io/github/bulixengine/api/dom/Node"), "前方の一致は数えない");
        assertTrue(names("io/github/bulixengine/api/dom/Node$Inner", "io/github/bulixengine/api/dom/Node"), "入れ子の参照は外側の利用");
        ClassRefs.Refs none = new ClassRefs.Refs(Set.of(), Set.of(), Set.of("io/github/bulixengine/api/dom/NodeList"));
        assertTrue(!uses(none, type, n -> null));
        Row member = new Row("api.dom.Element#play", "web", "M6f-3A", "x", "T");
        ClassRefs.Refs other = new ClassRefs.Refs(Set.of(new ClassRefs.Member("io/github/bulixengine/api/dom/Element", "pause", "()V", false)),
                Set.of(), Set.of("io/github/bulixengine/api/dom/Element"));
        assertTrue(!uses(other, member, PublicApiMigrationTest::loadable), "型を使っても、そのメンバーを呼ばなければ数えない");
        ClassRefs.Refs calls = new ClassRefs.Refs(Set.of(new ClassRefs.Member("io/github/bulixengine/api/dom/Element", "play", "()V", false)),
                Set.of(), Set.of());
        assertTrue(uses(calls, member, PublicApiMigrationTest::loadable));
    }
}
