package io.github.bulixengine.architecture_guards.code_shape;

import static io.github.bulixengine.architecture_guards.ArchitectureSources.ALL_MODULE_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.repoRoot;
import static io.github.bulixengine.architecture_guards.state_and_lifetime.EngineStateGuardTest.PROCESS_SWITCH_READ;
import static io.github.bulixengine.architecture_guards.state_and_lifetime.EngineStateGuardTest.StaticCounts;
import static io.github.bulixengine.architecture_guards.state_and_lifetime.EngineStateGuardTest.countGlobalMutableStatics;
import static io.github.bulixengine.architecture_guards.folders_and_layers.LayoutPaintGuardTest.checkPaintGroupReads;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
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
import org.junit.jupiter.api.Test;

/**
 * クラスとパッケージの形の番人: クラスの行数（{@value #NEW_CLASS_MAX_LINES} 行・1,000 行超 0。コメントと空行を除いたコードの行
 * 〔{@link RatchetSupport#codeLines}〕。生成物は 600 行の上限の外）・パッケージの循環の検査器・1 つの子しか継がない上位クラス。
 *
 * <p>ほかの構造の番人は関心ごとに分かれる（BX-372。以前は 1 クラス 1,661 行で、どの変更もこのファイルに触れていた）:</p>
 * <ul>
 *   <li>{@code ModuleDependencyGuardTest}: 依存の向き（{@code :core} の純度・ホストの名前・LWJGL・ネイティブの橋・GPU と CPU の描画器）</li>
 *   <li>{@code LayoutPaintGuardTest}: レイアウトと描画が読んでよいもの（DOM・描画だけの群・CSS の文字列・物理の辺・ベースラインの式）</li>
 *   <li>{@code EngineStateGuardTest}: 状態の持ち場（可変の static・プロセスの切り替え・汚れの印・版の数・ホストの入力）</li>
 *   <li>{@code PaintPipelineGuardTest}: 描画の側が読む値と走査の形</li>
 *   <li>{@link RemovedTypesGuardTest}: 消した型・旧経路が戻らないこと</li>
 * </ul>
 */
class ArchitectureHealthTest {

    static final int NEW_CLASS_MAX_LINES = 600;

    /**
     * 1,000 行超を許すファイルと、分ける段（BX-164 の完了ゲート〔BX-164B〕: {@code :core} 本体と MOD の 1,000 行超 {@code 0}。残りは受け持つ段が
     * 決まったものだけで、全モジュールの {@code 0} は BX-264 で固定する。計画書 §3.7）。一覧の外が 1,000 行を超えるか、一覧の型が 1,000 行以下に
     * なったら落ちる（一覧から外す）。
     */
    static final Map<String, String> OVER_1000_ASSIGNED = Map.of(); // BX-259 ⑤: VkDevice を役割で分けて 1,239 → 545 行。全モジュールで 0

    /** 表の上限より、これを超えて減ったら表を下げる。 */
    static final int LINE_SLACK = 50;

    private static final String CEILINGS_TABLE = "architecture-health-ceilings.txt";

    record LineCheckResult(List<String> violations, Set<String> over1000) {}

    static LineCheckResult checkLineCounts(Map<String, Integer> actualLines, Map<String, Integer> ceilings) {
        List<String> bad = new ArrayList<>();
        Set<String> over1000 = new TreeSet<>();
        for (var e : actualLines.entrySet()) {
            int lines = e.getValue();
            if (lines > 1000) over1000.add(e.getKey());
            Integer cap = ceilings.get(e.getKey());
            if (cap == null) {
                if (lines > NEW_CLASS_MAX_LINES) {
                    bad.add("新規・猶予対象外のクラスが " + NEW_CLASS_MAX_LINES + " 行を超過: " + e.getKey() + " (" + lines + " 行)");
                }
            } else if (lines > cap) {
                bad.add("クラス行数が上限を超過: " + e.getKey() + " (" + lines + " > " + cap + " 行)");
            } else if (lines < cap - LINE_SLACK) {
                // 減ったら表も下げる（ラチェットを締める）。600 行以下になったら表から外す（旧 FileSizeRatchetTest の規則）
                bad.add("減ったので表を下げる: " + e.getKey() + " (" + cap + " → " + lines + " 行"
                        + (lines <= NEW_CLASS_MAX_LINES ? "。" + NEW_CLASS_MAX_LINES + " 行以下なので表から外す" : "") + ")");
            }
        }
        return new LineCheckResult(bad, over1000);
    }

