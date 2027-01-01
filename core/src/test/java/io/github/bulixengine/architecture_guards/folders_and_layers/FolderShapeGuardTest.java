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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 型のフォルダーの形（{@code CONTRIBUTING.md} の「フォルダーの分け方」。BX-419）: 1 つのフォルダーは {@value #MAX_TYPES} 型まで、下にフォルダーを持つ枝は取りまとめの型か共通の型を
 * 直下に持つ、どのフォルダーにも案内（{@code package-info.java}）があり、入口の型と次に読むフォルダーが実在する。公開の面
 * （{@code api}・{@code spi}。BX-421）・{@code core} の外のモジュール・見本・生成器（{@link #TOPS}）も同じ形で見る。
 *
 * <p>試験のフォルダー（{@link #TEST_TREES}）も {@value #MAX_TYPES} 型までにする。本体と同じ名前のフォルダーは本体の案内を読めばよいので、案内は試験だけに
 * あるフォルダーに置く。型でない物（道具・資料・ビルドの設定）の置き場は {@link PlacementGuardTest} が見る。</p>
 */
class FolderShapeGuardTest {
    private static final int MAX_TYPES = 20;
    private static final Pattern ENTRY = Pattern.compile("\\{@link (\\w+)}");
    private static final Pattern FOLDER = Pattern.compile("\\{@code ((?:l[1-5]_[a-z0-9_]+|api|spi|api_bridge|gl|lwjgl|vulkan|desktop|demo|cssgen)(?:\\.[a-z0-9_]+)*)}");
    /** {@code core} の外の根のフォルダー: 公開の面と橋・ほかのモジュール・見本・生成器。 */
    private static final List<Path> TOPS = Stream.of("core/src/main/java/io/github/bulixengine/api", "core/src/main/java/io/github/bulixengine/spi", "core/src/main/java/io/github/bulixengine/api_bridge",
            "core-gl/src/main/java/io/github/bulixengine/gl", "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl",
            "core-vulkan/src/main/java/io/github/bulixengine/vulkan", "core-desktop/src/main/java/io/github/bulixengine/desktop", "core-demo/src/main/java/io/github/bulixengine/demo",
            "core/src/main/generators/css_properties/java/io/github/bulixengine/cssgen",
            "core/src/main/generators/shader_binaries/java/io/github/bulixengine/core/l1_base/primitives/gpu_buffers/shader_sources/compiler").map(Path::of).toList();
    /** 親を見ないと中身が分からない名前。1 語だけで使わない（{@code layout_values} のように、何のかを足す）。 */
    static final Set<String> VAGUE = Set.of("part", "parts", "value", "values", "model", "models", "item", "items", "node", "nodes", "type", "types", "data", "util", "utils", "utility",
            "helper", "helpers", "common", "shared", "misc", "other", "others", "impl", "base", "manager", "managers", "stuff", "temp", "tmp", "development");

    /** 試験・試験が共に使う道具・計測の根。 */
    private static final List<String> TEST_TREES = List.of("core/src/benchmark/java", "core-desktop/src/benchmark/java", "core/src/test/java", "core/src/test/fixtures/java", "core-gl/src/test/java", "core-demo/src/test/java",
            "core-lwjgl/src/test/java", "core-vulkan/src/test/java", "core-desktop/src/test/java");
    /** 試験の相手の根（ここに同じ名前のフォルダーがあれば、試験の側に案内は要らない）。 */
    private static final List<String> TESTED_TREES = List.of("core/src/main/java", "core-demo/src/main/java", "core/src/main/generators/css_properties/java", "core/src/main/generators/shader_binaries/java", "core-gl/src/main/java",
            "core-lwjgl/src/main/java", "core-vulkan/src/main/java", "core-desktop/src/main/java");
    /** 試験の案内が「次に読む」で指すフォルダー。 */
    private static final Pattern NEXT = Pattern.compile("\\{@code ([a-z0-9_]+(?:\\.[a-z0-9_]+)*)}");

    /** 実装のフォルダーの根（道の前に付ける名前 → 場所）。 */
    private static Map<String, Path> roots() {
        Map<String, Path> out = new TreeMap<>(Map.of("", RatchetSupport.mainRoot().resolve("core")));
        for (Path top : TOPS) out.put(top.getFileName().toString(), top);
        return out;
    }

    /** 実装のフォルダー（道 → 直下の型の名前）。道は、{@code core} の下は {@code l1_base/…}、ほかのモジュールは {@code vulkan/…} の形。 */
    private static Map<String, List<String>> folders() throws IOException {
        Map<String, List<String>> out = new TreeMap<>();
        for (var e : roots().entrySet()) out.putAll(folders(e.getKey(), e.getValue()));
        return out;
    }

    private static Map<String, List<String>> folders(String top, Path root) throws IOException {
        Map<String, List<String>> out = new TreeMap<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path d : (Iterable<Path>) s.filter(Files::isDirectory)::iterator) {
                List<String> types = new ArrayList<>();
                try (Stream<Path> in = Files.list(d)) {
                    in.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".java") && !f.equals("package-info.java")).sorted()
                            .forEach(f -> types.add(f.substring(0, f.length() - 5)));
                }
                String under = RatchetSupport.rel(root, d);
                out.put(top.isEmpty() || under.isEmpty() ? top + under : top + "/" + under, types);
            }
        }
        return out;
    }

    private static List<String> badShape(Map<String, List<String>> folders) {
        List<String> bad = new ArrayList<>();
        folders.forEach((path, types) -> {
            if (types.size() > MAX_TYPES) bad.add(path + ": " + types.size() + " 型（" + MAX_TYPES + " まで。関心事ごとの葉に分ける）");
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

    /** ビルドに入るモジュール。手で並べないので、足したモジュールもそのまま見張られる。 */
    static List<String> modules() throws IOException {
        return Pattern.compile("(?m)\\binclude '([\\w-]+)'").matcher(Files.readString(Path.of("settings.gradle"), StandardCharsets.UTF_8)).results().map(m -> m.group(1)).toList();
    }

    /** どのモジュールも同じ形にする: 直下のフォルダーは {@code src} だけ、その直下は {@code main}・{@code test}・{@code benchmark} だけ。 */
    @Test
    void everyModuleHasOnlyMainTestAndBenchmark() throws IOException {
        List<String> modules = modules(), bad = new ArrayList<>();
        assertTrue(modules.size() >= 6, "空振りの合格を防ぐ: " + modules);
        for (String module : modules) {
            for (String d : foldersIn(Path.of(module))) {
                if (!Set.of("src", "build", "bin", "out").contains(d) && !d.startsWith(".")) bad.add(module + "/" + d + ": src の中に置く（ビルドの設定は gradle/ へ）");
            }
            for (String d : foldersIn(Path.of(module, "src"))) {
                if (!Set.of("main", "test", "benchmark").contains(d)) bad.add(module + "/src/" + d + ": main・test・benchmark のどれかの中に置く");
            }
        }
        assertEquals(List.of(), bad);
    }

    /** どの Java のソースの根も、この番人が見ている（モジュールや生成器を足したら、ここで落ちる）。 */
    @Test
    void everyJavaTreeIsWatched() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String module : modules()) {
            try (Stream<Path> s = Files.walk(Path.of(module, "src"), 4)) {
                for (Path p : (Iterable<Path>) s.filter(d -> d.endsWith("java") && Files.isDirectory(d.resolve("io")))::iterator) {
                    String tree = RatchetSupport.rel(Path.of(""), p);
                    boolean shape = tree.equals("core/src/main/java") || TOPS.stream().anyMatch(t -> t.startsWith(p));
                    if (!TEST_TREES.contains(tree) && !(shape && TESTED_TREES.contains(tree))) bad.add(tree + ": TOPS と TESTED_TREES（本体）か TEST_TREES（試験と計測）に足す");
                }
            }
        }
        assertEquals(List.of(), bad);
    }

    private static List<String> vagueNames(Set<String> folders) {
        return folders.stream().filter(f -> VAGUE.contains(f.substring(f.lastIndexOf('/') + 1))).map(f -> f + ": 名前だけで中身が分からない（何のかを足す）").toList();
    }

    @Test
    void folderNamesSayWhatTheyHold() throws IOException {
        Set<String> all = new TreeSet<>(folders().keySet());
        for (String t : TEST_TREES) all.addAll(tree(t).keySet());
        assertEquals(List.of(), vagueNames(all));
        assertEquals(1, vagueNames(Set.of("css/values", "css/layout_values", "values/css")).size());
    }

    private static List<String> foldersIn(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isDirectory).map(d -> d.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    void everyFolderIsSmallAndHasACoordinatorAtItsTop() throws IOException {
        Map<String, List<String>> folders = folders();
        assertTrue(folders.size() > 100, "空振りの合格を防ぐ: " + folders.size());
        for (Path top : TOPS) assertTrue(folders.containsKey(top.getFileName().toString()), "空振りの合格を防ぐ: " + top);
        assertEquals(List.of(), badShape(folders));
    }

    @Test
    void everyFolderHasAGuideThatPointsAtWhatExists() throws IOException {
        Map<String, List<String>> folders = folders();
        Map<String, Path> roots = roots();
        List<String> bad = new ArrayList<>();
        for (var e : folders.entrySet()) {
            String path = e.getKey(), top = path.split("/")[0];
            Path guide = (roots.containsKey(top) && !top.isEmpty() ? roots.get(top).getParent() : roots.get("")).resolve(path).resolve("package-info.java");
            if (!Files.exists(guide)) bad.add(e.getKey() + ": 案内 package-info.java が無い");
            else bad.addAll(badGuide(e.getKey(), e.getValue(), Files.readString(guide, StandardCharsets.UTF_8), folders));
        }
        assertEquals(List.of(), bad);
    }

    /** 1 つの根の下のフォルダー（型か、型のあるフォルダーを下に持つもの）→ 直下の型の名前。 */
    private static Map<String, List<String>> tree(String root) throws IOException {
        Path top = Path.of(root, "io/github/bulixengine");
        Map<String, List<String>> out = new TreeMap<>();
        if (!Files.isDirectory(top)) return out;
        folders("", top).forEach((path, types) -> {
            if (types.isEmpty()) return;
            for (int i = path.indexOf('/'); i > 0; i = path.indexOf('/', i + 1)) out.putIfAbsent(path.substring(0, i), List.of());
            out.put(path, types);
        });
        return out;
    }

    private static List<String> tooManyTests(String tree, Map<String, List<String>> folders) {
        List<String> bad = new ArrayList<>();
        folders.forEach((path, types) -> {
            if (types.size() > MAX_TYPES) bad.add(tree + "/" + path + ": " + types.size() + " 型（" + MAX_TYPES + " まで。関心事ごとの葉に分ける）");
        });
        return bad;
    }

    private static List<String> badTestGuide(String path, List<String> types, String guide, Set<String> folders) {
        List<String> bad = new ArrayList<>();
        ENTRY.matcher(guide).results().map(m -> m.group(1)).filter(e -> !types.contains(e)).forEach(e -> bad.add(path + ": 案内の入口 " + e + " がこのフォルダーに無い"));
        int next = guide.indexOf("<b>次に読む</b>");
        if (next < 0) bad.add(path + ": 案内に次に読むフォルダーが無い");
        else NEXT.matcher(guide.substring(next)).results().map(m -> m.group(1)).filter(f -> !folders.contains(f.replace('.', '/')))
                .forEach(f -> bad.add(path + ": 案内が指すフォルダー " + f + " が無い"));
        return bad;
    }

    @Test
    void everyTestFolderIsSmallAndExplainsItselfUnlessTheMainFolderDoes() throws IOException {
        Set<String> tested = new TreeSet<>();
        for (String t : TESTED_TREES) tested.addAll(tree(t).keySet());
        Map<String, List<String>> all = new TreeMap<>();
        Map<String, String> guides = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        for (String t : TEST_TREES) {
            Map<String, List<String>> folders = tree(t);
            bad.addAll(tooManyTests(t, folders));
            for (var e : folders.entrySet()) {
                all.merge(e.getKey(), e.getValue(), (a, b) -> Stream.concat(a.stream(), b.stream()).toList());
                Path guide = Path.of(t, "io/github/bulixengine", e.getKey(), "package-info.java");
                if (Files.exists(guide)) guides.merge(e.getKey(), Files.readString(guide, StandardCharsets.UTF_8), (a, b) -> a + b);
            }
        }
        assertTrue(all.size() > 100, "空振りの合格を防ぐ: " + all.size());
        for (var e : all.entrySet()) {
            String guide = guides.get(e.getKey());
            if (guide != null) bad.addAll(badTestGuide(e.getKey(), e.getValue(), guide, all.keySet()));
            else if (!tested.contains(e.getKey())) bad.add(e.getKey() + ": 試験だけのフォルダーに、案内 package-info.java が無い");
        }
        assertEquals(List.of(), bad);
    }

    @Test
    void theGuardFindsEachKindOfBadTestFolder() {
        List<String> many = java.util.stream.IntStream.range(0, MAX_TYPES + 1).mapToObj(i -> "T" + i).toList();
        assertEquals(1, tooManyTests("t", Map.of("web/forms", many, "web", List.of("A"))).size());
        Set<String> folders = Set.of("web", "web/forms");
        assertEquals(1, badTestGuide("p", List.of("A"), "{@link A}", folders).size(), "次に読むフォルダーが無い");
        assertEquals(2, badTestGuide("p", List.of("A"), "{@link B} <b>次に読む</b>: {@code web.forms}・{@code web.gone}", folders).size());
        assertEquals(List.of(), badTestGuide("p", List.of("A"), "{@code scripts} {@link A} <b>次に読む</b>: {@code web.forms}", folders));
    }

    @Test
    void theGuardFindsEachKindOfBadFolder() {
        List<String> many = java.util.stream.IntStream.range(0, MAX_TYPES + 1).mapToObj(i -> "T" + i).toList();
        Map<String, List<String>> folders = new TreeMap<>(Map.of("", List.of("Entry"), "l1_base", List.of(), "l1_base/text", many, "l1_base/empty", List.of()));
        List<String> bad = badShape(folders);
        assertEquals(3, bad.size(), bad.toString());
        assertEquals(1, badGuide("p", List.of("A"), "入口が無い", folders).size());
        assertEquals(2, badGuide("p", List.of("A"), "{@link B} {@code l1_base.gone} {@code l1_base.text}", folders).size());
        assertEquals(List.of(), badGuide("p", List.of("A"), "{@link A} {@code l1_base.text}", folders));
    }
}
