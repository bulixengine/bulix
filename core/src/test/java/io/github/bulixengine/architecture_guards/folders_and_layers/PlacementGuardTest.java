package io.github.bulixengine.architecture_guards.folders_and_layers;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Java の型でない物（道具・計測の資料・試験の資料・ビルドの設定）の置き場（{@code CONTRIBUTING.md} の「フォルダーの分け方」。BX-419I）。
 * 置き場の直下にある物は全て案内に載り、案内に載ったフォルダーは実在する。黙って直下に足すと落ちる。型のフォルダーは
 * {@link FolderShapeGuardTest} が見る。
 */
class PlacementGuardTest {
    private static final int MAX_FILES = 20;
    private static final Path SCRIPTS = Path.of("scripts"), RESOURCES = Path.of("core/src/test/resources"), GRADLE = Path.of("gradle");
    /** 置き場 → 直下の物を 1 行ずつ説明する案内。 */
    private static final Map<Path, Path> GUIDES = Map.of(SCRIPTS, Path.of("scripts/README.md"), Path.of("core/src/benchmark"), Path.of("core/src/benchmark/README.md"),
            RESOURCES, Path.of("CONTRIBUTING.md"));
    /** 案内の表の、フォルダーの行（{@code | `名前/` | …}）。 */
    private static final Pattern ROW = Pattern.compile("(?m)^\\| `([\\w-]+)/` \\|");

    private static String text(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** 道具が作る物（Gradle の状態と出力・Python の中間物）を除いた、直下の名前。フォルダーには {@code /} を付ける。 */
    private static Set<String> in(Path dir) throws IOException {
        Set<String> out = new TreeSet<>();
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String name = p.getFileName().toString();
                if (!name.startsWith(".") && !Set.of("build", "node_modules", "__pycache__").contains(name)) out.add(Files.isDirectory(p) ? name + "/" : name);
            }
        }
        return out;
    }

    private static List<String> misplaced(String place, Set<String> entries, String guide) {
        List<String> bad = new ArrayList<>();
        Set<String> listed = new TreeSet<>();
        Matcher m = ROW.matcher(guide);
        while (m.find()) listed.add(m.group(1) + "/");
        for (String e : entries) {
            if (e.equals("README.md")) continue;
            if (e.endsWith("/") ? !listed.contains(e) : !guide.contains(e)) bad.add(place + "/" + e + ": 案内に無い。役割の合うフォルダーへ入れるか、案内に 1 行足す");
            if (e.endsWith("/") && FolderShapeGuardTest.VAGUE.contains(e.substring(0, e.length() - 1))) bad.add(place + "/" + e + ": 名前だけで中身が分からない");
        }
        return bad;
    }

    @Test
    void everythingAtTheTopOfAPlaceIsInItsGuide() throws IOException {
        List<String> bad = new ArrayList<>();
        for (var e : GUIDES.entrySet()) bad.addAll(misplaced(RatchetSupport.rel(Path.of(""), e.getKey()), in(e.getKey()), text(e.getValue())));
        assertEquals(List.of(), bad);
    }

    /** 案内が自分のフォルダーの中にあるものは、表のフォルダーが全て実在する（消したフォルダーの行が残らない）。 */
    @Test
    void everyFolderInAGuideExists() throws IOException {
        List<String> bad = new ArrayList<>();
        for (var e : GUIDES.entrySet()) {
            Matcher m = ROW.matcher(text(e.getValue()));
            while (m.find()) if (!Files.isDirectory(e.getKey().resolve(m.group(1)))) bad.add(e.getValue() + ": " + m.group(1) + "/ が " + e.getKey() + " に無い");
        }
        assertEquals(List.of(), bad);
    }

    private static List<String> tooMany(Map<String, Integer> files) {
        List<String> bad = new ArrayList<>();
        files.forEach((dir, n) -> {
            if (n > MAX_FILES) bad.add(dir + ": " + n + " 個（" + MAX_FILES + " まで。役割ごとのフォルダーに分ける）");
        });
        return bad;
    }

    private static void count(Path dir, Map<String, Integer> out) throws IOException {
        int files = 0;
        for (String e : in(dir)) {
            if (e.endsWith("/")) count(dir.resolve(e), out);
            else files++;
        }
        out.put(RatchetSupport.rel(Path.of(""), dir), files);
    }

    @Test
    void toolFoldersAreSmall() throws IOException {
        Map<String, Integer> files = new TreeMap<>();
        count(SCRIPTS, files);
        count(GRADLE, files);
        assertEquals(List.of(), tooMany(files));
    }

    /** 読む試験の無い台帳と、読む {@code build.gradle}・{@code dev.gradle} の無いビルドの設定を残さない。 */
    @Test
    void noLedgerAndNoBuildPartIsLeftUnread() throws IOException {
        StringBuilder guards = new StringBuilder(), builds = new StringBuilder();
        for (String tree : List.of("core/src/test/java", "core/src/test/fixtures/java")) for (Path p : RatchetSupport.javaFiles(Path.of(tree))) guards.append(text(p));
        for (String module : FolderShapeGuardTest.modules()) {
            for (String f : List.of("build.gradle", "dev.gradle")) if (Files.exists(Path.of(module, f))) builds.append(text(Path.of(module, f)));
        }
        builds.append(text(Path.of("build.gradle")));
        for (String f : in(GRADLE)) if (f.endsWith(".gradle")) builds.append(text(GRADLE.resolve(f)).replace("gradle/" + f, ""));
        List<String> bad = new ArrayList<>();
        for (String ledger : in(RESOURCES.resolve("architecture_guards"))) if (guards.indexOf(ledger) < 0) bad.add(ledger + ": 読む番人が無い");
        for (String f : in(GRADLE)) if (f.endsWith(".gradle") && builds.indexOf("gradle/" + f) < 0) bad.add("gradle/" + f + ": 読むビルドの設定が無い");
        assertEquals(List.of(), bad);
    }

    @Test
    void theGuardFindsEachKindOfMisplacedThing() {
        String guide = "| `release/` | 版を出す |\n| `ab-gate.ps1` | 比べる |\n| `misc/` | いろいろ |\n";
        assertEquals(List.of(), misplaced("s", Set.of("release/", "ab-gate.ps1", "README.md"), guide));
        assertEquals(3, misplaced("s", Set.of("new-tool.ps1", "new-folder/", "misc/"), guide).size());
        assertEquals(1, tooMany(Map.of("s", MAX_FILES, "t", MAX_FILES + 1)).size());
    }
}
