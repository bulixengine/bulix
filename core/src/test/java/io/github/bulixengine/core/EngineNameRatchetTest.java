package io.github.bulixengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * エンジンの旧名（EnderFrameLib のパッケージ・{@code EnderEngine}・{@code enderframe.*} の起動引数・資源と道の名前）が
 * エンジンのモジュールに戻らないことを守る番人（計画書 M6a-4。名前は記録 09 の「M6a の名前」）。
 *
 * <p>見る範囲は {@code :core}・{@code :core-gl}・{@code :core-lwjgl}・{@code :core-vulkan}・{@code :core-desktop} の
 * 全てのソースセットの文字のファイルとファイルの道（{@code META-INF/services} の名前を含む）。MOD（別のリポジトリ）は名前と
 * パッケージ {@code com.nishiyu.enderframelib} を EnderFrameLib のまま持つ（M6a-4）。リポジトリの道
 * {@code nishiyu24/EnderFrameLib}（POM の scm）は alpha で新しい場所に替えるまで数えない。</p>
 */
public class EngineNameRatchetTest {

    /** MOD のパッケージの接頭辞。エンジンはこれを参照しない（{@code ModuleDependencyGuardTest}・{@code CoreApiBoundaryTest} が使う）。 */
    public static final String MOD_NAMESPACE = "com.nishiyu.enderframelib.";

    static final List<String> MODULES = List.of("core", "core-gl", "core-lwjgl", "core-vulkan", "core-desktop");

    /**
     * 旧名。{@code RenderFrame} などの語の中の {@code enderFrame} は拾わない（起動引数の {@code -Denderframe.*} は拾う）。MOD の名前空間 {@code enderframe_ui}・
     * {@code enderframelib:} はエンジンに持ち込まない名前として {@code ModuleDependencyGuardTest#HOST_NAME} が見るので、ここでは数えない。
     */
    static final Pattern OLD_NAME = Pattern.compile(
            "com[./\\\\]+nishiyu[./\\\\]+enderframelib|EnderEngine|(?:(?<![A-Za-z])|(?<=-D))(?i:enderframe)(?!_ui|lib:)");

    /** POM の scm に残る分割前のリポジトリの道（候補の POM を変えないため。alpha で {@code bulixengine/bulix} に替えたら、この例外も消す）。 */
    static final Pattern REPOSITORY_URL = Pattern.compile("nishiyu24/EnderFrameLib");

    /** 文字として読むファイルの拡張子。 */
    static final Set<String> TEXT = Set.of("java", "gradle", "properties", "txt", "css", "html", "htm", "xhtml", "xht", "md",
            "js", "json", "sh", "ps1", "xml", "tsv", "svg", "glsl", "vert", "frag", "comp", "py");

    /**
     * 数えない木（理由つき）。描画の正解として固定した文書の本文は、架空の頁の文字として旧名を含んでよい
     * （文字を変えると行分割と画素のゴールデンが変わる。エンジンの名前ではない）。
     */
    static final Map<String, String> EXEMPT_TREES = Map.of(
            "core/src/testFixtures/resources/documents/", "試験の文書の本文（架空の頁の題名・ブランド名。描画のゴールデンが読む）",
            "core/src/test/resources/golden/", "人が確かめた描画のゴールデン（上の文書の本文を写す）",
            "core/demo/resources/", "見本の頁の本文（画素の基準が読む）",
            "core/src/test/resources/wpt/", "WPT の写しと結果の一覧（外の文書）");

    /** 旧名を名指しして番をするファイル（理由つき）。ここに載せた行が旧名を含まなくなったら外す。 */
    static final Map<String, String> ALLOWED_FILES = Map.of(
            "core/src/test/java/io/github/bulixengine/core/EngineNameRatchetTest.java", "この番人（旧名の形を持つ）",
            "core/src/test/java/io/github/bulixengine/core/RemovedTypesGuardTest.java", "消した旧型の名前（EnderFrameStandalone ほか）を戻さない番人",
            "core/src/test/java/io/github/bulixengine/core/StaticStateRatchetTest.java", "M6a-3 で MOD へ移した設定の型の名前（経緯の注釈）");

