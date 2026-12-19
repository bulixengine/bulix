package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.ClassRefs;
import io.github.bulixengine.core.EngineNameRatchetTest;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.media.UnsupportedVideoException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 公開 API が内部の型を外へ出さない番人（計画書 PUBLIC_API_DESIGN の M6f-1）。{@link CoreApiBoundaryTest} はソースの字句だけを見るので、
 * ここでは 2 つの道で見る。
 *
 * <ol>
 *   <li><b>署名</b>（反射）: 公開・protected の型の上位の型・型の引数の境界と、メンバーの戻り値・引数・総称の引数・throws・欄の型が、
 *       JDK か公開のパッケージ（{@link PublicFaces#PACKAGES}）の型だけを名指す。第三者のライブラリの型も出さない。</li>
 *   <li><b>クラスファイル</b>: 公開のパッケージのクラス（生成物を含む）の定数プール（型の参照・記述子・総称の署名・文字列）が
 *       {@code core}・{@code common}・{@code internal} と MOD を名指さない。JPMS の明示のモジュールは内部の参照が 0 になる M6f-7 で入れる
 *       （それまでは {@code Automatic-Module-Name} で、クラスパスの利用者はこの検査が守る）。</li>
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
            "io/github/bulixengine/core/", "io/github/bulixengine/common/", "io/github/bulixengine/internal/",
            "io.github.bulixengine.core.", "io.github.bulixengine.common.", "io.github.bulixengine.internal.",
            EngineNameRatchetTest.MOD_NAMESPACE, EngineNameRatchetTest.MOD_NAMESPACE.replace('.', '/'));

    static List<String> bytecodeLeaks(ClassRefs.Refs refs) {
        List<String> out = new ArrayList<>();
        for (String s : refs.strings()) {
            for (String f : FORBIDDEN) {
                if (s.contains(f)) {
                    out.add(s.length() > 160 ? s.substring(0, 160) + "…" : s);
                    break;
                }
            }
        }
        return out;
    }

    @Test
    void compiledPublicClassesReferenceNoInternalPackage() throws IOException {
        List<String> bad = new ArrayList<>();
        int files = 0;
        for (String p : PublicFaces.PACKAGES) {
            Map<String, ClassRefs.Refs> scanned = ClassRefs.scan(ClassRefs.mainClasses(), (PublicFaces.ROOT + p).replace('.', '/'));
            for (var e : scanned.entrySet()) {
                files++;
                for (String leak : bytecodeLeaks(e.getValue())) bad.add(e.getKey() + " → " + leak);
            }
        }
        assertTrue(files > 80, "公開のソースのファイルが少なすぎる（場所の誤り）: " + files);
        assertEquals(List.of(), bad, "公開のパッケージのクラスファイルが内部のパッケージを参照する（起動用の橋 ServiceLoader で結ぶ）");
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
        public void open() throws UnsupportedVideoException {}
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
        static String name() { return "io.github.bulixengine.core.kernel.Clock"; }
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
}
