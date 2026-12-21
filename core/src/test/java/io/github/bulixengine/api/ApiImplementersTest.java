package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * 公開の型を「エンジンの外が実装する口」と「エンジンだけが実装する口」に分ける番人（PUBLIC_API_DESIGN の M6f-7H-3）。
 *
 * <p>実装・継承できる公開の型（sealed でないインターフェース、final でも sealed でもなく公開のコンストラクタを持つクラス）は、台帳
 * {@code api-implementers.txt} に実装する者（利用者・装置）と理由を書くか、{@code @ApiStatus.NonExtendable} を付けるかのどちらか一方に
 * する。台帳の型へ抽象メソッドを足す・戻り値を変えるのは外の実装を壊すので、署名の表（{@link ApiSignatureTest}）の型の行にも区分を出す。</p>
 *
 * <p>あわせて、安定度（{@code inspect}・{@code testing} は試験中）・初出の版（公開した版の範囲）・配列を持つ record の比べ方の説明を検査する。</p>
 */
class ApiImplementersTest {

    static final Path LEDGER = Path.of("core/src/test/resources/api-implementers.txt");
    /** 実装する者の欄に書ける値。装置は {@code platform} の契約（窓・GPU・動画・OS 呼び出し）の実装者。 */
    static final Set<String> ROLES = Set.of("利用者", "装置");
    /** 試験中の面（PUBLIC_API_DESIGN の M6f-1 の表）。最上位の型は全て {@code @ApiStatus.Experimental}、ほかの面には付けない。 */
    static final Set<String> EXPERIMENTAL_FACES = Set.of("inspect", "testing");
    /** 最初に配布する版。{@code @ApiStatus.AvailableSince} はこの版から今の版までに収める。 */
    static final String FIRST_RELEASE = "2.0";