    @Test
    void engineSourcesCarryNoOldName() throws IOException {
        Path root = repoRoot();
        Map<String, List<String>> hits = scan(root);
        List<String> bad = new ArrayList<>();
        hits.forEach((file, lines) -> {
            if (!ALLOWED_FILES.containsKey(file)) bad.add(file + "\n      " + String.join("\n      ", lines));
        });
        assertTrue(bad.isEmpty(), "エンジンのモジュールに旧名が残っている（計画書 M6a-4。名前は Bulix・io.github.bulixengine・bulix.*）:\n  "
                + String.join("\n  ", bad));
        Set<String> stale = new TreeSet<>(ALLOWED_FILES.keySet());
        stale.removeAll(hits.keySet());
        assertEquals(Set.of(), stale, "旧名を含まなくなったファイルを ALLOWED_FILES から外す");
    }

    @Test
    void publishedCoordinatesUseTheNewName() throws IOException {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(repoRoot().resolve("gradle.properties"), StandardCharsets.UTF_8)) {
            p.load(in);
        }
        assertEquals("io.github.bulixengine", p.getProperty("engine_group_id"), "groupId");
        assertEquals("bulix", p.getProperty("engine_artifact_prefix"), "成果物の名前は bulix-{core,gl,lwjgl,vulkan,desktop}");
        for (String m : MODULES) {
            String gradle = Files.readString(repoRoot().resolve(m).resolve("build.gradle"), StandardCharsets.UTF_8);
            String suffix = m.equals("core") ? "core" : m.substring("core-".length());
            assertTrue(gradle.contains("archivesName = engine_artifact_prefix + '-" + suffix + "'"), m + " の成果物は bulix-" + suffix);
            assertTrue(gradle.contains("ext.jpmsName = 'io.github.bulixengine." + suffix + "'"), m + " の JPMS の名前は io.github.bulixengine." + suffix);
        }
    }

    @Test
    void patternCatchesEachOldFormAndSparesTheNewOnes() {
        for (String s : List.of("import com.nishiyu.enderframelib.core.dom.Node;", "core/src/main/java/com/nishiyu/enderframelib/api",
                "com\\.nishiyu\\.enderframelib\\.core", "EnderEngine.html(x)", "-Denderframe.threads=1", "\"enderframe-worker-\"",
                "~/.cache/enderframe", "# EnderFrameLib UiBaseline 2", "META-INF/services/com.nishiyu.enderframelib.api.EnginePlatform")) {
            assertTrue(OLD_NAME.matcher(s).find(), "拾う: " + s);
        }
        for (String s : List.of("RenderFrame.at(t)", "v.renderFrame()", "import io.github.bulixengine.host.BulixEngine;", "-Dbulix.threads=1",
                "/data/x/enderframe_ui/", "\"enderframelib:dark.css\"", "https://github.com/" + "nishiyu24/EnderFrameLib")) {
            String stripped = REPOSITORY_URL.matcher(s).replaceAll("");
            assertFalse(OLD_NAME.matcher(stripped).find(), "拾わない: " + s);
        }
    }

    /** 旧名を含むファイル（リポジトリからの相対パス）と、その行（道に含む場合は {@code <path>}）。 */
    static Map<String, List<String>> scan(Path root) throws IOException {
        Map<String, List<String>> hits = new TreeMap<>();
        for (String module : MODULES) {
            Path dir = root.resolve(module);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.walk(dir)) {
                for (Path f : s.filter(Files::isRegularFile).toList()) {
                    String rel = root.relativize(f).toString().replace('\\', '/');
                    if (skipped(rel)) continue;
                    List<String> lines = new ArrayList<>();
                    if (OLD_NAME.matcher(rel).find()) lines.add("<path>");
                    if (TEXT.contains(extension(rel))) {
                        int n = 0;
                        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                            n++;
                            if (OLD_NAME.matcher(REPOSITORY_URL.matcher(line).replaceAll("")).find()) {
                                lines.add(n + ": " + (line.length() > 160 ? line.substring(0, 160) + "…" : line.strip()));
                            }
                        }
                    }
                    if (!lines.isEmpty()) hits.put(rel, lines);
                }
            }
        }
        return hits;
    }

    private static boolean skipped(String rel) {
        for (String part : rel.split("/")) {
            if (part.equals("build") || part.equals(".gradle") || part.equals("out") || part.equals("bin") || part.equals("run")) return true;
        }
        for (String tree : EXEMPT_TREES.keySet()) if (rel.startsWith(tree)) return true;
        return false;
    }

    private static String extension(String rel) {
        int slash = rel.lastIndexOf('/');
        int dot = rel.lastIndexOf('.');
        return dot > slash ? rel.substring(dot + 1) : "";
    }

    static Path repoRoot() {
        return Files.isDirectory(Path.of("core")) ? Path.of("").toAbsolutePath() : Path.of("..").toAbsolutePath().normalize();
    }
}
