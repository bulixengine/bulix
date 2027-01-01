package io.github.bulixengine.architecture_guards.documents_and_delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 配布用の枝の生成（{@code scripts/release/MakeDistribution.java}。BX-251）: 小さい使い捨てのリポジトリで、許したものだけが入ること・開発の
 * ものが入らないこと・作業木と index に触れないことを見る。実物の許す一覧とワークフローは、このリポジトリのファイルと照らす。
 */
class DistributionTest {
    private static final Path SCRIPT = Path.of("scripts/release/MakeDistribution.java").toAbsolutePath();
    private static final Path LIST = Path.of("scripts/release/distribution/files.txt");
    private static final Path OVERLAY = Path.of("scripts/release/distribution/main");

    @TempDir
    Path tmp;
    private Path repo;

    record Run(int code, String out) {
    }

    private static Run run(Path dir, String... cmd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        // フックの中から試験を回しても、外のリポジトリを触らない
        pb.environment().keySet().removeIf(k -> k.startsWith("GIT_"));
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Run(p.waitFor(), out);
    }

    private String git(String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@example.invalid"));
        cmd.addAll(List.of(args));
        Run r = run(repo, cmd.toArray(String[]::new));
        assertEquals(0, r.code(), String.join(" ", args) + ": " + r.out());
        return r.out().strip();
    }