    @Test
    void classLineCountsAreBounded() throws IOException {
        Path root = repoRoot();
        Map<String, Integer> actual = new TreeMap<>();
        Map<String, Integer> generated = new TreeMap<>();
        for (String moduleRoot : ALL_MODULE_MAIN_ROOTS) {
            Path dir = root.resolve(moduleRoot);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String rel = RatchetSupport.rel(root, f);
                if (RatchetSupport.isGenerated(f)) generated.put(rel, RatchetSupport.codeLines(f)); // 600 行の上限から外す（BX-314）
                else actual.put(rel, RatchetSupport.codeLines(f));
            }
        }
        assertTrue(actual.size() >= 600, "走査したクラス数が少なすぎる: " + actual.size());
        assertTrue(generated.size() >= 10, "生成物の見分けが壊れている: " + generated.keySet());

        Map<String, Integer> ceilings = new TreeMap<>();
        RatchetSupport.read(RatchetSupport.table(CEILINGS_TABLE), 2)
                .forEach((k, v) -> ceilings.put(k, Integer.parseInt(v[0])));
        if (RatchetSupport.UPDATE) { // 600 行を超えるファイルだけを今の行数で書き直す（上げる書き直しは理由をコミットの説明に書く）
            List<String> rows = new ArrayList<>();
            actual.forEach((k, v) -> { if (v > NEW_CLASS_MAX_LINES) rows.add(k + " | " + v); });
            RatchetSupport.write(RatchetSupport.table(CEILINGS_TABLE), "# ArchitectureHealthTest のクラス行数上限表", rows);
            ceilings.clear();
            actual.forEach((k, v) -> { if (v > NEW_CLASS_MAX_LINES) ceilings.put(k, v); });
        }

