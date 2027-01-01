package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.code_shape.EngineNameRatchetTest;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 公開 API が内部の型を外へ出さない番人（計画書 §2.5 の BX-359）。{@link CoreApiBoundaryTest} はソースの字句だけを見るので、
 * ここでは 2 つの道で見る。
 *
 * <ol>
 *   <li><b>署名</b>（反射）: 公開・protected の型の上位の型・型の引数の境界と、メンバーの戻り値・引数・総称の引数・throws・欄の型が、
 *       JDK か公開のパッケージ（{@link PublicFaces#PACKAGES}）の型だけを名指す。第三者のライブラリの型も出さない。</li>
 *   <li><b>クラスファイル</b>: 公開のパッケージのクラス（生成物を含む）の定数プール（型の参照・記述子・総称の署名・文字列）が
 *       {@code core}・{@code api_bridge} と MOD を名指さない。例外は起動用の橋（{@code api_bridge} の 2 型）を本体で使う
 *       呼ぶ側と型の組 {@link #BRIDGE_REFERENCES} だけ。モジュールパスでは明示のモジュール（BX-367D）が export しないパッケージを
 *       コンパイルで拒み、クラスパスの利用者はこの検査が守る。</li>
 * </ol>
 */
class PublicApiLeakTest {

    /** 公開の型の署名に出る、JDK でも公開のパッケージでもない型。 */
    static List<String> signatureLeaks(Class<?> c) {
        List<String> out = new ArrayList<>();
        for (var part : PublicFaces.signatureParts(c).entrySet()) {
            for (Class<?> ref : part.getValue()) {
                String n = ref.getName();
                if (PublicFaces.isPlatformJdk(n) || PublicFaces.isPublic(n)) continue;
                out.add(PublicFaces.key(c) + (part.getKey().isEmpty() ? "（型の宣言）" : "#" + part.getKey()) + " → " + n);
            }
        }
        return out;
    }

    @Test
    void signaturesNameNoInternalType() throws Exception {
        List<String> bad = new ArrayList<>();
        int types = 0;
        for (Class<?> c : ApiSignatureTest.exposedTypes().values()) {
            types++;
            bad.addAll(signatureLeaks(c));
        }
        assertTrue(types > 150, "公開の型が少なすぎる: " + types);
        assertEquals(List.of(), bad, "公開 API の署名に内部の型が出た（公開の面に値型・インターフェースを置き、実装から結ぶ）");
    }

    /** クラスファイルの定数が名指してはいけない接頭辞（内部名と、{@code Class.forName} などの点の名前の両方）。 */
    static final List<String> FORBIDDEN = List.of(
            "io/github/bulixengine/core/", "io/github/bulixengine/common/", "io/github/bulixengine/api_bridge/",
            "io.github.bulixengine.core.", "io.github.bulixengine.common.", "io.github.bulixengine.api_bridge.",
            EngineNameRatchetTest.MOD_NAMESPACE, EngineNameRatchetTest.MOD_NAMESPACE.replace('.', '/'));

    /**
     * 公開の型の本体が参照してよい起動用の橋（BX-367D）。鍵は呼ぶ側のソース（{@code api/View.java}。入れ子とラムダの持ち主を含む）、値は
     * 名指してよい型（{@code ROOT} を除いた内部名の点の形。入れ子は 1 つずつ書き、パッケージ全体を許さない）。橋はモジュールが export しない
     * パッケージ {@code api_bridge} にあり、署名には出せない（{@link #signaturesNameNoInternalType}）。名前の文字列で引く参照は許さない。
     */
    static final Map<String, Set<String>> BRIDGE_REFERENCES = Map.of(
            "api/BulixEngine.java", Set.of("api_bridge.EnginePlatform", "api_bridge.EngineInstance", "api_bridge.EngineSpec"),
            "api/View.java", Set.of("api_bridge.EnginePlatform", "api_bridge.EngineInstance", "api_bridge.ViewSpec"),
            "api/DocumentTransform.java", Set.of("api_bridge.EnginePlatform"),
            "api/HttpFetcher.java", Set.of("api_bridge.EnginePlatform"),
            "api/OfficialDecoders.java", Set.of("api_bridge.EnginePlatform"),
            "api/OfficialExtensions.java", Set.of("api_bridge.EnginePlatform"),
            "api/devtools/Inspector.java", Set.of("api_bridge.InspectableView"));

    private static final java.util.regex.Pattern INTERNAL_TYPE = java.util.regex.Pattern.compile("io/github/bulixengine/api_bridge/[\\w/$]+");

    /** {@code source}（{@code api/View.java}）のクラスファイルの定数のうち、公開の型が名指してはいけないもの。 */
    static List<String> bytecodeLeaks(String source, ClassRefs.Refs refs) {
        Set<String> allowed = BRIDGE_REFERENCES.getOrDefault(source, Set.of());
        List<String> out = new ArrayList<>();
        for (String s : refs.strings()) {
            if (!forbidden(s, allowed)) continue;
            out.add(s.length() > 160 ? s.substring(0, 160) + "…" : s);
        }
        return out;
    }

    static List<String> bytecodeLeaks(ClassRefs.Refs refs) {
        return bytecodeLeaks("", refs);
    }

    private static boolean forbidden(String s, Set<String> allowedBridges) {
        for (String f : FORBIDDEN) {
            if (!s.contains(f)) continue;
            if (!f.equals("io/github/bulixengine/api_bridge/")) return true;
            // 内部名の橋の参照は、呼ぶ側に許した型だけ（記述子・総称の署名の中の全ての出現を見る）
            java.util.regex.Matcher m = INTERNAL_TYPE.matcher(s);
            while (m.find()) {
                String type = m.group().substring(PublicFaces.ROOT.length()).replace('/', '.');
                if (!allowedBridges.contains(type)) return true;
            }
        }
        return false;
    }

    @Test
    void compiledPublicClassesReferenceNoInternalPackage() throws IOException {
        List<String> bad = new ArrayList<>();
        Map<String, Set<String>> bridgesSeen = new java.util.TreeMap<>();
        int files = 0;
        for (String p : PublicFaces.PACKAGES) {
            Map<String, ClassRefs.Refs> scanned = ClassRefs.scan(ClassRefs.mainClasses(), (PublicFaces.ROOT + p).replace('.', '/'));
            for (var e : scanned.entrySet()) {
                files++;
                for (String leak : bytecodeLeaks(e.getKey(), e.getValue())) bad.add(e.getKey() + " → " + leak);
                for (String s : e.getValue().strings()) {
                    java.util.regex.Matcher m = INTERNAL_TYPE.matcher(s);
                    while (m.find()) {
                        bridgesSeen.computeIfAbsent(e.getKey(), k -> new java.util.TreeSet<>())
                                .add(m.group().substring(PublicFaces.ROOT.length()).replace('/', '.'));
                    }
                }
            }
        }
        assertTrue(files > 80, "公開のソースのファイルが少なすぎる（場所の誤り）: " + files);
        assertEquals(List.of(), bad, "公開のパッケージのクラスファイルが内部のパッケージを参照する（起動用の橋 ServiceLoader で結ぶ）");
        // 許した組は全て実際に使う（使わなくなった組を残して、後から別の参照を黙って通さない）
        Map<String, Set<String>> declared = new java.util.TreeMap<>();
        BRIDGE_REFERENCES.forEach((k, v) -> declared.put(k, new java.util.TreeSet<>(v)));
        assertEquals(declared, bridgesSeen, "BRIDGE_REFERENCES と実際の橋の参照");
    }

    // ---- 検査そのものの検査: わざと内部の型を混ぜた見本が落ちる ----

    public static class LeakReturn {
        public Clock clock() { return null; }
    }

    public static class LeakGeneric {
        public List<? extends Clock> clocks() { return List.of(); }
    }

    public abstract static class LeakSupertype implements Clock {}

    public static class LeakBound<T extends Clock> {}

    public static class LeakMethodBound {
        public <T extends Map<String, Clock>> void take(T t) {}
    }

    public static class LeakField {
        public Clock clock;
    }

    public static class LeakThrows {
        public void open() throws MediaFormatException {}
    }

    public static class LeakArray {
        public void take(Clock[]... clocks) {}
    }

    public static class Clean {
        public <T extends Comparable<T>> List<Map<String, T>> fine(Set<? super T> in, int[] n) throws IOException { return null; }

        int hidden(Clock packagePrivateIsNotApi) { return 0; }
    }

    @Test
    void signatureCheckCatchesEachPosition() {
        for (Class<?> c : List.of(LeakReturn.class, LeakGeneric.class, LeakSupertype.class, LeakBound.class, LeakMethodBound.class,
                LeakField.class, LeakThrows.class, LeakArray.class)) {
            List<String> leaks = signatureLeaks(c);
            assertEquals(1, leaks.size(), c.getSimpleName() + ": " + leaks);
            assertTrue(leaks.get(0).contains("io.github.bulixengine.core."), leaks.toString());
        }
        assertEquals(List.of(), signatureLeaks(Clean.class), "JDK と公開の型、package-private のメンバーは数えない");
    }

    static final class BodyLeak {
        static long now() { return Clock.SYSTEM.nanos(); }
    }

    static final class ReflectiveLeak {
        static String name() { return "io.github.bulixengine.core.l1_base.primitives.Clock"; }
    }

    static final class BodyClean {
        static long now() { return System.identityHashCode(new Object()); }
    }

    private static ClassRefs.Refs compiled(Class<?> c) throws IOException {
        String file = c.getName().substring(c.getName().lastIndexOf('.') + 1) + ".class";
        try (InputStream in = c.getResourceAsStream(file)) {
            assertTrue(in != null, "クラスファイルが無い: " + file);
            return ClassRefs.read(in);
        }
    }

    @Test
    void bytecodeCheckCatchesBodyAndReflectiveReferences() throws IOException {
        assertTrue(!bytecodeLeaks(compiled(BodyLeak.class)).isEmpty(), "本体だけで内部の型を使う");
        assertTrue(!bytecodeLeaks(compiled(ReflectiveLeak.class)).isEmpty(), "文字列の名前で内部の型を引く");
        assertEquals(List.of(), bytecodeLeaks(compiled(BodyClean.class)));
    }

    static final class BridgeUse {
        static Object spec(io.github.bulixengine.api_bridge.EnginePlatform p) { return (io.github.bulixengine.api_bridge.ViewSpec) null; }
    }

    static final class BridgeByName {
        static String name() { return "io.github.bulixengine.api_bridge.EnginePlatform"; }
    }

    @Test
    void bridgeReferencesArePairsOfCallerAndTypeNotAPackage() throws IOException {
        ClassRefs.Refs use = compiled(BridgeUse.class);
        assertEquals(List.of(), bytecodeLeaks("api/View.java", use), "View は橋と ViewSpec を使ってよい");
        assertTrue(!bytecodeLeaks("api/DocumentTransform.java", use).isEmpty(), "DocumentTransform には ViewSpec を許していない");
        assertTrue(!bytecodeLeaks("api/devtools/Inspector.java", use).isEmpty(), "Inspector には EnginePlatform を許していない");
        assertTrue(!bytecodeLeaks("api/dom/Element.java", use).isEmpty(), "表に無い呼ぶ側");
        assertTrue(!bytecodeLeaks("api/View.java", compiled(BridgeByName.class)).isEmpty(), "名前の文字列で橋を引かない");
    }
}
