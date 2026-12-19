package io.github.bulixengine.api;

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
 * M6f-3C（GraalJS で WPT を原文のまま実行する。{@code :core:wptJsSmoke}）の番人。実行器（{@code core/src/wptJs}）は利用者と同じ公開の面
 * だけで書き、内部の型（{@code core}・{@code common}）・試験の補助（{@code test}・{@code testFixtures}）を使わない。JS には任意の Java の
 * クラス・ファイルを見せない。固定した一覧は夜間の検査と同じ WPT の版を指し、試験の原文は写しの木にあり、{@code testharnessreport.js} は
 * 木に置かない（実行環境の差し替え）。
 */
class WptJsRunnerUsesPublicApiTest {

    private static final Path SOURCES = Path.of("core/src/wptJs/java");
    private static final Path RESOURCES = Path.of("core/src/wptJs/resources/wpt-js");
    private static final Path TREE = Path.of("core/src/wptJs/tree");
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

    @Test
    void theSourceSetSeesOnlyTheMainOutputAndGraalJs() throws IOException {
        String gradle = Files.readString(Path.of("core/build.gradle"), StandardCharsets.UTF_8);
        int start = gradle.indexOf("wptJs {");
        assertTrue(start >= 0, "wptJs の source set が無い");
        String block = gradle.substring(start, gradle.indexOf("tasks.register('wptJsSmoke'", start));
        for (String forbidden : List.of("sourceSets.test", "testFixtures", "testImplementation", "junit")) {
            assertTrue(!block.contains(forbidden), "wptJs の source set が試験の補助に依る: " + forbidden);
        }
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
