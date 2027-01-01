package io.github.bulixengine.architecture_guards.documents_and_delivery;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文書・ビルドの設定・CI・道具・本体の注釈に書いたリポジトリの中の道が実在する（BX-419I）。ファイルを動かしたとき、リンクでない地の文や注釈の道は
 * 誰も直さずに残る（BX-419H の後、{@code CLAUDE.md} と CI の注釈に消えた道が残っていた）。リンクは {@link DocConsistencyTest} が見る。
 *
 * <p>過去の記録（段の記録・旧計画）は、当時の道をそのまま残すので見ない。{@code CLAUDE.md} は git の外なので、手元にあるときだけ見る。</p>
 */
class RepositoryPathsTest {
    private static final Pattern PATH = Pattern.compile("(?<![\\w./\\-<>$}{*:\\\\~@#])(?:core(?:-[a-z]+)?|scripts|gradle|docs|\\.github|\\.githooks)/[A-Za-z0-9_\\-./*<>{}$@~]++(?!…)");
    private static final Pattern PLACEHOLDER = Pattern.compile("[*<>{}$@~]|\\.\\.\\.|/build(/|$)|-$");
    /** git の外に置く物（手元にしか無い）。 */
    private static final List<String> UNTRACKED = List.of("docs/report", "docs/study", "core-demo/src/main/resources/video/media", "core-gl/src/test/machine_baselines");
    /** ほかのリポジトリの道: MOD の検査と、GitHub の Gradle の部品。 */
    private static final List<String> ELSEWHERE = List.of("scripts/check.sh", "gradle/actions/");
    /** 文書は {@code core/l4_paint} のように、パッケージの根から書いてよい。 */
    private static final List<String> BASES = List.of("", "core/src/main/java/io/github/bulixengine", "core/src/test/java/io/github/bulixengine");
    private static final List<String> HISTORY = List.of("docs/plan/stages/", "docs/plan/ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md");
    private static final List<String> CODE = List.of("core/src/main", "core/src/benchmark/java", "core/src/test/fixtures/java", "core-gl/src/main", "core-lwjgl/src/main",
            "core-vulkan/src/main", "core-desktop/src", "core-demo/src", "scripts", "gradle", ".github");
    private static final Pattern TEXT = Pattern.compile(".*\\.(md|java|gradle|ya?ml|ps1|sh|py|m?js)");

    private static boolean exists(String path) {
        for (String base : BASES) for (String end : List.of("", ".java")) if (Files.exists(Path.of(base, path + end))) return true;
        // 「docs/plan/archive/09」のように、番号だけで指す
        Path p = Path.of(path), dir = p.getParent();
        String last = p.getFileName().toString();
        if (!last.matches("\\d+") || !Files.isDirectory(dir)) return false;
        try (Stream<Path> s = Files.list(dir)) {
            return s.anyMatch(f -> f.getFileName().toString().startsWith(last + "-") || f.getFileName().toString().startsWith(last + "_"));
        } catch (IOException e) {
            return false;
        }
    }

    private static List<String> gone(String name, String text) {
        List<String> bad = new ArrayList<>();
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            Matcher m = PATH.matcher(lines[i]);
            while (m.find()) {
                String path = m.group().replaceAll("[./-]+$", "");
                if (PLACEHOLDER.matcher(m.group()).find() || UNTRACKED.stream().anyMatch(path::startsWith) || ELSEWHERE.stream().anyMatch(path::startsWith)) continue;
                if (!exists(path)) bad.add(name + ":" + (i + 1) + " " + path);
            }
        }
        return bad;
    }

    private static List<Path> files() throws IOException {
        Path root = Path.of("").toAbsolutePath();
        List<Path> out = new ArrayList<>();
        for (Path doc : DocConsistencyTest.trackedDocs()) out.add(root.relativize(doc));
        for (String dir : CODE) {
            if (!Files.isDirectory(Path.of(dir))) continue;
            try (Stream<Path> s = Files.walk(Path.of(dir))) {
                s.filter(Files::isRegularFile).filter(p -> TEXT.matcher(p.getFileName().toString()).matches())
                        .filter(p -> !RatchetSupport.rel(Path.of(""), p).matches(".*/(build|\\.gradle|node_modules|tree|resources)/.*")).forEach(out::add);
            }
        }
        try (Stream<Path> modules = Files.list(Path.of(""))) {
            for (Path dir : (Iterable<Path>) Stream.concat(Stream.of(Path.of("")), modules.filter(p -> p.toString().startsWith("core") && Files.isDirectory(p)))::iterator) {
                try (Stream<Path> s = Files.list(dir)) {
                    s.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".gradle")).forEach(out::add);
                }
            }
        }
        out.removeIf(p -> HISTORY.stream().anyMatch(RatchetSupport.rel(Path.of(""), p)::startsWith));
        return out.stream().distinct().sorted().toList();
    }

    @Test
    void everyRepositoryPathInTheTextExists() throws IOException {
        List<Path> files = files();
        assertTrue(files.size() > 1000, "空振りの合格を防ぐ: " + files.size());
        List<String> bad = new ArrayList<>();
        for (Path f : files) if (Files.exists(f)) bad.addAll(gone(RatchetSupport.rel(Path.of(""), f), Files.readString(f, StandardCharsets.UTF_8)));
        assertEquals(List.of(), bad, "実在しない道（動かした先に直す。過去の事なら、道でなく名前で書く）");
    }

    @Test
    void theGuardFindsGonePathsAndSkipsPlaceholders() {
        assertEquals(List.of("d:1 core/src/cssgen", "d:2 scripts/no-such-tool.ps1"), gone("d", "表 `core/src/cssgen` の\n`powershell -File scripts/no-such-tool.ps1`。"));
        assertEquals(List.of(), gone("d", "`core/l4_paint`・`core/src/main`・`gradle/core-*.gradle`・`core/build/x`・`docs/plan/archive/09`・`core/src/...`・https://example.com/docs/none"));
    }
}
