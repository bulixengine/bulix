package io.github.bulixengine.architecture_guards.folders_and_layers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.architecture_guards.public_surface.PublicFaces;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 同一層の中のパッケージ循環（SCC）と、使われていないワイルドカード {@code import} のラチェット
 * （ENGINE_REARCHITECTURE_PLAN BX-137 ①）。層間の逆参照は {@link LayerDependencyRatchetTest} が見る。ここは「層が同じでも、
 * パッケージが互いを参照し合って 1 つの塊になる」ことを見張る。
 *
 * <p>表は {@code package-cycles.txt}（1 行 = 1 つの循環の塊。パッケージをコンマで並べる）。塊は <b>広がってはならない</b>
 * （新しい塊・別の塊との併合・パッケージの追加は失敗）。解消したら表を下げる（{@code -Dratchet.update=true}）。目標は空。
 */
public class PackageCycleRatchetTest {
    private static final String TABLE = "package-cycles.txt";

    /** 本体のソース木 {@code io/github/bulixengine}。 */
    public static Path root() {
        Path p = Path.of("core/src/main/java/io/github/bulixengine");
        return Files.isDirectory(p) ? p : Path.of("src/main/java/io/github/bulixengine");
    }

    static Map.Entry<String, Set<String>> packageRefs(String src) {
        return PackageGraph.packageRefs(src);
    }

    /**
     * 起動用の橋のパッケージ（BX-367D。モジュールが export しない）。公開の面の型（{@code BulixEngine}・{@code View} ほか）が本体でこれを呼び、橋は
     * 公開の面の型で口を書くので、パッケージの循環が必ずできる（橋を公開の面に置けば export され、型を書かなければ型の検査を失う）。
     * そこで橋から出る辺だけを数えない。代わりに {@link #theBridgePackageHoldsOnlyTheBridgeAndNamesOnlyPublicFaces} が、橋の中身を
     * 決めた 2 つの口に、橋の参照先を公開の面に限る（橋に実装を足して循環を隠せない）。
     */
    static final String BRIDGE = "api_bridge";

    /** 橋に置いてよいソース（起動用の口 2 つと、口が受け渡すエンジンの実体・作り方の値）。 */
    static final Set<String> BRIDGE_FILES = Set.of("EnginePlatform.java", "EngineInstance.java", "EngineSpec.java", "ViewSpec.java",
            "InspectableView.java");

    /**
     * ほかの棚の型を作る口（BX-421）。{@code window.newEvent(…)}・{@code document.createRange()}・{@code scene.mesh(…)} は、作る物の棚を名指し、作られた型は節や窓の棚を
     * 名指す。Web の標準と three.js の形を保つ限り、ここは必ず輪になるので、この 3 つのソースから出る辺だけを数えない。{@link #factoriesAreTheOnlyReasonForCycles} が、
     * 要らない行を残さないことと、ここに実装を足していないことを見る。
     */
    static final Set<String> FACTORIES = Set.of("api/dom/Window.java", "api/dom/Document.java", "api/scene3d/Scene.java");

    /** パッケージの依存グラフ（パッケージ → 参照先のパッケージ。本体にあるパッケージだけ。橋と作る口から出る辺を除く）。 */
    public static Map<String, Set<String>> graph() throws IOException {
        Map<String, Set<String>> g = PackageGraph.graph(root(), FACTORIES);
        g.computeIfPresent(BRIDGE, (k, v) -> new TreeSet<>());
        return g;
    }

    @Test
    void theBridgePackageHoldsOnlyTheBridgeAndNamesOnlyPublicFaces() throws IOException {
        Path dir = root().resolve(BRIDGE);
        Set<String> files = new TreeSet<>();
        Set<String> refs = new TreeSet<>();
        for (Path f : RatchetSupport.javaFiles(dir)) {
            if (!f.endsWith("package-info.java")) files.add(f.getFileName().toString());
            refs.addAll(packageRefs(Files.readString(f)).getValue());
        }
        assertEquals(new TreeSet<>(BRIDGE_FILES), files, "橋のパッケージ " + BRIDGE + " には起動用の口だけを置く（実装は core へ）");
        assertTrue(refs.stream().allMatch(PackageCycleRatchetTest::isPublic), "橋は公開の面だけを名指す（実装のパッケージを見ない）: " + refs);
        Map<String, Set<String>> full = PackageGraph.graph(root(), FACTORIES);
        assertTrue(cycles(full).stream().allMatch(c -> c.contains(BRIDGE)), "橋の辺を除かなければ循環は橋を通るものだけ: " + cycles(full));
    }