        LineCheckResult result = checkLineCounts(actual, ceilings);
        assertTrue(result.violations().isEmpty(),
                "クラス行数上限違反（新規・刷新クラスは " + NEW_CLASS_MAX_LINES + " 行以下、既存は単調減少）:\n  "
                        + String.join("\n  ", result.violations()));
        Set<String> over1000 = new TreeSet<>(result.over1000());
        generated.forEach((k, v) -> { if (v > 1000) over1000.add(k); }); // 生成物も 1,000 行は超えない（分けて生成する）
        assertEquals(new TreeSet<>(OVER_1000_ASSIGNED.keySet()), over1000,
                "1,000 行超のファイルが受け持つ段の決まった一覧と合わない（:core と MOD は 0。BX-164 の完了ゲート。計画書 §3.7）");
    }

    static List<String> checkSccs(List<TreeSet<String>> actual, List<Set<String>> frozen, int maxCount) {
        List<String> bad = new ArrayList<>();
        if (actual.size() > maxCount) {
            bad.add("パッケージ循環数（SCC）が増加: " + actual.size() + " > " + maxCount + " " + actual);
        }
        for (TreeSet<String> scc : actual) {
            boolean allowed = frozen.stream().anyMatch(f -> f.containsAll(scc));
            if (!allowed) bad.add("新規・拡大したパッケージ循環（SCC）: " + scc);
        }
        return bad;
    }

    @Test
    void detectorsCatchSyntheticViolations() throws IOException {
        LineCheckResult lines = checkLineCounts(
                Map.of("core/NewBig.java", 601, "core/Old.java", 701, "core/Ok.java", 600, "core/Shrunk.java", 640),
                Map.of("core/Old.java", 700, "core/Shrunk.java", 700));
        assertEquals(3, lines.violations().size(), lines.violations().toString());
        assertEquals(Set.of("core/Huge.java"), checkLineCounts(Map.of("core/Huge.java", 1001, "core/Edge.java", 1000),
                Map.of("core/Huge.java", 1001, "core/Edge.java", 1000)).over1000(), "1,000 行を超えたファイルだけを数える");

        List<String> sccBad = checkSccs(
                List.of(new TreeSet<>(Set.of("a", "b")), new TreeSet<>(Set.of("api.dom", "api.event", "extra"))),
                List.of(Set.of("api.dom", "api.event")), 1);
        assertEquals(3, sccBad.size(), sccBad.toString());

        RatchetSupport.withTempSources(Map.of("Bad.java",
                "class Bad {\n  static volatile int v;\n  static final ThreadLocal<int[]> tl = null;\n  static long SHAPE_EPOCH;\n}"),
                dir -> {
                    StaticCounts sc = countGlobalMutableStatics(dir);
                    assertEquals(1, sc.volatileFields());
                    assertEquals(1, sc.threadLocals());
                    assertEquals(1, sc.epochs());
                });

        RatchetSupport.withTempSources(Map.of("Flow.java",
                "class Flow {\n  int a(Style s) { return s.inheritedPaint.color; }\n  /** s.visual は描画 */\n"
                        + "  float b(Style s) { return s.box.width + s.visPx(0, 0, 0, 0); }\n  int c(Style s) { return s.inherited.fontWeight; }\n}"),
                dir -> assertEquals(2, checkPaintGroupReads(dir).size(), "描画だけの群を読む行は 2 行"));

        RatchetSupport.withTempSources(Map.of("Painter.java",
                "class Painter {\n  boolean a() { return Shortcut.SCROLL_CONTENT_NODES.on(); }\n  /** Shortcut は読まない */\n"
                        + "  boolean b() { return DisplayListBuilder.parentRelativeSource.getAsBoolean(); }\n"
                        + "  boolean c() { return EngineContext.current().flags().parentRelativeDisplayItems(); }\n  int d() { return 1; }\n"
                        + "  int e(DrawOps.Cursor it) { return it.flags() & DrawOps.BASE_ORIGIN_PARENT; }\n}"),
                dir -> assertEquals(3, checkCodeLines(dir, PROCESS_SWITCH_READ).size(), "切り替えを読む行は 3 行（描画命令の flags() は数えない）"));

    }

    /**
     * 1 つの子しか継がない抽象の上位クラスを許す型と理由（型付き CSS の生成物の 6 段の鎖は BX-364B で 1 つの {@code Css} にして外した）。
     */
    static final Map<String, String> SINGLE_CHILD_SUPERCLASS_ALLOWED = Map.of(); // BitmapFontFace は BX-365F でホストの書体（HostFonts.Face）が 2 つ目の子になった

    /** 抽象の上位クラスのうち、継ぐ型（名前のある子と匿名の子）がちょうど 1 つのもの（{@code 型名 ← 子}）。源は注釈と文字列を除いた本文。 */
    static List<String> singleChildSuperclasses(Map<String, String> codeByFile) {
        return RatchetSupport.singleChildSuperclasses(codeByFile);
    }

    /**
     * BX-164B: 行数を合わせるために 1 つの子しか継がない上位クラスを挟まない（決定 L。{@code NodeState} ← {@code HtmlNode} ←
     * {@code ElementCssomView} ← {@code HtmlElement} の鎖を、欄を持ち主へ戻し振る舞いを委譲の部品〔{@code DocumentLink}・{@code NodeRare}・
     * {@code CssomView}〕へ出して解いた）。全モジュールの本体が対象。許すのは {@link #SINGLE_CHILD_SUPERCLASS_ALLOWED} だけ。
     */
    @Test
    void noSuperclassHasExactlyOneChild() throws IOException {
        Map<String, String> code = new TreeMap<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            try (var files = Files.walk(dir)) {
                for (Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                    code.put(root + "/" + dir.relativize(f).toString().replace('\\', '/'),
                            RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
                }
            }
        }
        assertTrue(code.size() >= 600, "走査したファイルが少なすぎる: " + code.size());
        List<String> bad = new ArrayList<>();
        for (String hit : singleChildSuperclasses(code)) {
            if (!SINGLE_CHILD_SUPERCLASS_ALLOWED.containsKey(hit.substring(0, hit.indexOf(' ')))) bad.add(hit);
        }
        assertEquals(List.of(), bad, "1 つの子しか継がない上位クラスが増えた（行数は委譲の部品で満たす。計画書 §1.4 決定 L）");
        for (String allowed : SINGLE_CHILD_SUPERCLASS_ALLOWED.keySet()) {
            assertTrue(singleChildSuperclasses(code).stream().anyMatch(h -> h.startsWith(allowed + " ")),
                    "許す一覧の型がもう 1 つの子の上位クラスでない（一覧から外す）: " + allowed);
        }
    }

    /** 番人の判定そのもの: 子が 1 つの抽象クラス（名前のある子・匿名の子）を拾い、子が 0 か 2 つ以上なら拾わない。 */
    @Test
    void singleChildSuperclassDetectionSeesNamedAndAnonymousChildren() {
        Map<String, String> sample = Map.of(
                "a/State.java", "abstract class State { final Node self() { return (Node) this; } }",
                "a/Node.java", "public class Node extends State { }",
                "a/Base.java", "public abstract class Base { }",
                "a/One.java", "class One extends a.Base { }",
                "a/Two.java", "class Two extends Base { }",
                "a/Hook.java", "public abstract class Hook { }",
                "a/Lone.java", "abstract static class Lone { } Object o = new Lone() { };");
        assertEquals(List.of("Lone ← Lone.java", "State ← Node.java"), singleChildSuperclasses(sample));
    }
}
