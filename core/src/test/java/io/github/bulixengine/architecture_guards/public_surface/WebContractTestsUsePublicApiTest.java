package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * BX-361B の完了条件「DOM の動作の契約は公開 API だけで実行する」の番人。契約の試験のクラスファイル（入れ子・ラムダを含む）の定数プールが
 * 名指すエンジンの型は、全て公開の面（{@link PublicFaces#PACKAGES}）にあること。内部の型（{@code core}）を直に使った結果を
 * 公開の動作の証拠にしない（内部の型を使う {@code WptDomBehaviorTest} は JUnit への移植で、ここに入れない）。
 */
class WebContractTestsUsePublicApiTest {

    /** 公開 API だけで DOM の動作を固定する試験（計画書 §2.5 の BX-361B の表）。 */
    static final List<String> CONTRACT_TESTS = List.of(
            "DomTreeContractTest", "EventContractTest", "TaskOrderContractTest", "CssomContractTest", "DomValueContractTest",
            "ScriptHostContractTest", // BX-361C: 文書の <script> の口
            "GlobalAttributesContractTest", "GlobalAttributeBehaviorTest", // BX-361D: グローバル属性・動的なシート・ツールチップ
            "DragAndDropContractTest", // BX-361F: ビュー内のドラッグ＆ドロップ
            "CanvasContractTest", // BX-366B: 標準の <canvas> と 2D の文脈
            "VideoAudioContractTest"); // BX-366C: 標準の <video> の再生と音の出口

    private static final Pattern ENGINE_TYPE = Pattern.compile("io/github/bulixengine/[\\w/$]+");

    @Test
    void contractTestsNameOnlyPublicTypes() throws Exception {
        Map<String, List<Path>> tests = PublicApiMigrationTest.testClassesBySimpleName();
        List<String> bad = new ArrayList<>();
        for (String name : CONTRACT_TESTS) {
            List<Path> files = tests.get(name);
            assertTrue(files != null && !files.isEmpty(), "試験のクラスが無い: " + name);
            TreeSet<String> internal = new TreeSet<>();
            for (Path f : files) internal.addAll(throughTools(internalNames(f), tests));
            internal.forEach(t -> bad.add(name + " → " + t));
        }
        assertEquals(List.of(), bad, "契約の試験が内部の型を名指す（公開の面の口で書く）");
    }

    private static final String TOOLS = PublicFaces.ROOT + "test_support.";

    /** 試験の道具（{@code test_support}）を名指すのは、その道具も公開の面だけを名指すときに限る。道具の名前を、道具が名指す内部の型に替える。 */
    private static List<String> throughTools(List<String> names, Map<String, List<Path>> tests) throws IOException {
        List<String> out = new ArrayList<>();
        for (String n : names) {
            List<Path> tool = n.startsWith(TOOLS) ? tests.get(n.substring(n.lastIndexOf('.') + 1).replaceAll("\\$.*", "")) : null;
            if (tool == null) out.add(n);
            else for (Path f : tool) out.addAll(internalNames(f));
        }
        return out;
    }

    /** クラスファイルの定数プール（型・欄とメソッドの持ち主・記述子と総称の署名）が名指すエンジンの型のうち、公開の面にないもの。 */
    static List<String> internalNames(Path classFile) throws IOException {
        ClassRefs.Refs refs;
        try (InputStream in = Files.newInputStream(classFile)) {
            refs = ClassRefs.read(in);
        }
        String self = classFile.getFileName().toString().replaceAll("\\$.*|\\.class$", "");
        List<String> out = new ArrayList<>();
        List<String> names = new ArrayList<>(refs.classes());
        refs.members().forEach(m -> names.add(m.owner()));
        names.addAll(refs.strings());
        for (String s : names) {
            Matcher m = ENGINE_TYPE.matcher(s);
            while (m.find()) {
                String type = m.group();
                String dotted = type.replace('/', '.');
                if (PublicFaces.isPublic(dotted)) continue;
                if (dotted.substring(dotted.lastIndexOf('.') + 1).replaceAll("\\$.*", "").equals(self)) continue; // 試験そのもの
                out.add(dotted);
            }
        }
        return out;
    }

    /** 番人そのもの: 内部の型を名指す試験（WptDomBehaviorTest は {@code core.l2_document.dom.node_tree.HtmlNode} を使う）を見分ける。 */
    @Test
    void theGuardSeesInternalTypes() throws Exception {
        List<Path> files = PublicApiMigrationTest.testClassesBySimpleName().get("WptDomBehaviorTest");
        List<String> found = new ArrayList<>();
        for (Path f : files) found.addAll(internalNames(f));
        assertTrue(found.stream().anyMatch(t -> t.startsWith("io.github.bulixengine.core.l2_document.dom.node_tree.")), found.toString());
    }
}