    private static boolean isPublic(String shelf) {
        return PublicFaces.isPublic(PublicFaces.ROOT + shelf + ".X");
    }

    @Test
    void factoriesAreTheOnlyReasonForCycles() throws IOException {
        for (String f : FACTORIES) {
            String src = Files.readString(root().resolve(f));
            assertTrue(packageRefs(src).getValue().stream().allMatch(PackageCycleRatchetTest::isPublic), f + " は公開の棚だけを名指す");
            assertTrue(src.contains("public interface "), f + " は口だけを持つ（実装は core）");
            Set<String> others = new TreeSet<>(FACTORIES);
            others.remove(f);
            Map<String, Set<String>> g = PackageGraph.graph(root(), others);
            g.computeIfPresent(BRIDGE, (k, v) -> new TreeSet<>());
            assertTrue(cycles(g).size() > frozen().size(), f + " を数えても輪にならない（FACTORIES から外す）");
        }
    }

    static List<TreeSet<String>> cycles(Map<String, Set<String>> g) {
        return PackageGraph.cycles(g);
    }

    private static List<TreeSet<String>> frozen() throws IOException {
        List<TreeSet<String>> out = new ArrayList<>();
        for (var e : RatchetSupport.read(RatchetSupport.table(TABLE), 1 + 1).entrySet()) {
            // 形式: 先頭のパッケージ | 全パッケージ（コンマ区切り）
            out.add(new TreeSet<>(List.of(e.getValue()[0].split("\\s*,\\s*"))));
        }
        return out;
    }

    private static String describe(TreeSet<String> c) {
        return c.first() + " | " + String.join(", ", c);
    }