    private Run make(String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), SCRIPT.toString()));
        cmd.addAll(List.of(args));
        return run(repo, cmd.toArray(String[]::new));
    }

    private void put(String path, String text) throws IOException {
        Path f = repo.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
    }

    private String commitAll() throws IOException, InterruptedException {
        git("add", "-A");
        git("commit", "-q", "-m", "x");
        return git("rev-parse", "HEAD");
    }

    @BeforeEach
    void smallRepository() throws IOException, InterruptedException {
        repo = Files.createDirectories(tmp.resolve("repo"));
        git("init", "-q", "-b", "dev");
        for (String[] c : new String[][]{{"user.name", "t"}, {"user.email", "t@example.invalid"}, {"core.autocrlf", "false"}, {"commit.gpgsign", "false"}}) {
            git("config", c[0], c[1]);
        }
        put("scripts/release/distribution/files.txt", "# 注釈\ncore/src/main/\ncore/build.gradle\ngradle.properties\nREADME.md\ndocs/guide.html\n");
        put("scripts/release/distribution/main/.gitignore", "/build/\n");
        put("core/src/main/A.java", "class A {}\r\n");
        put("core/src/test/ATest.java", "class ATest {}\n");
        put("core/build.gradle", "// b\n");
        put("core/dev.gradle", "// d\n");
        put("gradle.properties", "a=1\nengine_version=2.0.0\n");
        put("README.md", "[p](docs/plan/P.md#x) [g](docs/guide.html) [d](docs/plan) [s](#top) [w](https://example.com/a)\n"
                + "`io.github.bulixengine:bulix-core:2.0.0`\n");
        put("docs/guide.html", "<a href=\"plan/P.md\">p</a> <a href=\"../README.md#top\">r</a> <code>src=\"model.glb\"</code>\n");
        put("docs/plan/P.md", "p\n");
    }

    @Test
    void theTreeHoldsOnlyTheListedFilesOfTheCommit() throws Exception {
        String commit = commitAll();
        put("core/src/main/Uncommitted.java", "class U {}\n");
        put("core/src/main/A.java", "class Changed {}\n");
        Path out = tmp.resolve("out");
        Run r = make(commit, "2.0.0-alpha.1", "--out", out.toString());
        assertEquals(0, r.code(), r.out());
        List<String> files;
        try (Stream<Path> s = Files.walk(out)) {
            files = s.filter(Files::isRegularFile).map(f -> out.relativize(f).toString().replace('\\', '/')).sorted().toList();
        }
        assertEquals(List.of(".gitignore", "README.md", "core/build.gradle", "core/src/main/A.java", "docs/guide.html", "gradle.properties"), files);
        assertEquals("class A {}\r\n", Files.readString(out.resolve("core/src/main/A.java")), "コミットのバイトのまま（改行も変えない）");
        assertEquals("a=1\nengine_version=2.0.0-alpha.1\n", Files.readString(out.resolve("gradle.properties")));
        assertEquals("[p](https://github.com/bulixengine/bulix/blob/dev/docs/plan/P.md#x) [g](docs/guide.html) "
                + "[d](https://github.com/bulixengine/bulix/tree/dev/docs/plan) [s](#top) [w](https://example.com/a)\n"
                + "`io.github.bulixengine:bulix-core:2.0.0-alpha.1`\n", Files.readString(out.resolve("README.md")));
        assertEquals("<a href=\"https://github.com/bulixengine/bulix/blob/dev/docs/plan/P.md\">p</a> <a href=\"../README.md#top\">r</a> <code>src=\"model.glb\"</code>\n",
                Files.readString(out.resolve("docs/guide.html")));
        assertEquals(1, make(commit, "2.0.0-alpha.1", "--out", out.toString()).code(), "空でない出力先には書かない");
    }

    /** 実物: このリポジトリの今のコミットから配布の木を作れる（文書のリンクが切れていると、発行の日に初めて止まる）。 */
    @Test
    void theRealRepositoryMakesATree() throws Exception {
        Path here = Path.of("").toAbsolutePath();
        assumeTrue(Files.exists(here.resolve(".git")), "git の作業木でない");
        Run r = run(here, Path.of(System.getProperty("java.home"), "bin", "java").toString(), SCRIPT.toString(), "HEAD", "2.0.0", "--out", tmp.resolve("real").toString());
        assertEquals(0, r.code(), r.out());
    }

    @Test
    void theBranchGrowsWithoutTouchingTheWorkingTree() throws Exception {
        String commit = commitAll();
        put("core/src/main/A.java", "class Changed {}\n");
        put("staged.txt", "s\n");
        git("add", "staged.txt");
        String status = git("status", "--porcelain");
        Run first = make(commit, "2.0.0-alpha.1", "--branch", "main");
        assertEquals(0, first.code(), first.out());
        Run second = make(commit, "2.0.0-alpha.2", "--branch", "main");
        assertEquals(0, second.code(), second.out());
        assertEquals(status, git("status", "--porcelain"), "作業木と index はそのまま");
        assertEquals(commit, git("rev-parse", "dev"));
        assertEquals("2", git("rev-list", "--count", "refs/heads/main"), "最初は親なし、次はその上に積む");
        assertTrue(git("log", "-1", "--format=%B", "refs/heads/main").contains("Source-Commit: " + commit));
        assertEquals("t <t@example.invalid>", git("log", "-1", "--format=%an <%ae>", "refs/heads/main"));
        assertTrue(git("show", "refs/heads/main:gradle.properties").contains("engine_version=2.0.0-alpha.2"));
        assertFalse(git("ls-tree", "-r", "--name-only", "refs/heads/main").contains("dev.gradle"));
    }

    @Test
    void mistakesStopTheGeneration() throws Exception {
        String good = commitAll();
        String out = tmp.resolve("o").toString();
        assertRefused(make(good, "2.0.0-SNAPSHOT", "--out", out), "版は");
        assertRefused(make(good, "2.0.0", "--branch", "dev"), "配布の枝にできない名前");
        git("checkout", "-q", "-b", "side");
        put("x.txt", "x\n");
        String side = commitAll();
        assertRefused(make(side, "2.0.0", "--branch", "main"), "dev の履歴に無い");
        assertRefused(make(good, "2.0.0", "--branch", "side"), "取り出している作業木がある");

        String list = Files.readString(repo.resolve("scripts/release/distribution/files.txt"));
        put("scripts/release/distribution/files.txt", list + "gone.txt\n");
        assertRefused(make(commitAll(), "2.0.0", "--out", out), "当たるファイルが無い: gone.txt");
        put("scripts/release/distribution/files.txt", list + "core/dev.gradle\n");
        assertRefused(make(commitAll(), "2.0.0", "--out", out), "開発だけのファイル");
        put("scripts/release/distribution/files.txt", list + "scripts/release/distribution/files.txt\n");
        put("README.md", "[x](docs/none.md)\n");
        assertRefused(make(commitAll(), "2.0.0", "--out", out), "dev にも無いファイルへのリンク: [README.md → docs/none.md]");
        assertFalse(Files.exists(Path.of(out)), "止めたときは何も書かない");
    }

    private static void assertRefused(Run r, String message) {
        assertEquals(1, r.code(), r.out());
        assertTrue(r.out().contains(message), r.out());
    }

    /** 実物の一覧: どの行も今のファイルに当たり、配布側のビルドの設定が読むスクリプトを含み、開発だけの設定を含まない。 */
    @Test
    void theRealListCoversTheBuildAndNothingFromDevelopment() throws IOException {
        List<String> lines = Files.readAllLines(LIST, StandardCharsets.UTF_8).stream().map(String::strip)
                .filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        for (String l : lines) {
            assertTrue(l.endsWith("/") ? Files.isDirectory(Path.of(l)) : Files.isRegularFile(Path.of(l)), "許す一覧の行に当たるものが無い: " + l);
            assertFalse(l.endsWith("dev.gradle") || l.contains("/src/test") || l.startsWith("docs/plan"), "開発だけのもの: " + l);
        }
        Pattern applied = Pattern.compile("rootProject\\.file\\('(gradle/[^']+)'\\)");
        for (String m : List.of("core", "core-gl", "core-lwjgl", "core-vulkan", "core-desktop")) {
            assertTrue(lines.contains(m + "/src/main/") && lines.contains(m + "/build.gradle"), m);
            String build = Files.readString(Path.of(m, "build.gradle"), StandardCharsets.UTF_8);
            for (Matcher a = applied.matcher(build); a.find(); ) assertTrue(lines.contains(a.group(1)), m + "/build.gradle が読む " + a.group(1));
            assertTrue(build.contains("if (file('dev.gradle').exists()) apply from: file('dev.gradle')"), m + " は開発の設定をあるときだけ読む");
            assertFalse(Pattern.compile("(?m)^\\s*(test[A-Z]\\w*|tasks\\.named\\('test'|useJUnit)").matcher(build).find(), m + "/build.gradle に試験の設定（dev.gradle へ置く）");
        }
    }

    /** main だけのワークフローも dev のものと同じ条件で守る。秘密を読むのは、版のタグの push で動き、承認の要る環境で待つジョブだけ。 */
    @Test
    void theReleaseWorkflowIsGuarded() throws IOException {
        String yaml = Files.readString(OVERLAY.resolve(".github/workflows/release.yml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertEquals(List.of(), CiWorkflowGuardTest.problems("release.yml", yaml));
        String publish = yaml.substring(yaml.indexOf("\n  publish:"));
        for (String need : List.of("github.event_name == 'push'", "startsWith(github.ref, 'refs/tags/v')", "name: maven-central", "needs: verify")) {
            assertTrue(publish.contains(need), need);
        }
        String triggers = yaml.substring(yaml.indexOf("\non:"), yaml.indexOf("\npermissions:"));
        assertTrue(triggers.contains("branches: [main]") && triggers.contains("tags: ['v*']"), triggers);
        assertFalse(triggers.contains("workflow_dispatch"), "手動の起動は既定の枝 dev にあるワークフローでしか使えない（main だけのこのファイルでは動かない）");
        assertFalse(yaml.substring(0, yaml.indexOf("\n  publish:")).contains("secrets."), "確かめのジョブは秘密を読まない");
        assertTrue(publish.lines().filter(l -> l.contains("secrets.")).allMatch(l -> l.matches(" {10}\\w+: \\$\\{\\{ secrets\\.\\w+ }}")), "秘密は手順の env だけに渡す");
    }

    /** NOTICE と許諾の一覧がエンジンのもので、公開の設定が 3 つとも JAR へ入れる（JAR の中身は CandidateInspector が見る）。 */
    @Test
    void theNoticesDescribeTheEngine() throws IOException {
        String notice = Files.readString(Path.of("NOTICE"), StandardCharsets.UTF_8);
        assertTrue(notice.startsWith("Bulix"), notice);
        assertFalse(Pattern.compile("(?i)ender" + "framelib|yt-dlp|minecraft|neoforge|\\bJNA\\b").matcher(notice).find(), notice);
        String licenses = Files.readString(Path.of("THIRD_PARTY_LICENSES.txt"), StandardCharsets.UTF_8);
        Map<String, String> bundled = Map.of(
                "core/src/main/resources/io/github/bulixengine/core/l1_base/text/font/font_file/woff_decoding/brotli-dictionary.bin", "the Brotli Authors",
                "core/src/main/resources/io/github/bulixengine/core/l1_base/text/line-break.txt", "UNICODE LICENSE V3",
                "core/src/main/resources/io/github/bulixengine/core/l2_document/dom/entities.txt", "Copyright © WHATWG",
                "core-desktop/src/main/java/io/github/bulixengine/desktop/gl/GlFunctions.java", "KhronosGroup/OpenGL-Registry",
                "core-vulkan/src/main/java/io/github/bulixengine/vulkan/native_calls/VkFunctions.java", "KhronosGroup/Vulkan-Headers",
                "core-desktop/src/main/java/io/github/bulixengine/desktop/wayland/wire_protocol/WlProtocol.java", "wayland-protocols");
        bundled.forEach((file, words) -> {
            assertTrue(Files.isRegularFile(Path.of(file)), "同梱物が動いた・消えた（許諾の一覧も直す）: " + file);
            assertTrue(licenses.contains(words), file + " の許諾が無い: " + words);
        });
        // 生成元の XML の著作権者が 1 人でも欠けない
        try (Stream<Path> s = Files.list(Path.of("scripts/file-generation/wayland"))) {
            for (Path xml : s.filter(f -> f.toString().endsWith(".xml")).toList()) {
                String text = Files.readString(xml, StandardCharsets.UTF_8);
                String copyright = text.substring(text.indexOf("<copyright>"), text.indexOf("</copyright>"));
                copyright.lines().map(String::strip).filter(l -> l.startsWith("Copyright")).forEach(l -> assertTrue(licenses.contains(l), xml + ": " + l));
            }
        }
        assertTrue(Files.readString(Path.of("gradle/publish-core-module.gradle"), StandardCharsets.UTF_8)
                .contains("rootProject.files('LICENSE', 'NOTICE', 'THIRD_PARTY_LICENSES.txt')"));
    }
}
