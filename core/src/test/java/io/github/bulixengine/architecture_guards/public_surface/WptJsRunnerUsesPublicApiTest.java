package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-361C（GraalJS で WPT を原文のまま実行する。{@code :core:wptJsSmoke}）の番人。実行器（単独のビルド {@code scripts/web-platform-tests/wpt-js}）は利用者と同じ公開の面
 * だけで書き、内部の型（{@code core}）・試験の補助（{@code test}・{@code testFixtures}）を使わない。JS には任意の Java の
 * クラス・ファイルを見せない。固定した一覧は夜間の検査と同じ WPT の版を指し、試験の原文は写しの木にあり、{@code testharnessreport.js} は
 * 木に置かない（実行環境の差し替え）。
 */
class WptJsRunnerUsesPublicApiTest {

    private static final Path BUILD = Path.of("scripts/web-platform-tests/wpt-js");
    private static final Path SOURCES = BUILD.resolve("src/main/java");
    private static final Path RESOURCES = BUILD.resolve("src/main/resources/wpt-js");
    private static final Path TREE = BUILD.resolve("tree");
    private static final Pattern ENGINE_NAME = Pattern.compile("io\\.github\\.bulixengine\\.([\\w.]*\\w)");
    private static final String OWN = "wptjs";

    @Test
    void theRunnerNamesOnlyPublicTypes() throws IOException {
        TreeSet<String> bad = new TreeSet<>();
        int files = 0;
        for (Path f : javaFiles()) {
            files++;
            Matcher m = ENGINE_NAME.matcher(Files.readString(f, StandardCharsets.UTF_8));
            while (m.find()) {
                String rest = m.group(1);
                String top = rest.contains(".") ? rest.substring(0, rest.indexOf('.')) : rest;
                if (top.equals(OWN)) continue;
                if (!PublicFaces.PACKAGES.contains(top)) bad.add(f.getFileName() + " → io.github.bulixengine." + rest);
            }
        }
        assertTrue(files >= 4, "実行器のソースが無い: " + SOURCES);
        assertEquals(Set.of(), bad, "実行器が公開の面でない型を名指す（公開 API で書く）");
    }

    /**
     * 実行器のビルドは単独で、エンジンを公開物から版で引く（BX-367F）: エンジンのビルドに含まれず、エンジンのソース・出力・試験の補助・
     * project 依存・includeBuild を参照しない。エンジンの依存は bulix-core の版の指定だけで、POM と JAR だけで解決する。
     */
    @Test
    void theRunnerIsASeparateBuildThatReadsOnlyThePublishedEngine() throws IOException {
        String gradle = Files.readString(BUILD.resolve("build.gradle"), StandardCharsets.UTF_8);
        String code = gradle.lines().map(l -> l.replaceAll("//.*", "")).reduce("", (a, b) -> a + b + "\n");
        for (String forbidden : List.of("project(", "includeBuild", "sourceSets.test", "testFixtures", "../../core/src/main", "core/build",
                "evaluationDependsOn", "rootProject.file", "junit")) {
            assertTrue(!code.contains(forbidden), "実行器のビルドがエンジンの中身に依る: " + forbidden);
        }
        assertTrue(code.contains("\"io.github.bulixengine:bulix-core:${bulixVersion}\""), "エンジンは版で引く");
        assertTrue(code.contains("mavenPom(); artifact(); ignoreGradleMetadataRedirection()"), "エンジンは POM と JAR だけで解決する");
        String settings = Files.readString(Path.of("settings.gradle"), StandardCharsets.UTF_8);
        assertTrue(!settings.contains("wpt-js"), "エンジンのビルドが実行器を含む");
        String core = io.github.bulixengine.architecture_guards.RatchetSupport.buildScript(Path.of(""), "core");
        assertTrue(!core.contains("graalvm"), "エンジンのビルドに GraalJS が残る");
    }

    /** JS の文脈は、注釈した橋のメソッドだけを見せ、Java のクラスの検索・入出力・スレッドを許さない。 */
    @Test
    void scriptsCannotReachArbitraryJavaClassesOrFiles() throws IOException {
        String realm = Files.readString(SOURCES.resolve("io/github/bulixengine/wptjs/JsRealm.java"), StandardCharsets.UTF_8);
        for (String need : List.of("allowAccessAnnotatedBy(HostAccess.Export.class)", "allowHostClassLookup(name -> false)",
                "allowIO(IOAccess.NONE)", "allowCreateThread(false)", "allowNativeAccess(false)")) {
            assertTrue(realm.contains(need), "JS の文脈の制限が無い: " + need);
        }
        for (Path f : javaFiles()) {
            String text = Files.readString(f, StandardCharsets.UTF_8);
            for (String forbidden : List.of("allowAllAccess(true)", "HostAccess.ALL", "allowHostClassLoading(true)", "IOAccess.ALL")) {
                assertTrue(!text.contains(forbidden), f.getFileName() + " が JS に広い権限を与える: " + forbidden);
            }
        }
    }

    /** 一覧は夜間の検査と同じ版を指し、4 つの区分が揃い、試験・参照・依存の原文が写しの木にある。 */
    @Test
    void theSelectionIsPinnedAndComplete() throws IOException {
        List<String> lines = Files.readAllLines(RESOURCES.resolve("selection.tsv"), StandardCharsets.UTF_8);
        String sha = lines.stream().filter(l -> l.startsWith("# SHA ")).findFirst().orElseThrow().substring(6).strip();
        String denominator = Files.readAllLines(Path.of("core/src/test/resources/wpt/tiers/denominator.tsv"), StandardCharsets.UTF_8).getFirst();
        assertTrue(denominator.contains(sha), "一覧の版 " + sha + " が夜間の検査の版と違う: " + denominator);
        TreeSet<String> categories = new TreeSet<>();
        List<String> missing = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            assertEquals(8, f.length, "欄の数: " + line);
            categories.add(f[0]);
            List<String> files = new ArrayList<>(List.of(f[1]));
            if (!f[3].equals("-")) files.add(f[3]);
            if (!f[4].equals("-")) for (String r : f[4].split(" ; ")) files.add(r.strip());
            for (String p : files) if (!Files.isRegularFile(TREE.resolve(p))) missing.add(p);
            assertTrue(f[2].equals("testharness") ? !f[5].equals("-") : f[5].equals("match"), "期待の欄: " + line);
        }
        assertEquals(Set.of("同期 DOM", "非同期", "CSSOM", "動的 reftest"), categories);
        assertEquals(List.of(), missing, "写しの木に無い（-Pwpt.update で写す）");
        assertTrue(Files.isRegularFile(TREE.resolve("LICENSE.md")), "WPT の使用許諾");
        assertTrue(!Files.exists(TREE.resolve("resources/testharnessreport.js")), "testharnessreport.js は実行環境の差し替え（木に置かない）");
        assertTrue(Files.isRegularFile(RESOURCES.resolve("testharnessreport.js")));
    }

    private static List<Path> javaFiles() throws IOException {
        try (Stream<Path> s = Files.walk(SOURCES)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }
}