    @Test
    void packageCyclesOnlyShrink() throws IOException {
        List<TreeSet<String>> found = cycles(graph());
        if (RatchetSupport.UPDATE) {
            List<String> rows = new ArrayList<>();
            for (TreeSet<String> c : found) rows.add(describe(c));
            RatchetSupport.write(RatchetSupport.table(TABLE), "# PackageCycleRatchetTest の表（ENGINE_REARCHITECTURE_PLAN BX-137 ①）: 代表のパッケージ | 循環の塊（パッケージをコンマ区切り）\n"
                    + "#   同一層の中でパッケージが互いを参照し合う塊。広げない。解消したら下げる（-Dratchet.update=true）。目標は空。", rows);
            return;
        }
        List<TreeSet<String>> frozen = frozen();
        List<String> problems = new ArrayList<>();
        for (TreeSet<String> c : found) {
            boolean within = frozen.stream().anyMatch(f -> f.containsAll(c));
            if (!within) problems.add("新しい・広がった循環: " + describe(c));
        }
        for (TreeSet<String> f : frozen) {
            if (found.stream().noneMatch(c -> c.equals(f))) problems.add("解消した・縮んだ循環（表を下げる）: " + describe(f));
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /** {@code core/l5_host} の下のソース 1 つ（入れ子の型はまとめる）を節にした、型の依存のグラフ（呼び出し・生成・欄と引数の型）。 */
    static Map<String, Set<String>> hostTypes(Map<String, ClassRefs.Refs> scanned) {
        String prefix = "io/github/bulixengine/";
        Pattern descriptor = Pattern.compile("L(" + prefix + "[\\w/$]+);");
        Map<String, Set<String>> g = new TreeMap<>();
        for (var e : scanned.entrySet()) {
            String self = e.getKey().replace(".java", "");
            Set<String> named = new TreeSet<>(e.getValue().classes());
            for (String s : e.getValue().strings()) for (Matcher m = descriptor.matcher(s); m.find(); ) named.add(m.group(1));
            Set<String> to = new TreeSet<>();
            for (String c : named) {
                if (!c.startsWith(prefix + "core/l5_host/")) continue;
                String type = c.substring(prefix.length()).replaceAll("\\$.*", "");
                if (!type.equals(self)) to.add(type);
            }
            g.put(self, to);
        }
        for (Set<String> to : g.values()) to.retainAll(g.keySet());
        return g;
    }

    /**
     * 文書の読み込み・ビュー・入力・ホストの型は互いを参照し合わない（以前は 5 組・25 型が循環し、どれか 1 つを替えると組の全部に及んだ）。
     * 部品が持ち主へ頼みたいことは、狭い口（{@code ViewNodes} など）か関数で受け取る。
     */
    @Test
    void hostAndViewTypesHaveNoCycles() throws IOException {
        Map<String, Set<String>> g = hostTypes(ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/core/l5_host"));
        assertTrue(g.size() > 80 && g.values().stream().mapToInt(Set::size).sum() > 200, "型と依存を読めていない: " + g.size());
        assertEquals(List.of(), cycles(g), "l5_host の型が互いを参照し合っている（狭い口か関数で切る）");
    }

    /** {@code core/l5_host} の下のフォルダー。並びは参照してよい向き（後ろのものは前のものだけを見る）。 */
    static final List<String> HOST_ORDER = List.of("engine_context", "document_loading", "live_view", "scene3d_api", "user_input", "accessibility", "host_media", "frame_handoff", "view_surface", "", "native_window");

    /** ホストから受け取る文脈 → 文書の読み込み → ビュー → 3D の場面の API → 入力 → 読み上げの木 → ホストの資源 → フレームの受け渡し → ビューの面 → エンジンの実体（{@code l5_host} の直下。空の名前）→ 窓の順に、上の層だけが下の層を知る。 */
    @Test
    void hostFoldersLookOnlyDown() throws IOException {
        List<String> bad = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        for (var e : hostTypes(ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/core/l5_host")).entrySet()) {
            int from = HOST_ORDER.indexOf(layer(e.getKey()));
            if (from < 0) bad.add("層に属さない型: " + e.getKey());
            seen.add(layer(e.getKey()));
            for (String to : e.getValue()) if (HOST_ORDER.indexOf(layer(to)) > from) bad.add(e.getKey() + " → " + to);
        }
        assertEquals(new TreeSet<>(HOST_ORDER), seen);
        assertEquals(List.of(), bad, "l5_host の下の置き場が上の置き場を参照した");
    }

    /** {@code core/l5_host/live_view/EngineView} の {@code view}。 */
    private static String layer(String type) {
        String[] parts = type.split("/");
        return parts.length >= 4 ? parts[2] : "";
    }

    // ---- 検査器自身の検証 ----

    /** 上の番人は、欄の型だけの参照でも循環を見つける。 */
    @Test
    void typeCyclesAreFoundThroughFieldTypes() {
        var a = new ClassRefs.Refs(Set.of(), Set.of("io/github/bulixengine/core/l5_host/B$Part"), Set.of());
        var b = new ClassRefs.Refs(Set.of(), Set.of(), Set.of("Ljava/util/List;", "(ILio/github/bulixengine/core/l5_host/A;)V"));
        assertEquals(List.of(new TreeSet<>(Set.of("core/l5_host/A", "core/l5_host/B"))), cycles(hostTypes(Map.of("core/l5_host/A.java", a, "core/l5_host/B.java", b))));
    }

    @Test
    void detectsACycleAndIgnoresAcyclicChains() {
        Map<String, Set<String>> g = new LinkedHashMap<>();
        g.put("a", new TreeSet<>(Set.of("b")));
        g.put("b", new TreeSet<>(Set.of("c")));
        g.put("c", new TreeSet<>(Set.of("a")));
        g.put("d", new TreeSet<>(Set.of("a"))); // d は a へ向かうだけ（循環の外）
        List<TreeSet<String>> cs = cycles(g);
        assertEquals(1, cs.size());
        assertEquals(new TreeSet<>(Set.of("a", "b", "c")), cs.get(0));
    }

    @Test
    void parsesImportsWildcardsAndFullyQualifiedNames() {
        String src = "package io.github.bulixengine.core.l2_document.css;\n"
                + "import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;\n"
                + "import io.github.bulixengine.core.event.*;\n"
                + "import static io.github.bulixengine.core.l1_base.primitives.Clock.now;\n"
                + "import java.util.List;\n"
                + "// import io.github.bulixengine.core.l4_paint.tree.PaintView;\n"
                + "class A { Object o = io.github.bulixengine.core.l4_paint.paint_item.PaintItem.class; }";
        var e = packageRefs(src);
        assertEquals("core.l2_document.css", e.getKey());
        assertEquals(new TreeSet<>(Set.of("core.l2_document.dom.node_tree", "core.event", "core.l1_base.primitives", "core.l4_paint.paint_item")), e.getValue());
    }
}