    /** 台帳の行（鍵は完全名）: {実装する者, 理由}。 */
    static Map<String, String[]> ledger() throws IOException {
        Map<String, String[]> rows = new TreeMap<>();
        for (String line : Files.readAllLines(LEDGER, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cols = line.split("\\|", -1);
            if (cols.length != 3) throw new IllegalStateException("台帳の行は 3 欄: " + line);
            String key = PublicFaces.ROOT + cols[0].strip();
            if (rows.put(key, new String[] {cols[1].strip(), cols[2].strip()}) != null) throw new IllegalStateException("台帳の行が重複: " + line);
        }
        return rows;
    }

    /** エンジンの外が実装・継承できる形か（sealed・final・record・enum・注釈型・公開のコンストラクタの無いクラスは違う）。 */
    static boolean extendable(Class<?> c) {
        if (c.isAnnotation() || c.isEnum() || c.isRecord() || c.isSealed() || Modifier.isFinal(c.getModifiers())) return false;
        if (c.isInterface()) return true;
        for (Constructor<?> k : c.getDeclaredConstructors()) {
            if (Modifier.isPublic(k.getModifiers()) || Modifier.isProtected(k.getModifiers())) return true;
        }
        return false;
    }

    /** 署名の表の型の行に添える区分（実装できない型は空）。 */
    static String implementerTag(Class<?> c, Map<String, String[]> ledger, Map<String, ApiMarks.Marks> marks) {
        if (!extendable(c)) return "";
        String[] row = ledger.get(c.getName());
        if (row != null) return " [実装: " + row[0] + "]";
        ApiMarks.Marks m = marks.getOrDefault(c.getName(), ApiMarks.Marks.NONE);
        return m.nonExtendable() ? " [実装: エンジン]" : internal(c, marks) ? " [内部]" : " [実装: 未分類]";
    }

    /** {@code @ApiStatus.Internal} の型か、その入れ子か（公開の面に漏れた内部の口。PublicApiMigrationTest の台帳で 7H-4 に外へ移す）。 */
    static boolean internal(Class<?> c, Map<String, ApiMarks.Marks> marks) {
        for (Class<?> t = c; t != null; t = t.getEnclosingClass()) {
            if (marks.getOrDefault(t.getName(), ApiMarks.Marks.NONE).internal()) return true;
        }
        return false;
    }

    @Test
    void everyImplementableTypeIsEitherListedOrNonExtendable() throws Exception {
        Map<String, String[]> rows = ledger();
        Map<String, ApiMarks.Marks> marks = ApiMarks.all();
        List<String> bad = new ArrayList<>();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            ApiMarks.Marks m = marks.getOrDefault(c.getName(), ApiMarks.Marks.NONE);
            boolean listed = rows.containsKey(c.getName());
            if (internal(c, marks)) continue;
            if (!extendable(c)) {
                if (listed) bad.add("実装できない型が台帳にある: " + c.getName());
                if (m.nonExtendable()) bad.add("実装できない型に @ApiStatus.NonExtendable は要らない（sealed・final・record で足りる）: " + c.getName());
            } else if (listed == m.nonExtendable()) {
                bad.add((listed ? "台帳にあり @ApiStatus.NonExtendable も付いている: " : "実装する者が決まっていない（台帳に書くか @ApiStatus.NonExtendable を付ける）: ")
                        + c.getName());
            }
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void ledgerRowsNameImplementableTypesWithARoleAndAReason() throws Exception {
        Map<String, Class<?>> types = ApiSignatureTest.exposedTypes();
        List<String> bad = new ArrayList<>();
        for (var e : ledger().entrySet()) {
            String role = e.getValue()[0];
            if (!types.containsKey(e.getKey())) bad.add("公開の型に無い: " + e.getKey());
            if (!ROLES.contains(role)) bad.add("実装する者は " + ROLES + " のどれか: " + e.getKey() + " | " + role);
            if ("装置".equals(role) && !e.getKey().startsWith(PublicFaces.ROOT + "platform.")) bad.add("装置の口は platform の型だけ: " + e.getKey());
            if (e.getValue()[1].isEmpty()) bad.add("理由が無い: " + e.getKey());
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void experimentalMarksExactlyTheExperimentalFaces() throws Exception {
        Map<String, ApiMarks.Marks> marks = ApiMarks.all();
        List<String> bad = new ArrayList<>();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            if (internal(c, marks)) continue;
            ApiMarks.Marks m = marks.getOrDefault(c.getName(), ApiMarks.Marks.NONE);
            String face = c.getName().substring(PublicFaces.ROOT.length()).split("\\.")[0];
            boolean topLevel = c.getEnclosingClass() == null;
            if (EXPERIMENTAL_FACES.contains(face) && topLevel && !m.experimental()) bad.add("試験中の面の型に @ApiStatus.Experimental が無い: " + c.getName());
            if (!EXPERIMENTAL_FACES.contains(face) && m.experimental()) bad.add("安定の面に @ApiStatus.Experimental がある: " + c.getName());
            if (!topLevel && m.experimental()) bad.add("入れ子の型は外側の安定度に従う（印を重ねない）: " + c.getName());
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    @Test
    void availableSinceNamesAPublishedOrTheNextVersionOnEveryTopLevelType() throws Exception {
        Properties props = new Properties();
        try (var in = Files.newBufferedReader(Path.of("gradle.properties"), StandardCharsets.UTF_8)) {
            props.load(in);
        }
        String[] current = props.getProperty("engine_version").split("[.-]");
        String now = current[0] + "." + current[1];
        List<String> bad = new ArrayList<>();
        for (var e : ApiMarks.sinceValues().entrySet()) {
            if (compare(e.getValue(), FIRST_RELEASE) < 0 || compare(e.getValue(), now) > 0) {
                bad.add("@ApiStatus.AvailableSince(\"" + e.getValue() + "\") は " + FIRST_RELEASE + "〜" + now + " に収める: " + e.getKey());
            }
        }
        Map<String, ApiMarks.Marks> marks = ApiMarks.all();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            if (c.getEnclosingClass() != null) continue;
            ApiMarks.Marks m = marks.getOrDefault(c.getName(), ApiMarks.Marks.NONE);
            if (m.availableSince() == null && !m.internal()) bad.add("最上位の公開の型に @ApiStatus.AvailableSince が無い: " + c.getName());
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    private static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d;
        }
        return 0;
    }

    /**
     * 配列を要素に持つ公開の record。既定の {@code equals} は配列を参照の同一性で比べるので、どれも Javadoc に比べ方（写さずに持ち
     * 「参照の同一性」で比べて渡した後に書き換えない、か、写して「中身で比べる」か）を書く。足すときはここと説明を一緒に直す。
     */
    static final Set<String> ARRAY_RECORDS = Set.of("extension.EncodedImage", "extension.SurfaceImage", "host.ViewFont",
            "platform.gpu.GpuBindings", "platform.gpu.VertexLayout");

    @Test
    void recordsWithArraysDocumentThatTheyCompareByIdentity() throws Exception {
        Set<String> found = new TreeSet<>();
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            if (!c.isRecord()) continue;
            for (RecordComponent rc : c.getRecordComponents()) {
                if (rc.getType().isArray()) found.add(c.getName().substring(PublicFaces.ROOT.length()));
            }
        }
        assertEquals(new TreeSet<>(ARRAY_RECORDS), found, "配列を持つ公開の record の一覧");
        List<String> bad = new ArrayList<>();
        for (String name : found) {
            Path src = ApiSignatureTest.SOURCE_ROOT.resolve((PublicFaces.ROOT + name).replace('.', '/') + ".java");
            String text = Files.readString(src, StandardCharsets.UTF_8);
            if (!text.contains("参照の同一性") && !text.contains("中身で比べる")) bad.add("配列の比べ方の説明が無い: " + name);
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    // ---- 検査そのものの検査: ソースの印の読み取り ----

    @Test
    void marksAreReadFromTheDeclarationNotFromCommentsAndNestedNamesUseDollar() {
        Map<String, ApiMarks.Marks> m = ApiMarks.of("p", """
                /** {@code @ApiStatus.NonExtendable} in a comment is not a mark. class Fake {} */
                @ApiStatus.AvailableSince("2.0")
                @ApiStatus.NonExtendable
                public interface Outer {
                    String S = "class NotAType {}";
                    @FunctionalInterface
                    interface Callback { void run(); }
                    @ApiStatus.NonExtendable
                    @ApiStatus.AvailableSince("2.1")
                    interface Handle {
                        record Value(int a) {}
                    }
                    Class<?> K = Outer.class;
                }
                @ApiStatus.Experimental
                final class Second {}
                """);
        assertEquals(Set.of("p.Outer", "p.Outer$Callback", "p.Outer$Handle", "p.Outer$Handle$Value", "p.Second"), m.keySet());
        assertEquals(new ApiMarks.Marks(true, false, false, "2.0"), m.get("p.Outer"));
        assertEquals(ApiMarks.Marks.NONE, m.get("p.Outer$Callback"));
        assertEquals(new ApiMarks.Marks(true, false, false, "2.1"), m.get("p.Outer$Handle"));
        assertEquals(ApiMarks.Marks.NONE, m.get("p.Outer$Handle$Value"));
        assertTrue(m.get("p.Second").experimental());
        assertFalse(m.get("p.Second").nonExtendable());
    }

    public interface OpenFixture { void run(); }

    public abstract static class AbstractFixture { protected AbstractFixture() {} }

    public static class HiddenConstructorFixture { HiddenConstructorFixture() {} }

    public sealed interface SealedFixture permits SealedImpl {}

    public static final class SealedImpl implements SealedFixture {}

    @Test
    void implementableMeansAnOpenInterfaceOrAClassWithAPublicConstructor() {
        assertTrue(extendable(OpenFixture.class));
        assertTrue(extendable(AbstractFixture.class));
        assertFalse(extendable(HiddenConstructorFixture.class), "公開のコンストラクタが無ければ外から継承できない");
        assertFalse(extendable(SealedFixture.class));
        assertFalse(extendable(SealedImpl.class));
        assertFalse(extendable(Override.class), "注釈型");
        assertFalse(extendable(Thread.State.class), "列挙");
    }
}
