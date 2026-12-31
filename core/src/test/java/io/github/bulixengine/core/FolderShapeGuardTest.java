package io.github.bulixengine.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 実装のフォルダーの形（計画書 §3.6 の BX-419）: 1 つのフォルダーは {@value #MAX_TYPES} 型まで、下にフォルダーを持つ枝は取りまとめの型か共通の型を
 * 直下に持つ、どのフォルダーにも案内（{@code package-info.java}）があり、入口の型と次に読むフォルダーが実在する。公開 API のパッケージは、分けると
 * 利用者のコードが変わるので対象にしない。
 */
class FolderShapeGuardTest {
    private static final int MAX_TYPES = 20;
    /** まだ分けていないフォルダーと、今の型の数（増やさない。空になったら表ごと消す）。 */
    private static final Map<String, Integer> NOT_YET_SPLIT = Map.of("l2_document/dom/node_tree", 88);
    private static final Pattern ENTRY = Pattern.compile("\\{@link (\\w+)}");
    private static final Pattern FOLDER = Pattern.compile("\\{@code (l[1-5]_[a-z0-9_]+(?:\\.[a-z0-9_]+)*)}");

    private static Path core() { return RatchetSupport.mainRoot().resolve("core"); }

    /** 実装のフォルダー（{@code core} からの道 → 直下の型の名前）。 */
    private static Map<String, List<String>> folders(Path root) throws IOException {
        Map<String, List<String>> out = new TreeMap<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path d : (Iterable<Path>) s.filter(Files::isDirectory)::iterator) {
                List<String> types = new ArrayList<>();
                try (Stream<Path> in = Files.list(d)) {
                    in.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".java") && !f.equals("package-info.java")).sorted()
                            .forEach(f -> types.add(f.substring(0, f.length() - 5)));
                }
                out.put(RatchetSupport.rel(root, d), types);
            }
        }
        return out;
    }

    private static List<String> badShape(Map<String, List<String>> folders, Map<String, Integer> notYet) {
        List<String> bad = new ArrayList<>();
        folders.forEach((path, types) -> {
            int limit = notYet.getOrDefault(path, MAX_TYPES);
            if (types.size() > limit) bad.add(path + ": " + types.size() + " 型（" + limit + " まで。関心事ごとの葉に分ける）");
            boolean branch = folders.keySet().stream().anyMatch(p -> path.isEmpty() ? !p.isEmpty() : p.startsWith(path + "/"));
            if (types.isEmpty()) bad.add(path + (branch ? ": 枝の直下に、取りまとめの型か共通の型が無い" : ": 空のフォルダー"));
        });
        return bad;
    }

    private static List<String> badGuide(String path, List<String> types, String guide, Map<String, List<String>> folders) {
        List<String> bad = new ArrayList<>();
        List<String> entries = ENTRY.matcher(guide).results().map(m -> m.group(1)).toList();
        if (entries.isEmpty()) bad.add(path + ": 案内に入口の型が無い");
        for (String e : entries) if (!types.contains(e)) bad.add(path + ": 案内の入口 " + e + " がこのフォルダーに無い");
        Matcher m = FOLDER.matcher(guide);
        while (m.find()) if (!folders.containsKey(m.group(1).replace('.', '/'))) bad.add(path + ": 案内が指すフォルダー " + m.group(1) + " が無い");
        return bad;
    }

    @Test
    void everyFolderIsSmallAndHasACoordinatorAtItsTop() throws IOException {
        Map<String, List<String>> folders = folders(core());
        assertTrue(folders.size() > 100, "空振りの合格を防ぐ: " + folders.size());
        assertEquals(List.of(), badShape(folders, NOT_YET_SPLIT));
        NOT_YET_SPLIT.forEach((path, n) -> assertEquals(n, folders.getOrDefault(path, List.of()).size(), path + " の型が減った。表の数も下げる"));
    }

    @Test
    void everyFolderHasAGuideThatPointsAtWhatExists() throws IOException {
        Map<String, List<String>> folders = folders(core());
        List<String> bad = new ArrayList<>();
        for (var e : folders.entrySet()) {
            Path guide = core().resolve(e.getKey()).resolve("package-info.java");
            if (!Files.exists(guide)) bad.add(e.getKey() + ": 案内 package-info.java が無い");
            else bad.addAll(badGuide(e.getKey(), e.getValue(), Files.readString(guide, StandardCharsets.UTF_8), folders));
        }
        assertEquals(List.of(), bad);
    }

    @Test
    void theGuardFindsEachKindOfBadFolder() {
        List<String> many = java.util.stream.IntStream.range(0, MAX_TYPES + 1).mapToObj(i -> "T" + i).toList();
        Map<String, List<String>> folders = new TreeMap<>(Map.of("", List.of("Entry"), "l1_base", List.of(), "l1_base/text", many, "l1_base/empty", List.of()));
        List<String> bad = badShape(folders, Map.of());
        assertEquals(3, bad.size(), bad.toString());
        assertEquals(2, badShape(folders, Map.of("l1_base/text", MAX_TYPES + 1)).size(), "表に載せたフォルダーは、載せた数まで許す");
        assertEquals(1, badGuide("p", List.of("A"), "入口が無い", folders).size());
        assertEquals(2, badGuide("p", List.of("A"), "{@link B} {@code l1_base.gone} {@code l1_base.text}", folders).size());
        assertEquals(List.of(), badGuide("p", List.of("A"), "{@link A} {@code l1_base.text}", folders));
    }
}
