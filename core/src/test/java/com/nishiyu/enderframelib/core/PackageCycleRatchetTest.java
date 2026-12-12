package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * （ENGINE_REARCHITECTURE_PLAN S5 ①）。層間の逆参照は {@link LayerDependencyRatchetTest} が見る。ここは「層が同じでも、
 * パッケージが互いを参照し合って 1 つの塊になる」ことを見張る。
 *
 * <p>表は {@code package-cycles.txt}（1 行 = 1 つの循環の塊。パッケージをコンマで並べる）。塊は <b>広がってはならない</b>
 * （新しい塊・別の塊との併合・パッケージの追加は失敗）。解消したら表を下げる（{@code -Dratchet.update=true}）。目標は空。
 */
class PackageCycleRatchetTest {
    private static final String TABLE = "package-cycles.txt";

    /** 本体のソース木 {@code com/nishiyu/enderframelib}。 */
    static Path root() {
        Path p = Path.of("core/src/main/java/com/nishiyu/enderframelib");
        return Files.isDirectory(p) ? p : Path.of("src/main/java/com/nishiyu/enderframelib");
    }

    static Map.Entry<String, Set<String>> packageRefs(String src) {
        return PackageGraph.packageRefs(src);
    }

    /** パッケージの依存グラフ（パッケージ → 参照先のパッケージ。本体にあるパッケージだけ）。 */
    static Map<String, Set<String>> graph() throws IOException {
        return PackageGraph.graph(root());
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
            RatchetSupport.write(RatchetSupport.table(TABLE), "# PackageCycleRatchetTest の表（ENGINE_REARCHITECTURE_PLAN S5 ①）: 代表のパッケージ | 循環の塊（パッケージをコンマ区切り）\n"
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

    // ---- 検査器自身の検証 ----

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
        String src = "package com.nishiyu.enderframelib.core.css;\n"
                + "import com.nishiyu.enderframelib.core.dom.node.HtmlNode;\n"
                + "import com.nishiyu.enderframelib.core.event.*;\n"
                + "import static com.nishiyu.enderframelib.core.kernel.Clock.now;\n"
                + "import java.util.List;\n"
                + "// import com.nishiyu.enderframelib.core.paint.tree.PaintView;\n"
                + "class A { Object o = com.nishiyu.enderframelib.core.paint.model.PaintItem.class; }";
        var e = packageRefs(src);
        assertEquals("core.css", e.getKey());
        assertEquals(new TreeSet<>(Set.of("core.dom.node", "core.event", "core.kernel", "core.paint.model")), e.getValue());
    }
}
