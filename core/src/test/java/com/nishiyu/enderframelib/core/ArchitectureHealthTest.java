package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Engine v3 アーキテクチャ健全性ゲート（計画書 §3.1 Phase M0）。
 *
 * <p>次の 5 項目を機械的に検査し、新規の肥大化・グローバル可変状態・パッケージ循環・境界汚染・近道スイッチ追加を阻止する:</p>
 * <ol>
 *   <li>クラス行数上限（神クラスの抑制）: 猶予リスト外のファイルは {@value #NEW_CLASS_MAX_LINES} 行以下、1,000 行超クラス数の上限凍結。行数はコメントと空行を
 *       除いたコードの行（{@link RatchetSupport#codeLines}）。</li>
 *   <li>グローバル mutable static 数: {@code static volatile}・{@code ThreadLocal}・{@code Atomic*}/{@code LongAdder}・{@code *EPOCH} の上限凍結。</li>
 *   <li>パッケージ循環数（SCC）: {@code :core} と MOD 本体の強連結成分（SCC）の増加・拡大禁止。</li>
 *   <li>{@code :core} 境界純度: Minecraft / NeoForge / 上位層 / プレビュー API への非依存。</li>
 *   <li>プロセス共有の切り替えの表 {@code Shortcut}・{@code EngineFlags} が戻らない（M0 で凍結し、M3b-4.31 で型ごと消した。切り替えは読む所の設定）。</li>
 *   <li>新経路のレイアウト（{@code core/layout/fragment}）は描画だけの群（{@code Style.inheritedPaint}・{@code Style.visual}）を読まない
 *       （M2c。描画だけの変化はレイアウトの入力の木を変えないので、読むと古い値を読む。計画書 §3.4.2-3）。</li>
 *   <li>新経路（{@link #NEW_PATH_SOURCES}）は {@code Shortcut}・{@code EngineFlags}・文脈の切り替え・{@code static volatile}・
 *       {@code ThreadLocal} を読まない（計画書 §5-4。状態は 1 ビューに閉じ、旧経路の切り分けの切り替えは旧経路と一緒に消える）。</li>
 *   <li>旧レイアウト経路の型（{@link #LEGACY_PATH_TYPES}）が全モジュールの本体・テストに戻らない（M2c-3 の完了ゲート）。</li>
 *   <li>描画（{@code core/paint}）は DOM の節の属性・文字・状態の規則の照合を読まない（M3b-1・決定 F。描画が読む値は箱の木が
 *       {@code BoxNode.values} に写す）。</li>
 *   <li>DOM の木の形を写した番号の表（{@link #LEGACY_DOM_ARENA_TYPES}）が戻らない（M5-1）。</li>
 *   <li>旧 {@code TextShaper} の整形・折り返し・区切りの記憶の型（{@link #M5_5_DELETED_TEXT_TYPES}）が戻らない（M5-5）。</li>
 * </ol>
 */
class ArchitectureHealthTest {

    static final int NEW_CLASS_MAX_LINES = 600;
    /**
     * 1,000 行超を許すファイルと、分ける段（M5 の完了ゲート〔M5-3b〕: {@code :core} 本体と MOD の 1,000 行超 {@code 0}。残りは受け持つ段が
     * 決まったものだけで、全モジュールの {@code 0} は M6h で固定する。計画書 §3.7）。一覧の外が 1,000 行を超えるか、一覧の型が 1,000 行以下に
     * なったら落ちる（一覧から外す）。
     */
    static final Map<String, String> OVER_1000_ASSIGNED = Map.of(); // M6c ⑤: VkDevice を役割で分けて 1,239 → 545 行。全モジュールで 0
    /** 表の上限より、これを超えて減ったら表を下げる。 */
    static final int LINE_SLACK = 50;
    static final int MAX_VOLATILE_STATIC = 32; // M6e: 動画の DLL の読み込みの印を MOD へ移して 34 → 33。M6c ①: Keys.nameProvider をビューごとにして 33 → 32
    static final int MAX_THREAD_LOCAL_STATIC = 3;
    static final int MAX_ATOMIC_STATIC = 3; // M6e: yt-dlp の取得と動画の中継の番号を MOD へ移して 5 → 3
    static final int MAX_EPOCH_STATIC = 0;
    /** MOD のパッケージの循環の数（M4-6a で 0。以前は api・client・server の 3 組を凍結していた）。 */
    static final int MAX_MOD_SCC = 0;

    private static final String CEILINGS_TABLE = "architecture-health-ceilings.txt";
    private static final List<String> ALL_MODULE_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", "core-desktop/src/main/java", "mod/src/main/java");
    private static final List<String> PURE_JAVA_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java");
    /** FFM（{@code java.lang.foreign}）で OS・ドライバを呼ぶ Java 25 のモジュールのうち、上の走査に入るもの（M6c ⑤: Vulkan のローダ）。 */
    private static final Set<String> FFM_MAIN_ROOTS = Set.of("core-vulkan/src/main/java");



    /** 凍結した MOD のパッケージの循環（M4-6a で全て解いた。依存は client → client.renderer.surface → client.renderer → client.gui →
     *  client.gui.desktop → client.boot の一方向、server.state → server、network は server を知らない）。 */
    private static final List<Set<String>> FROZEN_MOD_SCCS = List.of();

    private static final Pattern STATIC_FIELD_DECL = Pattern.compile(
            "^\\s*(?:(?:public|private|protected)\\s+)?static\\s+(?!class\\b|interface\\b|enum\\b|record\\b|void\\b)([^(=;]+?)\\s+(\\w+)\\s*(?:=|;)");
    private static final Pattern VOLATILE_MOD = Pattern.compile("\\bvolatile\\b");
    private static final Pattern THREAD_LOCAL_TYPE = Pattern.compile("\\bThreadLocal\\b");
    private static final Pattern ATOMIC_TYPE = Pattern.compile(
            "\\b(AtomicInteger|AtomicLong|AtomicReference|AtomicBoolean|AtomicIntegerArray|AtomicLongArray|LongAdder|DoubleAdder)\\b");

    private static Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.exists(p.resolve("settings.gradle"))) p = p.getParent();
        assertTrue(p != null, "リポジトリルートが見つからない");
        return p;
    }

    // ---- 1. クラス行数上限 ----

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
        for (String moduleRoot : ALL_MODULE_MAIN_ROOTS) {
            Path dir = root.resolve(moduleRoot);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String rel = RatchetSupport.rel(root, f);
                actual.put(rel, RatchetSupport.codeLines(f));
            }
        }
        assertTrue(actual.size() >= 600, "走査したクラス数が少なすぎる: " + actual.size());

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
        assertEquals(new TreeSet<>(OVER_1000_ASSIGNED.keySet()), result.over1000(),
                "1,000 行超のファイルが受け持つ段の決まった一覧と合わない（:core と MOD は 0。M5 の完了ゲート。計画書 §3.7）");
    }

    // ---- 1b. 前のフレームから持ち越す状態は CrossFrameStateRatchetTest（表 cross-frame-state.txt）が見る。行数の合計は見ない ----

    // ---- 2. グローバル mutable static 数 ----

    record StaticCounts(int volatileFields, int threadLocals, int atomics, int epochs) {}

    static StaticCounts countGlobalMutableStatics(Path dir) throws IOException {
        int vol = 0, tl = 0, atom = 0, epoch = 0;
        for (Path f : RatchetSupport.javaFiles(dir)) {
            String stripped = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            for (String line : stripped.split("\\R")) {
                Matcher m = STATIC_FIELD_DECL.matcher(line);
                if (!m.find()) continue;
                String decl = m.group(1);
                String name = m.group(2);
                if (VOLATILE_MOD.matcher(decl).find()) vol++;
                if (THREAD_LOCAL_TYPE.matcher(decl).find()) tl++;
                if (ATOMIC_TYPE.matcher(decl).find()) atom++;
                if (name.endsWith("EPOCH") && !decl.contains("int")) epoch++;
            }
        }
        return new StaticCounts(vol, tl, atom, epoch);
    }

    @Test
    void globalMutableStaticsAreBounded() throws IOException {
        Path coreMain = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib");
        StaticCounts c = countGlobalMutableStatics(coreMain);
        System.out.println("STATICS " + c);
        assertTrue(c.volatileFields() >= 20 && c.atomics() >= 2, "検出器が壊れている: " + c);
        assertTrue(c.volatileFields() <= MAX_VOLATILE_STATIC,
                "static volatile が増加: " + c.volatileFields() + " > " + MAX_VOLATILE_STATIC);
        assertTrue(c.threadLocals() <= MAX_THREAD_LOCAL_STATIC,
                "static ThreadLocal が増加: " + c.threadLocals() + " > " + MAX_THREAD_LOCAL_STATIC);
        assertTrue(c.atomics() <= MAX_ATOMIC_STATIC,
                "static Atomic/LongAdder が増加: " + c.atomics() + " > " + MAX_ATOMIC_STATIC);
        assertTrue(c.epochs() <= MAX_EPOCH_STATIC,
                "共有 EPOCH カウンタが増加: " + c.epochs() + " > " + MAX_EPOCH_STATIC);
        // 減らす向きだけ（M4-2b。計画書 §1.9 決定 AG）: 減ったら上限を下げる。1 つずつの理由は StaticStateRatchetTest の表
        assertEquals(new StaticCounts(MAX_VOLATILE_STATIC, MAX_THREAD_LOCAL_STATIC, MAX_ATOMIC_STATIC, MAX_EPOCH_STATIC), c,
                "可変の static が減ったので上限を下げる");
    }

    // ---- 3. パッケージ循環数（SCC） ----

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

    /** MOD のパッケージ循環（:core の循環は {@link PackageCycleRatchetTest} が表 {@code package-cycles.txt} で見る。グラフと SCC もそちらの実装）。 */
    @Test
    void modPackageCyclesDoNotGrow() throws IOException {
        List<TreeSet<String>> modSccs = PackageCycleRatchetTest.cycles(
                PackageCycleRatchetTest.graph(repoRoot().resolve("mod/src/main/java/com/nishiyu/enderframelib")));
        List<String> modBad = checkSccs(modSccs, FROZEN_MOD_SCCS, MAX_MOD_SCC);
        assertTrue(modBad.isEmpty(), "MOD 側のパッケージ循環違反: " + String.join("; ", modBad));
    }

    // ---- 4. :core 境界純度（Minecraft 非依存） ----

    static List<String> checkCorePurity(Path root) throws IOException {
        List<String> violations = new ArrayList<>();
        Path corePkgRoot = root.resolve("core/src/main/java/com/nishiyu/enderframelib");
        for (String forbiddenDir : List.of("client", "server", "content")) {
            if (Files.exists(corePkgRoot.resolve(forbiddenDir))) {
                violations.add(":core に禁止ディレクトリが存在: " + forbiddenDir);
            }
        }
        List<String> forbiddenRefs = List.of(
                "net.minecraft.", "net.neoforged.", "com.mojang.",
                "com.nishiyu.enderframelib.client.", "com.nishiyu.enderframelib.server.",
                "com.nishiyu.enderframelib.network.", "com.nishiyu.enderframelib.gametest.",
                "com.nishiyu.enderframelib.mixin.", "com.nishiyu.enderframelib.content.",
                "java.lang.foreign.", "jdk.incubator", "org.lwjgl.util.harfbuzz");
        for (String moduleRoot : PURE_JAVA_MAIN_ROOTS) {
            Path dir = root.resolve(moduleRoot);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
                String rel = RatchetSupport.rel(root, f);
                for (String ref : forbiddenRefs) {
                    if (ref.equals("java.lang.foreign.") && FFM_MAIN_ROOTS.contains(moduleRoot)) continue;
                    if (code.contains(ref)) violations.add(rel + " -> " + ref);
                }
            }
        }
        Path coreLayerRoot = corePkgRoot.resolve("core");
        Pattern outwardApi = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?com\\.nishiyu\\.enderframelib\\.(?:common\\.|api\\.(?!(?:dom|event)\\.))");
        for (Path f : RatchetSupport.javaFiles(coreLayerRoot)) {
            String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            if (outwardApi.matcher(code).find()) {
                violations.add(RatchetSupport.rel(root, f) + " -> common/api 逆参照");
            }
        }
        return violations;
    }

    @Test
    void coreModuleBoundaryPurity() throws IOException {
        List<String> violations = checkCorePurity(repoRoot());
        assertEquals(List.of(), violations, ":core 境界純度違反（Minecraft・上位層非依存）");
    }

    /**
     * M6b: 書体は純 Java（{@code core.text.font.sfnt}）で読み、塗るので、{@code :core} の本体は LWJGL（FreeType を含む）を
     * 参照しない（決定 CC・CF の依存 0）。M6c ⑤: Vulkan はローダを FFM で呼ぶので、{@code :core-vulkan} の本体も LWJGL を参照しない。
     * LWJGL は {@code :core-lwjgl} だけが持つ。
     */
    @Test
    void coreAndVulkanMainHaveNoLwjgl() throws IOException {
        Path root = repoRoot();
        List<String> violations = new ArrayList<>();
        for (String module : List.of("core", "core-vulkan")) {
            for (Path f : RatchetSupport.javaFiles(root.resolve(module + "/src/main/java"))) {
                String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
                if (code.contains("org.lwjgl")) violations.add(RatchetSupport.rel(root, f));
            }
            String build = Files.readString(root.resolve(module + "/build.gradle"), StandardCharsets.UTF_8);
            assertTrue(!build.contains("api \"org.lwjgl") && !build.contains("implementation \"org.lwjgl") && !build.contains("lwjgl-freetype")
                            && !build.contains("\"org.lwjgl:lwjgl-vulkan"),
                    module + " の公開の依存に LWJGL・FreeType を戻さない");
        }
        assertEquals(List.of(), violations, ":core・:core-vulkan の本体が LWJGL を参照している");
    }

    // ---- 5. プロセス共有の切り替えの表が戻らない（M0 で凍結、M3b-4.31 で型ごと削除） ----

    /**
     * M3b-4.31 で消したプロセス共有の切り替えの表。切り替えは読む所の設定にした: CPU の描画器の比較の基準は {@code SceneRasterizer.Switches}、
     * GPU の描画器は描画器ごとの {@code rectTrees}・{@code boundedLayers}・{@code downsampledBlur}・{@code retainScrollLayers}、ワーカー数は
     * {@code LayoutTaskPool#setWorkerThreads}（起動引数はホストと計測の入口が読む）、段別計測は {@code StageProfiler#enable}。誰も既定値から
     * 変えていなかった切り替え（レイアウトの並列・分割数・行の直列化・矩形の容量・改行の空白・確保量の計測・GPU のスクロール量の丸め・シートの雛形）は
     * 切り替えごと消した。
     */
    static final List<String> M3B431_DELETED_TYPES = List.of("Shortcut", "EngineFlags");

    @Test
    void processSwitchTablesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), M3B431_DELETED_TYPES)) bad.add(root + "/" + hit);
        }
        for (String f : M3B431_DELETED_TYPES) {
            Path src = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/kernel/" + f + ".java");
            if (Files.exists(src)) bad.add("core/kernel/" + f + ".java が戻った");
        }
        assertEquals(List.of(), bad, "プロセス共有の切り替えの表が戻った（切り替えは読む所の設定にする。計画書 §3.4 M3b-4.31）");
    }

    // ---- 6. 新経路のレイアウトは描画だけの群を読まない（M2c） ----

    /** 描画だけの群とその読み手（{@code Style} の補助）。 */
    private static final Pattern PAINT_GROUP_READ = Pattern.compile(
            "\\.(inheritedPaint|visual)\\b|\\b(InheritedPaintStyle|VisualStyle)\\b|\\.(visPx|borderColor|outlineColor|columnRuleColor)\\(");

    static List<String> checkPaintGroupReads(Path dir) throws IOException {
        return checkCodeLines(dir, PAINT_GROUP_READ);
    }

    /** {@code path}（ディレクトリなら配下の .java 全て、ファイルならそれ 1 つ）のコメントでない行のうち {@code p} に当たる行。 */
    static List<String> checkCodeLines(Path path, Pattern p) throws IOException {
        List<String> bad = new ArrayList<>();
        if (!Files.exists(path)) return bad;
        Path base = Files.isDirectory(path) ? path : path.getParent();
        try (var files = Files.walk(path)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".java")).sorted().toList()) {
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i).trim();
                    if (line.startsWith("*") || line.startsWith("//") || line.startsWith("/*")) continue;
                    if (p.matcher(line).find()) bad.add(base.relativize(f) + ":" + (i + 1) + ": " + line);
                }
            }
        }
        return bad;
    }

    @Test
    void fragmentLayoutDoesNotReadPaintOnlyGroups() throws IOException {
        List<String> bad = checkPaintGroupReads(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment"));
        assertEquals(List.of(), bad, "新経路のレイアウトが描画だけの群を読んでいる（M2c）");
    }

    // ---- 7. 新経路はプロセス共有の切り替え・可変状態を読まない（M2c） ----

    /**
     * 新経路のソース（新経路のパッケージと、旧経路と同じパッケージに置いた新経路のクラス。新しく足したクラスはその段のうちにここへ足す）。
     * 描画命令・走査器・描き直す範囲（M3b-4a〜4b）、問い合わせの文脈（M3b-3）、DOM の分割（M5-1〜M5-3a）のクラスは M3b-4c-0 の点検で
     * 入れた。{@code ParserText} は互換の切り替えを読んでいたので外していたが、M3b-4.31 で切り替えを消して入れた。箱 1 つの描画の道具（{@code BoxItemPainter} ほか）は、層の値だけを読むようにした M3b-4c-1a で入れた。
     */
    static final List<String> NEW_PATH_SOURCES = newPathSources();

    private static List<String> newPathSources() {
        String main = "core/src/main/java/com/nishiyu/enderframelib/";
        List<String> out = new ArrayList<>(List.of(
                main + "core/box", main + "core/layout/fragment", main + "core/paint/scene", main + "common/V3Frame.java",
                main + "common/UiHitSupport.java", main + "common/TextEditController.java",
                main + "common/SelectController.java", main + "common/InputFocus.java",
                main + "api/testing", // P8f-8a: 前後の比較（公開 API の読み口だけで組む）
                main + "common/SmoothScrolls.java")); // P8f-8b: 減速して近づけるスクロール（ホイール・アンカー・scroll-behavior: smooth）
        // M4-4a: 1 画面の核とホストのフック、核から分けた役割の部品（3D・DOM を書く口・フレームの予約・入力の途中経過・スクロールの入力）
        for (String c : List.of("EngineView", "ViewHost", "Scene3DWorlds", "DomEdits", "FrameRequests", "InputSessionState", "ScrollInput")) {
            out.add(main + "common/" + c + ".java");
        }
        // M4-4b: 窓のホスト（大きさ・クリップボード・描画ループだけ）と、窓の入力の振り分け
        for (String c : List.of("StandaloneHost", "InputRouter")) out.add(main + "common/" + c + ".java");
        out.add(main + "common/LogicLoop.java"); // M3f-6: 1 つのビューの論理のスレッド（ホストが渡す実行器で仕事を順に動かす）
        // M5-4 ⑤: 宣言的 3D の同期（台帳が名指しした親の下だけを探す）
        out.add(main + "common/Scene3DDomSync.java");
        // M4-5a: 描画の側へ渡すスクロール量の不変の写しと、両方の側が読む口
        for (String c : List.of("ScrollOffsets", "ScrollPositions")) out.add(main + "core/layout/model/" + c + ".java");
        // M4-5b: 3D のワールドの不変の写しとフレームの組
        for (String c : List.of("Scene3DSnapshot", "Scene3DSnapshots")) out.add(main + "core/scene3d/" + c + ".java");
        // M5-8a: カスケードを役割で分けた部品（継承は型付きの群で渡し、文字列の経路と ThreadLocal<ShareCache> を消した）
        for (String c : List.of("StyleResolver", "CascadeState", "LogicalProperties", "StyleFinalizer", "VarResolver", "ViewportUnits")) {
            out.add(main + "core/css/" + c + ".java");
        }
        // M5-8b: 宣言を解析のときに型付きにした値・解析のときのショートハンドの展開・算出値の字句の置き換え（要素ごとの展開 ShorthandPlan を消した）
        for (String c : List.of("SpecifiedValue", "Shorthands", "UnitText", "StyleTable", "CompiledDeclarations", "DeclarationMemo")) {
            out.add(main + "core/css/" + c + ".java");
        }
        // M5-10: 継承し直しの手がかり（親の継承する値だけが変わった要素は継承する群だけを作り直す）
        out.add(main + "core/css/InheritanceRecipe.java");
        out.add(main + "core/css/StyleMotionLog.java"); // M3d-6
        out.add(main + "core/css/TransformOrigin.java"); // P8: キーワードの軸（transform-origin: top）
        out.add(main + "core/css/RuleSet.java"); // M3f-2: 規則の不変の集合と派生
        out.add(main + "core/css/InlineDeclarations.java"); // M3f-2: style 属性を解いた宣言の組（字句で引く）
        out.add(main + "core/css/MatchedRules.java"); // M3f-4: 照合の結果（カスケードの入力。同じ結果の要素は算出スタイルを共有する）
        // M3d-4: GPU の平坦な記録の表（以前の kernel.gpu.PropertyTrees と GpuTreeStore。決定 BL）
        out.add(main + "core/kernel/gpu/GpuRecords.java");
        out.add(main + "core/paint/gpu/GpuRecordStore.java");
        for (String c : List.of("SceneTraversal", "WalkBox", "WalkSupport", "WalkAnchor", "WalkPoses", "ItemComposer", "OverlayOps",
                "HostContentCollector", "LayerOps", "OpList", "SceneWalker", "SceneDamage", "SceneSource", "FrameDamage",
                "BoxItemPainter", "BoxDecorationPainter", "BoxDecorations", "ControlPainter", "TextRunPainter", "PaintSupport", "ItemProps",
                "PaintBounds", "BoxAnimation", "RenderFrame", "PreparedFrame", "ExcludedNodes",
                "LayerContext", "Painter", "OutsideSceneRecord", "BackdropRecord", "WalkMotion", "LayerFrames", "StyleMotion")) {
            out.add(main + "core/paint/" + c + ".java");
        }
        for (String c : List.of("DeclarativeBindings", "InteractionChains", "ReactiveDomBinder", "StateFlags", "StyleInvalidation", "TemplateDeps",
                "node/CssomView", "node/DocumentLink", "node/NodeBuild", "node/NodeRare", "node/HtmlCSSStyleDeclaration", "node/HtmlDOMTokenList", "node/NodeAttributes", "node/NodeEvents",
                "node/NodeIds", "node/NodeNumbering", "node/NodeText", "node/SelectorIndex", "node/TopLayerOps", "node/TreeOps",
                "parser/ActiveFormatting", "parser/BodyMode", "parser/ParserText", "parser/TableModes", "parser/TagSets", "parser/TreeBuilder")) {
            out.add(main + "core/dom/" + c + ".java");
        }
        // M5-5: 文字の測定の記憶（書体が持つ TextMemo）と、旧 TextShaper から移した空白の処理。書体の登録（core/text/font の
        // SystemFonts・WebFonts・FontFaceRules）はプロセスの書体の一覧なので入れない
        // M3b-4.28: GPU と CPU の描画器が共に回す走査と図形への分解（切り替えは作るときに受け取り、プロセス共有の切り替えを読まない）と GPU の画布
        // M3b-4.29: 描画側が読む項目の口（PaintItem）と、描画器の種類ごとの塗り（項目ごとの覚えと切り替えを消した）
        out.add(main + "core/paint/model/PaintItem.java");
        // M3b-4.30c: 鍵と部品の番号（値の項目から移した）・描く項目の書体の指定（DisplayItemFonts を改名）・ホストの中身の値
        for (String c : List.of("model/PaintKeys", "model/PaintParts", "ItemFonts", "model/HostContent")) out.add(main + "core/paint/" + c + ".java");
        for (String c : List.of("software/SceneRasterizer", "software/ItemClips", "software/ScrollRetain", "gpu/GpuCanvas", "software/TextRaster",
                "software/ItemRaster")) {
            out.add(main + "core/paint/" + c + ".java");
        }
        // M3e-1: 描画の素因数の診断の口（状態は OFF と ON の 2 つ。描画器ごと）
        out.add(main + "core/paint/software/RasterProbe.java");
        out.add(main + "core/paint/software/Ring.java");
        // M3e-7（決定 BQ）: 動く項目の今の範囲を足す走査の受け手と、GPU の描画器の範囲の鋏
        out.add(main + "core/paint/MotionDamage.java");
        // M3g-3: CPU の描画器の保つ層（層ごとの範囲・保つ層と段の画素・合成の画素の処理）
        out.add(main + "core/paint/LayerDamage.java");
        for (String c : List.of("RetainedLayers", "LayerComposite")) out.add(main + "core/paint/software/" + c + ".java");
        // M3g の保持ヒープの第一段（再編の前の旧 M3g-4）: 段の画素を描いた範囲の大きさで持つ部品（作業用の画素 1 枚に描いて移す）
        out.add(main + "core/paint/software/RetainedSegments.java");
        // M3g-4（決定 CO）: 確保しない整数の混合・作業用の画素を使い回すぼかし（大きな σ は縮めた格子）・多段の勾配を束ねた表
        for (String c : List.of("PixelBlend", "Blur", "FilterScratch", "GradientRamp")) out.add(main + "core/paint/software/" + c + ".java");
        // M3g-5（決定 CM・CN）: 保つ画素の疎なタイルの面・層を描く作業用の画素の貸し出し・費用で決める層の昇格
        for (String c : List.of("TileSurface", "LayerScratch")) out.add(main + "core/paint/software/" + c + ".java");
        out.add(main + "core/paint/scene/LayerCost.java");
        // M3g-6（決定 CO ④）: 段と層を画面の 64×64 のタイルごとに L1 の作業用の画素の上で重ねる合成（バリアは 1 フレームに 1 つ）
        out.add(main + "core/paint/software/TileCompositor.java");
        // M3g-10: 保つ層の簿記と置き場の口（CPU の疎なタイル・GPU のテクスチャ）と、GPU の描画器から分けたスクロールの保持層
        out.add(main + "core/paint/port/LayerStore.java");
        out.add(main + "core/paint/software/CpuLayerStore.java");
        out.add(main + "core/css/WillChange.java"); // M3g-11
        for (String c : List.of("GpuRetainedLayers", "GpuScrollLayers")) out.add(main + "core/paint/gpu/" + c + ".java");
        // M3g-7: 走っている変形・不透明度の補間の重ねの文脈（論理の側の補間の表が作り、台帳 MOTION で箱の木へ届ける不変の集合）
        out.add(main + "core/box/StackingMotion.java");
        out.add(main + "core/paint/gpu/GpuDamagePass.java");
        // M3e-8: 描き直す範囲を互いに重ならない鋏の塊にまとめる部品
        out.add(main + "core/paint/model/ScissorSet.java");
        // M6f ⑩（決定 BK）: :has() の持ち主・capitalize の語の続きが台帳の節から届く節
        out.add(main + "core/box/NonLocalReach.java");
        // M6g ⑤⑥（決定 BO）: data: の URI の唯一の復号の口（復号の前に長さで断る）と、画像のローカルのファイルの線引き
        out.add(main + "core/net/DataUri.java");
        out.add(main + "core/paint/resource/LocalFiles.java");
        // M6e: 動画の復号の口（公開 SPI・内側の口・写す橋）と、口の無い環境の画
        for (String c : List.of("api/spi/VideoDecoder", "api/spi/VideoStream", "core/media/VideoSource", "core/media/VideoFeed",
                "core/media/VideoPlayer", "core/paint/resource/VideoPlaceholder", "common/VideoDecoderBridge")) {
            out.add(main + c + ".java");
        }
        // M6i ②: 純 Java の分離器（MP4・WebM・MP3・範囲取得・AVCC → Annex B）と YUV → ARGB
        out.add(main + "core/media/demux");
        out.add(main + "core/media/os"); // M6i ③: OS のデコーダと口 NativeCall・同期の管
        out.add(main + "core/media/YuvToArgb.java");
        out.add(main + "core/media/MediaControls.java"); // M6i ⑤: 要素の再生の操作の表
        // M6i（単体アプリの動画）: 音の出口の口と 1 本の再生の音の流し方・JDK の音の出口・FFM で OS を呼ぶデスクトップのモジュール
        for (String c : List.of("core/media/AudioSink", "core/media/VideoAudio", "common/JavaSoundSink", "common/ViewerPage")) out.add(main + c + ".java");
        out.add("core-desktop/src/main/java/com/nishiyu/enderframelib/desktop");
        // M6c ③: GL の描画器を口 GlApi 越しに呼ぶ形にし、役割で分けた部品と、LWJGL のモジュールの口の実装・GLFW のコンテキスト
        for (String c : List.of("Gl", "GlApi", "GlPlatform", "GlSurface", "GlTexture", "GlProgram", "GlHostState", "GlRenderBackend")) {
            out.add("core-gl/src/main/java/com/nishiyu/enderframelib/core/paint/gl/" + c + ".java");
        }
        out.add("core-lwjgl/src/main/java/com/nishiyu/enderframelib/core/paint/gl/lwjgl");
        // M6c ⑤: Vulkan を FFM で呼ぶ形にし、役割で分けた部品（生成物の VkFunctions・VkStructs・VkConst を含む）
        out.add("core-vulkan/src/main/java/com/nishiyu/enderframelib/core/paint/vulkan");
        // M6c ①: 窓の口（窓の系・窓・描画先・出来事）とビューを窓に出す部品、単体ビューア、GLFW の窓の系
        for (String c : List.of("WindowSystem", "PlatformWindow", "PresentTarget", "SoftwarePresent", "WindowEvents", "WindowSpec", "WindowedView",
                "WindowApp", "StandaloneViewer", "CursorShape", "WindowControls", "WindowState")) {
            out.add(main + "common/" + c + ".java"); // CursorShape: M6c ② のポインタの形。WindowControls・WindowState: M6c ② の頁から窓を操作する口
        }
        out.add("core-lwjgl/src/main/java/com/nishiyu/enderframelib/common/glfw");
        out.add(main + "core/dom/node/MediaElementOps.java");
        out.add(main + "core/text/model");
        for (String c : List.of("WhiteSpaceProcessing", "BidiText", "LineBreaker", "font/OutlineFontFace")) {
            out.add(main + "core/text/" + c + ".java");
        }
        // M5-9: 1,000 行超のクラスを役割で分けた部品（色の解釈・Canvas・シェーダーの源）
        for (String c : List.of("ColorFunctions", "ColorSpaces", "ColorValue", "ColorSpace")) out.add(main + "core/css/" + c + ".java");
        for (String c : List.of("CanvasText", "CanvasCompositor", "CanvasImages", "CanvasState")) out.add(main + "core/raster/canvas/" + c + ".java");
        for (String c : List.of("LayerShaderSources", "Scene3DShaderSources")) out.add(main + "core/kernel/gpu/shader/" + c + ".java");
        // M3f-9b: MOD のセッションが確定するフレームと、確定のときに組むキャレットの重ね描きと、HUD・追跡表示の論理の側（実行器の設定 ClientLogicThreads は
        // ホストの設定の static で、MOD の static の表 mod-static-state-classification.txt が見張る）
        for (String c : List.of("SessionFrame", "SessionEditOverlay", "HudLogic", "McGlyphAdvances", "gui/ScreenThreads")) out.add("mod/src/main/java/com/nishiyu/enderframelib/client/" + c + ".java");
        // M6b: 純 Java の書体（sfnt の読み手・輪郭・塗り・縦の軽い合わせ）と、カラー字形の記憶
        out.add(main + "core/text/font/sfnt");
        out.add(main + "core/text/font/ColorGlyphs.java");
        return List.copyOf(out);
    }

    /**
     * 近道・切り分けの切り替え（{@code Shortcut}・{@code EngineFlags}・文脈の {@code ContextFlags} とその読み口 {@code ctx.flags()}・{@code EngineContext.current().flags()}）・
     * {@code static volatile}・{@code ThreadLocal}。描画命令の {@code flags()}（座標の基準の印）は切り替えではないので数えない。
     */
    private static final Pattern PROCESS_SWITCH_READ = Pattern.compile(
            "\\b(Shortcut|EngineFlags|ContextFlags|ThreadLocal)\\b|\\bstatic\\s+volatile\\b|parentRelativeSource|\\b(ctx|context|current\\(\\))\\.flags\\(\\)");

    @Test
    void newPathDoesNotReadProcessSwitches() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String s : NEW_PATH_SOURCES) {
            Path p = repoRoot().resolve(s);
            assertTrue(Files.exists(p), "新経路のソースが無い: " + s);
            bad.addAll(checkCodeLines(p, PROCESS_SWITCH_READ));
        }
        assertEquals(List.of(), bad, "新経路がプロセス共有の切り替え・可変状態を読んでいる（計画書 §5-4。状態は 1 ビューに閉じる）");
    }

    // ---- 7b. 描画は DOM を読まない（M3b-1・決定 F。計画書 §3.4） ----

    /**
     * DOM の節の属性・文字・状態の規則の照合を読む式（{@code HtmlNode} の欄・メソッド名で見る。表示項目の {@code text()} などと
     * 区別できない {@code .text} の欄は、描画用の木が節の文字を持つので数えない）。
     */
    static final Pattern DOM_VALUE_READ = Pattern.compile(
            "\\.attrs\\b(?!\\s*\\()|\\b(getAttribute|getAttributeOr|attributeCount|attributeName|attributeValue|attributesCopy|hasAttribute"
                    + "|getAttributeNames|getTextContent|hasEventAttributes|getDataset"
                    + "|hasInteractiveRules|interactiveMask)\\s*\\(");

    @Test
    void paintDoesNotReadDomValues() throws IOException {
        List<String> bad = checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint"), DOM_VALUE_READ);
        assertEquals(List.of(), bad, "描画が DOM の値を読んでいる（M3b-1・決定 F。描画が読む値は箱の木が BoxNode.values に写す）");
    }

    // ---- 検査器自身の検証 ----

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

        RatchetSupport.withTempSources(Map.of("Paint.java",
                "class Paint {\n  String a(PaintBox b) { return b.node().attrs.get(\"title\"); }\n  /** node.attrs は注釈 */\n"
                        + "  String b(HtmlNode n) { return n.getTextContent(); }\n  Map<String, String> c(ItemProps p) { return p.attrs(); }\n"
                        + "  String d(PaintBox b) { return b.values().attr(\"title\"); }\n"
                        + "  boolean e(HtmlNode n, StyleSheet s) { return StyleResolver.hasInteractiveRules(n, s); }\n}"),
                dir -> assertEquals(3, checkCodeLines(dir, DOM_VALUE_READ).size(), "DOM の値を読む行は 3 行"));
    }
    // ---- 8. 旧レイアウト経路の型が戻らない（M2c-3 の完了ゲート。計画書 §3.2） ----

    /** M2c-3 で消した旧レイアウト経路の型。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> LEGACY_PATH_TYPES = List.of(
            "LayoutBox", "MeasureMemo", "PlacementMemo", "PlacementDeps", "LayoutReads", "MeasureReads", "ReadKind",
            "PaintStamps", "PartialBuild", "ChildWindow", "ChangeReads", "ReusableTable", "FragmentProjection", "EnginePath",
            "RenderPipeline", "RenderTreeBuilder", "InPlaceRelayout", "RepositionPass", "TextChanges", "DisplayListBuilder",
            "FragmentPaint", "PaintOrder", "InkBounds", "InkState", "PaintDescent", "ILayoutBoxRenderer", "BlockLayoutEngine",
            "FlexLayoutEngine", "GridLayoutEngine", "TableLayoutEngine", "VerticalWritingEngine", "HorizontalReturnEngine",
            "LayoutEngine", "LayoutContext", "BoxTreeBuilder", "BoxMeasurer", "LineBuilder", "FlowBuilder", "AnchorPositioning",
            "ScrollExtentCalc", "MulticolLayout", "ContextFlags", "FenwickVirtualList");

    static List<String> checkLegacyTypes(Path base) throws IOException {
        return checkTypeNames(base, LEGACY_PATH_TYPES);
    }

    static List<String> checkTypeNames(Path base, List<String> names) throws IOException {
        Pattern p = Pattern.compile("\\b(" + String.join("|", names) + ")\\b");
        List<String> bad = new ArrayList<>();
        if (!Files.isDirectory(base)) return bad;
        for (Path f : RatchetSupport.javaFiles(base)) {
            Matcher m = p.matcher(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
            if (m.find()) bad.add(base.relativize(f).toString().replace('\\', '/') + ": " + m.group(1));
        }
        return bad;
    }

    /**
     * M6e・M6g ⑦: エンジンのモジュール（{@code :mod} を除く）は、ネイティブの橋（JNA）・外部のプログラムの起動・
     * ローカルの HTTP サーバーを持たない。動画の DLL・ループバックの中継・yt-dlp は MOD の実装（{@code client.media}）だけにあり、
     * エンジンは復号の口 {@code api.spi.VideoDecoder} だけを読む（計画書 §3.8 M6e）。注釈と文字列は数えない。
     */
    static final Pattern NATIVE_BRIDGE_OR_PROCESS = Pattern.compile(
            "\\bcom\\s*\\.\\s*sun\\s*\\.\\s*(jna|net\\s*\\.\\s*httpserver)\\b|\\bProcessBuilder\\b|\\bRuntime\\s*\\.\\s*getRuntime\\s*\\(\\s*\\)\\s*\\.\\s*exec\\b");

    static List<String> nativeBridgeOrProcessUses(Path base) throws IOException {
        List<String> bad = new ArrayList<>();
        if (!Files.isDirectory(base)) return bad;
        for (Path f : RatchetSupport.javaFiles(base)) {
            Matcher m = NATIVE_BRIDGE_OR_PROCESS.matcher(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
            if (m.find()) bad.add(base.relativize(f).toString().replace('\\', '/') + ": " + m.group());
        }
        return bad;
    }

    @Test
    void engineModulesHaveNoNativeBridgeProcessesOrHttpServer() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            if (root.startsWith("mod/")) continue;
            bad.addAll(nativeBridgeOrProcessUses(repoRoot().resolve(root)));
        }
        assertEquals(List.of(), bad, ":core 系に JNA・ProcessBuilder・Runtime.exec・jdk.httpserver が戻った（動画の DLL・中継・yt-dlp は MOD の実装だけ。M6e）");
    }

    /** MOD もエンジンのモジュールもネイティブのライブラリを同梱せず、MOD は HTTP のサーバーを持たない（動画は OS のデコーダ。M6i ④）。 */
    @Test
    void noModuleBundlesNativeLibrariesAndTheModRunsNoHttpServer() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String module : List.of("core", "core-gl", "core-vulkan", "core-lwjgl", "core-desktop", "mod")) {
            Path res = repoRoot().resolve(module + "/src/main/resources");
            if (!Files.isDirectory(res)) continue;
            try (var files = Files.walk(res)) {
                files.filter(Files::isRegularFile).map(p -> res.relativize(p).toString().replace('\\', '/'))
                        .filter(p -> p.matches("(?i).*\\.(dll|so|dylib|jnilib)(\\.\\d+)*$")).forEach(p -> bad.add(module + ": " + p));
            }
        }
        for (Path f : RatchetSupport.javaFiles(repoRoot().resolve("mod/src/main/java"))) {
            if (RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false).contains("com.sun.net.httpserver")) {
                bad.add("mod: " + f.getFileName() + " が jdk.httpserver を使う");
            }
        }
        assertEquals(List.of(), bad, "同梱のネイティブ・MOD の HTTP サーバーが戻った（動画は Java の分離器と OS のデコーダ。lunex_video.dll と中継は M6i ④ で消した）");
    }

    @Test
    void nativeBridgeGuardCatchesEachForm() throws IOException {
        Path dir = Files.createTempDirectory("m6e-guard");
        try {
            Files.writeString(dir.resolve("A.java"), "import com.sun.jna.Native; class A {}");
            Files.writeString(dir.resolve("B.java"), "class B { void f() throws Exception { new ProcessBuilder(\"x\").start(); } }");
            Files.writeString(dir.resolve("C.java"), "class C { void f() throws Exception { Runtime.getRuntime().exec(\"x\"); } }");
            Files.writeString(dir.resolve("D.java"), "import com.sun.net.httpserver.HttpServer; class D {}");
            Files.writeString(dir.resolve("E.java"), "/** com.sun.jna は MOD だけ */ class E { String s = \"ProcessBuilder\"; }");
            List<String> found = nativeBridgeOrProcessUses(dir);
            assertEquals(4, found.size(), found.toString());
            assertTrue(found.stream().noneMatch(f -> f.startsWith("E.java")), "注釈と文字列は数えない");
        } finally {
            for (Path f : RatchetSupport.javaFiles(dir)) Files.delete(f);
            Files.delete(dir);
        }
    }

    @Test
    void legacyLayoutPathTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkLegacyTypes(repoRoot().resolve(root)));
        assertEquals(List.of(), bad, "旧レイアウト経路の型が戻った（M2c-3 で消した。計画書 §3.2）");
    }

    // ---- 9. MOD の旧レンダラが戻らない（M3a の完了ゲート。計画書 §3.3） ----

    /** M3a で消した MOD の旧レンダラの型と、旧レンダラへ切り替える設定。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> LEGACY_MOD_RENDERER_TYPES = List.of(
            "DisplayItemDrawer", "LayerCompositor", "WebSdfShader", "TextElementRenderer", "OutlineTextRenderer",
            "BackgroundRenderer", "ControlElementRenderer", "MediaElementRenderer", "RoundedRectRasterizer", "RasterTextures",
            "CoreGpuSurface", "McMediaImages", "useCoreBackend", "useSdfShader");

    @Test
    void legacyModRendererStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : List.of("mod/src/main/java", "mod/src/test/java", "core/src/main/java")) {
            bad.addAll(checkTypeNames(repoRoot().resolve(root), LEGACY_MOD_RENDERER_TYPES));
        }
        assertEquals(List.of(), bad, "MOD の旧レンダラが戻った（M3a で消した。面はコアの描画だけが描く。計画書 §3.3）");
    }

    /** M3b-2 で消した描画用の木と平坦な層別断片の型。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> M3B2_DELETED_TYPES = List.of(
            "PaintTreeBuilder", "PaintNode", "PaintView", "TreeRun", "StickyOffset", "AnchorFollow",
            "TreePainter", "TreeStacking", "FragSeq");

    /** M3b-3 で消した旧問い合わせ型（当たり判定・互換アダプタ・旧抽象木）。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> M3B3_DELETED_TYPES = List.of(
            "HitTestIndex", "PaintBox", "PaintRun", "SceneBox", "UIHitResult");

    /** M3b-4b-4a で走査器（{@code SceneWalker}）と {@code SceneDamage} に置き換えて消した描画の駆動・差分の型。 */
    static final List<String> M3B4B4A_DELETED_TYPES = List.of(
            "PaintSceneDriver", "RetainRanges", "RangeBounds", "DamagePlanner", "ReplayKeys");

    /** M3b-4.24b で走査器がシーンを直接たどるようにして消した、一時アダプタ・描画器の準備の列・列の階層の型。 */
    static final List<String> M3B424B_DELETED_TYPES = List.of(
            "SceneDisplayListAdapter", "SceneAdapterBox", "SceneAdapterSupport", "OpComposer", "ItemSink", "FrameComposer", "FrameStructure");

    @Test
    void legacyPaintTreeTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B2_DELETED_TYPES));
        assertEquals(List.of(), bad, "M3b-2 で消した描画用の木・TreePainter・FragSeq が戻った（計画書 §3.4）");
    }

    // ---- 10. DOM の木の形を写した番号の表が戻らない（M5-1。計画書 §3.7） ----

    /**
     * M5-1 で消した、DOM の木の形（親・子・兄弟）とタグ・id・Bloom をオフヒープの列に写して子の並びと二重に同期していた型。
     * 番号は {@code NodeIds}（番号と世代だけ）、木の形の正本は子の並び、セレクタの足切りは {@code SelectorIndex}。
     */
    static final List<String> LEGACY_DOM_ARENA_TYPES = List.of("DocumentArena");

    @Test
    void domArenaCopyStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), LEGACY_DOM_ARENA_TYPES));
        assertEquals(List.of(), bad, "DOM の木を写した番号の表が戻った（M5-1 で消した。計画書 §3.7）");
    }

    /**
     * 節の欄（属性の表・子の並び・親・文字・文書・印・重ね先）は {@code core.dom.node} の中だけが触り、外は読む口と構築の口を通す
     * （M5-4 ①。表現を替えられるようにするため）。公開の欄は不変の {@code nodeType}・{@code tag} だけ。
     */
    @Test
    void domNodeFieldsStayHidden() {
        List<String> exposed = new ArrayList<>();
        for (Class<?> c = com.nishiyu.enderframelib.core.dom.node.HtmlElement.class; c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                int m = f.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(m) || !java.lang.reflect.Modifier.isPublic(m)) continue;
                if (java.lang.reflect.Modifier.isFinal(m) && Set.of("nodeType", "tag").contains(f.getName())) continue;
                exposed.add(c.getSimpleName() + "#" + f.getName());
            }
        }
        assertEquals(List.of(), exposed, "節の欄が公開に戻った（M5-4 ①。読む口・構築の口を通す。計画書 §3.7）");
    }

    // ---- 9c. 1 つの子しか継がない上位クラスで行数を合わせない（M5-3b。計画書 §1.4 決定 L） ----

    /**
     * 1 つの子しか継がない抽象の上位クラスを許す型と理由。生成物の {@code Css} の群は静的メソッドだけの鎖で、インスタンスを作らず
     * （{@code import static ...style.Css.*} の入口を 1 つにするため。scripts/GenTypedCss.java）、欄も {@code self()} の下向きのキャストも無い。
     */
    static final Map<String, String> SINGLE_CHILD_SUPERCLASS_ALLOWED = Map.of(
            "BoxProperties", "生成物の静的メソッドの群（Css の鎖）", "BorderProperties", "生成物の静的メソッドの群（Css の鎖）",
            "VisualProperties", "生成物の静的メソッドの群（Css の鎖）", "FlexGridProperties", "生成物の静的メソッドの群（Css の鎖）",
            "TextProperties", "生成物の静的メソッドの群（Css の鎖）", "OtherProperties", "生成物の静的メソッドの群（Css の鎖）");

    private static final Pattern ABSTRACT_CLASS = Pattern.compile("\\babstract\\s+(?:static\\s+)?(?:sealed\\s+|non-sealed\\s+)?class\\s+(\\w+)");
    private static final Pattern EXTENDS_TYPE = Pattern.compile("\\bextends\\s+((?:\\w+\\.)*\\w+)");
    private static final Pattern ANONYMOUS_SUBCLASS = Pattern.compile("\\bnew\\s+(\\w+)\\s*(?:<[^>]*>)?\\s*\\([^;{]*?\\)\\s*\\{");

    /** 抽象の上位クラスのうち、継ぐ型（名前のある子と匿名の子）がちょうど 1 つのもの（{@code 型名 ← 子}）。源は注釈と文字列を除いた本文。 */
    static List<String> singleChildSuperclasses(Map<String, String> codeByFile) {
        Map<String, String> abstracts = new TreeMap<>();
        for (var e : codeByFile.entrySet()) {
            Matcher m = ABSTRACT_CLASS.matcher(e.getValue());
            while (m.find()) abstracts.put(m.group(1), e.getKey());
        }
        Map<String, List<String>> children = new TreeMap<>();
        for (var e : codeByFile.entrySet()) {
            String file = e.getKey().substring(e.getKey().lastIndexOf('/') + 1);
            for (Pattern p : List.of(EXTENDS_TYPE, ANONYMOUS_SUBCLASS)) {
                Matcher m = p.matcher(e.getValue());
                while (m.find()) {
                    String name = m.group(1).substring(m.group(1).lastIndexOf('.') + 1);
                    if (abstracts.containsKey(name)) children.computeIfAbsent(name, k -> new ArrayList<>()).add(file);
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (var e : children.entrySet()) if (e.getValue().size() == 1) out.add(e.getKey() + " ← " + e.getValue().get(0));
        return out;
    }

    /**
     * M5-3b: 行数を合わせるために 1 つの子しか継がない上位クラスを挟まない（決定 L。{@code NodeState} ← {@code HtmlNode} ←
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

    // ---- 10a. Minecraft のサーバー同期の状態はコアに無い（M4-1。計画書 §3.6） ----

    /**
     * M4-1 で {@code UiView} から MOD の {@code SessionContext} へ移した、Minecraft のサーバー同期の状態と口（サーバー所有か・ヘッドレスか・
     * 受けた木の要約・同期要求の間隔・画面の大きさを誰が決めるか・ホストの上書きのフック・再同期の木の採用）。コアのビューは文書を入れる
     * {@code installDocument} と、ホストが中身を差し替えた文書を組み直す {@code reloadDocumentInPlace} だけを持つ。
     */
    static final Pattern MINECRAFT_SYNC_STATE = Pattern.compile(
            "\\b(serverManaged|ServerManaged|headlessState|HeadlessState|lastSyncRequestTime|shouldRequestSync|domHash|DomHash"
                    + "|explicitSize|ExplicitSize|applyOverrides|ServerTreeAdoption|setRequested|isRequested)\\b");

    @Test
    void minecraftSyncStateStaysOutOfCore() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), MINECRAFT_SYNC_STATE)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "Minecraft のサーバー同期の状態がコアに戻った（MOD の SessionContext が持つ。計画書 §3.6 M4-1）");
    }

    // ---- 10c. テキスト欄の編集は 1 つの部品（M4-3a。計画書 §3.6） ----

    /**
     * M4-3a で消した、MOD だけのテキスト欄の編集（Minecraft の隠した入力欄 {@code EditBox} を包んだ {@code WebTextInputHost}・
     * textarea 用の {@code TextareaEditor} とその状態 {@code TextEditState}・ビューの描画 ID ごとのキャレットとスクロールの表）。
     * スタンドアロンと MOD はどちらも {@code TextEditController}（{@code UiInput#textEdit()}）で編集する。
     */
    static final List<String> M4_3A_DELETED_TYPES = List.of("WebTextInputHost", "TextareaEditor", "TextEditState",
            "WebFocusNavigator", "WebSelectDropdownWidget"); // M4-3b: フォーカスの移動と select の一覧も 1 つの部品（InputFocus・SelectController）

    @Test
    void textEditingHasOneImplementation() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M4_3A_DELETED_TYPES));
        // M4-3b: MOD は select の一覧とフォーカスの規則を直接持たない（SelectController・InputFocus を通す）
        for (String hit : checkCodeLines(repoRoot().resolve("mod/src/main/java"), Pattern.compile("\\bEditBox\\b|\\bSelectPopup\\b|\\bUiFocus\\."))) bad.add("mod/" + hit);
        for (String hit : checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/common"),
                Pattern.compile("\\b(inputScrollOffsets|textareaCursorIndex|textareaScrollRow|clearTextEditState|activeInputText)\\b"))) {
            bad.add("core/common/" + hit);
        }
        assertEquals(List.of(), bad, "テキスト欄の編集の別の実装が戻った（TextEditController だけで編集する。計画書 §3.6 M4-3a）");
    }

    // ---- 10d. ホストはビューを継がずに持つ（M4-4a。計画書 §3.6） ----

    /**
     * M4-4a で消した、ホストが継いでフックを上書きしていたビュー {@code UiView}。1 画面の核は {@code EngineView}（final）で、ホスト
     * （MOD の {@code SessionContext}・{@code StandaloneHost}）はそれを持ち、事情は {@code ViewHost} で渡す。MOD の画面だけが使う状態
     * （編集中の入力欄の ID・範囲選択・テンプレート変数の更新の記録）はコアのビューに置かない（MOD の {@code SessionInput}・{@code SessionContext}）。
     */
    static final Pattern MOD_ONLY_VIEW_STATE = Pattern.compile(
            "\\b(activeInputId|activeInputBaseId|setActiveInputId|activateInput|isFocusedBase|envLastUpdate|envUsedKeys|envApplied)\\b");

    @Test
    void hostsHoldTheViewInsteadOfExtendingIt() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("UiView")));
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), MOD_ONLY_VIEW_STATE)) bad.add(root + "/" + hit);
        }
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), Pattern.compile("\\bextends\\s+EngineView\\b"))) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "ビューを継ぐホストか、MOD だけの状態がコアのビューに戻った（ホストは EngineView を持ち ViewHost を渡す。計画書 §3.6 M4-4a）");
    }

    // ---- 10e. 窓のホストは入力の状態を持たない（M4-4b。計画書 §3.6） ----

    /**
     * M4-4b で {@code StandaloneView} から入力の振り分け {@code InputRouter}（{@code UiInput#router()}）へ移した、窓の入力の状態と規則（押下中のボタン・
     * 一覧が使った押下の解放・{@code data-orbit} のドラッグ・要素インスペクタ・ポインタの位置・リンクの受け皿）と、それが直接使っていた入力の部品と
     * 3D のカメラの操作。窓のホスト {@code StandaloneHost} は大きさ・クリップボード・描画ループだけを持ち、入力は {@code InputRouter} へ渡す。
     */
    static final Pattern HOST_INPUT_STATE = Pattern.compile(
            "\\b(SelectController|TextEditController|InputFocus|ScrollInput|SmoothScrolls|Scene3DWorld|CameraOrbit|ElementInspector|ClickSink"
                    + "|mouseDown|otherButton|swallowRelease|orbitWorld|inspector|mouseX|mouseY|navigation|linkSink)\\b");

    @Test
    void standaloneHostHoldsNoInputState() throws IOException {
        Path host = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/common/StandaloneHost.java");
        String code = RatchetSupport.stripCommentsAndStrings(Files.readString(host, StandardCharsets.UTF_8), false);
        List<String> bad = new ArrayList<>();
        Matcher m = HOST_INPUT_STATE.matcher(code);
        while (m.find()) bad.add(m.group(1));
        assertEquals(List.of(), bad, "窓のホストが入力の状態か入力の部品を直接持った（InputRouter へ渡す。計画書 §3.6 M4-4b）");
    }

    // ---- 10f. 描画の側はフレームの値だけを読む（M4-5a。計画書 §3.6） ----

    /**
     * 論理の側（ビュー・レイアウト・入力）が書き換える状態の型。描画の側（{@code core.paint}・core-gl・core-vulkan）はこれらを読まず、
     * {@code EngineView#renderFrame} が作る不変のフレームの値（シーン・スクロール量の写し {@code ScrollOffsets}・平行移動の写し・重ね描き）
     * だけを読む。以前はフレームの動的な値がビューのライブの {@code ScrollState} を持ち、描画器がフレームごとにそれを写していた。
     * 3D のワールドも、論理の側が変形を解いて作る不変の写し {@code Scene3DSnapshot}（{@code SceneSource#scene3d}）だけを読む（M4-5b。以前は
     * ホストが渡すライブのワールドの引き当てを読み、描画器がワールドの変形を解いてカメラの縦横比を書き込んでいた）。
     */
    static final List<String> LOGIC_SIDE_STATE_TYPES = List.of("ScrollState", "EngineView", "InteractionState", "UiTimers", "ChangeLedger",
            "LayoutCache", "V3Frame", "SmoothScrolls", "DomEdits", "FrameRequests", "ViewHost", "UiInput", "Scene3DWorlds", "BoxLayoutQuery",
            // M4-5b: 3D のワールドは写し Scene3DSnapshot（SceneSource#scene3d）で読み、ライブのワールドとその部品は読まない
            "Scene3DWorld", "Scene3DArena", "Transform3DSystem", "MaterialPool", "GeometryPool");

    @Test
    void drawSideReadsOnlyTheFrameValues() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : List.of("core/src/main/java/com/nishiyu/enderframelib/core/paint", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), LOGIC_SIDE_STATE_TYPES)) bad.add(root + "/" + hit);
        }
        for (Class<?> c : List.of(com.nishiyu.enderframelib.core.paint.RenderFrame.class, com.nishiyu.enderframelib.core.paint.SceneSource.class,
                com.nishiyu.enderframelib.core.paint.scene.PropertyTrees.class, com.nishiyu.enderframelib.core.paint.scene.ScrollTree.class,
                com.nishiyu.enderframelib.core.paint.scene.TransformTree.class, com.nishiyu.enderframelib.core.paint.scene.MotionFrame.class,
                com.nishiyu.enderframelib.core.paint.scene.MotionCurve.class)) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (LOGIC_SIDE_STATE_TYPES.contains(f.getType().getSimpleName())) bad.add(c.getSimpleName() + "#" + f.getName() + ": " + f.getType().getSimpleName());
            }
        }
        assertEquals(List.of(), bad, "描画の側が論理の側の可変の状態を読んだ（フレームの値の不変の写しだけを読む。計画書 §3.6 M4-5a）");
    }

    /**
     * M3f-6: 窓のホストの描画の側（{@code StandaloneHost#draw}）は、論理の側が確定したフレーム（{@code EngineView#committedFrame}）と自分の
     * 描画の状態だけを読み、論理の側のコード（ビューのほかの口・入力の振り分け・タイマー・3D・論理の側の欄）を呼ばない。論理の側をワーカーで
     * 動かすと、描画のスレッドで論理が動くのはここからだけなので、本体を読んで確かめる（計画書 §3.5c の完了ゲート）。
     */
    @Test
    void standaloneHostDrawSideReadsOnlyTheCommittedFrame() throws IOException {
        Path host = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/common/StandaloneHost.java");
        String code = RatchetSupport.stripCommentsAndStrings(Files.readString(host, StandardCharsets.UTF_8), false);
        int at = code.indexOf("public boolean draw(");
        assertTrue(at >= 0, "描画の側の口 draw が無い");
        int open = code.indexOf('{', at), depth = 0, end = open;
        for (int i = open; i < code.length(); i++) {
            char ch = code.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) { end = i; break; }
        }
        String body = code.substring(open, end + 1);
        List<String> bad = new ArrayList<>();
        Matcher m = Pattern.compile("\\bui\\.(\\w+)").matcher(body);
        while (m.find()) if (!m.group(1).equals("committedFrame")) bad.add("ui." + m.group(1));
        Matcher logic = Pattern.compile("\\b(router|input|loop|tick|facts|redraw|animating|compositorUntil|lastPaintVersion|lastSceneRoot|committedOnce"
                + "|sceneSignature|lastNow|framed|timings|flushInvalidation|timers|scene3d)\\b").matcher(body);
        while (logic.find()) bad.add(logic.group(1));
        assertEquals(List.of(), bad, "窓のホストの描画の側が論理の側を読んだ・呼んだ（確定したフレームだけを読む。計画書 §3.5c M3f-6）");
    }

    /**
     * M3d-6: 補間（不透明度・変形・文字色・背景色の遷移とキーフレーム）の表は論理の側の {@code StyleMotion} の 1 つだけで、始まりはスタイルの
     * 解決の段の記録（{@code StyleMotionLog}。解き直した節の新旧の {@code Style} の群の {@code ==}）から決まる。描画の側（走査器とその部品）・
     * 当たり判定・CSSOM は property tree の動いている値（{@code MotionFrame} の不変の曲線）を自分の時刻で引くだけ。
     *
     * <p>以前は、描くときに項目ごとの 10 欄を前の目標と比べて補間を始めた（{@code CssAnimator.AnimState#hasTargetChanged}・描画の側の表
     * {@code AnimationStates}・{@code SceneSource#animations}）。論理の側は前後のシーンの層を位置で対にしてたどり（{@code AnchorMotion}・
     * {@code WalkMotion#pair}）、走査器は見えない節の始まりのために描く範囲の外を組んだ（{@code SceneWalker#walkMotionOnly}）。それらの型と口が
     * 戻ったら落ちる。走査器とその部品が {@code StyleMotion} を呼ぶ・記録を読む、ビューの側（{@code common/}・MOD）が補間の値を読む形も落とす。</p>
     */
    @Test
    void motionStartsAtStyleResolutionAndThePaintSideHoldsNoTable() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern gone = Pattern.compile("\\b(CssAnimator|AnimationStates|AnchorMotion|AnimState|hasTargetChanged|walkMotionOnly|retainNodes|mayStart"
                + "|sceneMayStartMotion|cssAnimations)\\b");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), gone)) bad.add(root + "/" + hit);
        }
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        Pattern logic = Pattern.compile("\\b(StyleMotion|StyleMotionLog)\\b");
        for (String f : List.of("SceneWalker", "WalkPoses", "WalkAnchor", "WalkMotion", "WalkBox", "MotionDamage", "OutsideSceneRecord", "BackdropRecord",
                "SceneTraversal", "ItemComposer", "SceneSource", "RenderFrame")) {
            for (String hit : checkCodeLines(repoRoot().resolve(paint + f + ".java"), logic)) bad.add(hit);
        }
        Pattern reads = Pattern.compile("\\bAnimatedValues\\b");
        for (String root : List.of("core/src/main/java/com/nishiyu/enderframelib/common", "mod/src/main/java")) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), reads)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "補間の始まりを描画の出力から推した・描画の側が補間の表を持った（計画書 §3.5a M3d-6）");
    }

    /**
     * M3d-7: カリングから外す層の列（曲線を持つ節から根まで。{@code MovingLayers}）は、変形の木（{@code TransformTree}）をシーンと曲線から作るときに
     * 1 度だけ作る不変の値で、走査器・当たり判定・描き直す範囲は {@code TransformTree#unculled} を読むだけ。以前は走査器が毎フレーム
     * {@code MovingLayers#of} を求め、当たり判定はシーンの実体を鍵にした表の外の記憶（{@code SceneHitTest.MovingMemo}・{@code Context#moving}）と、
     * それを引き継ぐ前の動いている値の覚え（{@code UiHitSupport#lastMotion}）を持った。列を作る口を呼ぶのが変形の木の外に戻る・記憶が戻ると落ちる。
     */
    @Test
    void unculledLayersAreAValueOfTheTransformTree() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern gone = Pattern.compile("\\b(MovingMemo|lastMotion|movingNodes|movingMemo)\\b");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), gone)) bad.add(root + "/" + hit);
        }
        Pattern build = Pattern.compile("\\bMovingLayers\\.of\\s*\\(");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), build)) {
                if (!hit.replace('\\', '/').contains("core/paint/scene/TransformTree.java:")) bad.add(root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "カリングから外す層の列を変形の木の外で求めた・表の外の記憶に持った（計画書 §3.5a M3d-7）");
    }

    /**
     * M4-6b: MOD の描画のコード（{@code client/renderer}）は、セッションの論理（描画キューの消化・再スタイルとレイアウト・テンプレート変数の更新）
     * を走らせず、ビューの不変のフレームの値を読むだけ。論理は 1 フレームに 1 回、描画の前に {@code ClientWebManager#beginFrame}（と HUD の
     * {@code WebHudRenderer#onFrameStart}）が行う。以前は描画のコードがそれぞれ描く前にセッションの準備と描画キューの消化を呼んでいた。
     */
    @Test
    void modDrawCodeDoesNotRunSessionLogic() throws IOException {
        Pattern logic = Pattern.compile("\\b(processRenderQueue|beginFrame|flushInvalidation|tickSessionLocalVariables|tickTemplateVariables|prepareFrame)\\s*\\(");
        List<String> bad = new ArrayList<>();
        Path draw = repoRoot().resolve("mod/src/main/java/com/nishiyu/enderframelib/client/renderer");
        for (String hit : checkCodeLines(draw, logic)) bad.add("client/renderer/" + hit);
        assertEquals(List.of(), bad, "MOD の描画のコードがセッションの論理を走らせた（描画の前の ClientWebManager#beginFrame で済ませる。計画書 §3.6 M4-6b）");
    }

    // ---- 10b. 補間の状態はビューが持つ（M4-2a。計画書 §3.6） ----

    /**
     * M4-2a で消した、セッションの名前で補間の状態を引くプロセス共有の表とその口（ホストが差し込む置き場・ビューが描画器の名前に合わせる口・
     * 描画器の名前と「動いている補間があるか」の問い合わせ）。補間の状態は {@code EngineView#cssAnimations()} がビューごとに持ち、描画は
     * {@code SceneSource#animations()} から読む。描画器はセッションの名前を持たない。
     */
    static final Pattern SESSION_KEYED_ANIMATION = Pattern.compile(
            "\\b(adoptSessionId|hasSessionState|peekNodeState|clearSession|animationStateStore|StateStore|anyActiveAt)\\b|CssAnimator\\.states\\(");

    @Test
    void animationStatesBelongToTheView() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), SESSION_KEYED_ANIMATION)) bad.add(root + "/" + hit);
        }
        Pattern backendSession = Pattern.compile("\\bsessionId\\b|\\bSESSIONS\\b|hasActiveAnimation\\(");
        for (String dir : List.of("core/src/main/java/com/nishiyu/enderframelib/core/paint", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            for (String hit : checkCodeLines(repoRoot().resolve(dir), backendSession)) bad.add(dir + "/" + hit);
        }
        assertEquals(List.of(), bad, "補間の状態をセッションの名前で引く共有の表か、描画器のセッションの名前が戻った（ビューが持つ。計画書 §3.6 M4-2a）");
    }

    // ---- 10b. 旧 TextShaper の記憶が戻らない（M5-5。計画書 §3.7） ----

    /**
     * M5-5 で消した、旧 {@code TextShaper} の整形・折り返し・区切りの記憶（static の表・{@code ThreadLocal} 3 つ・2 世代の表）と、
     * それだけが使っていた型。新経路の行は {@code InlineFlow}・{@code LineBreaker} が組み、送り幅は書体が持つ
     * {@code TextMemo}（計画書 §2.3 の L1）が覚える。空白の処理は {@code WhiteSpaceProcessing}。
     */
    static final List<String> M5_5_DELETED_TEXT_TYPES = List.of(
            "TextShaper", "ParagraphSegments", "ShapedInterval", "WrappedParagraph", "NaturalSegments", "SegmentBase", "TextStyle");

    @Test
    void legacyTextShaperMemoStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M5_5_DELETED_TEXT_TYPES));
        assertEquals(List.of(), bad, "M5-5 で消した TextShaper の記憶の型が戻った（計画書 §3.7）");
    }

    @Test
    void legacyQueryTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B3_DELETED_TYPES));
        assertEquals(List.of(), bad, "M3b-3 で消した HitTestIndex / PaintBox / PaintRun / SceneBox / UIHitResult が戻った（計画書 §3.4）");
    }

    @Test
    void legacyPaintDriverTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B4B4A_DELETED_TYPES));
        assertEquals(List.of(), bad, "M3b-4b-4a で消した PaintSceneDriver / RetainRanges / RangeBounds / DamagePlanner / ReplayKeys が戻った（計画書 §3.4）");
    }

    /**
     * M3b-4.18・4.24b: 走査器は項目の親・保持層の範囲を、シーンのたどり（{@code SceneTraversal}）が渡す錨と入れ子から読む（以前は列の階層
     * {@code FrameStructure}）。列から鍵・ID で引き直す索引（{@code ScrollContentRanges}・走査器の鍵の表・文字列の鍵 {@code PaintKeys.keyOf}）を戻さない。
     */
    @Test
    void walkerReadsTheTraversalNotKeyIndexes() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("ScrollContentRanges")));
        Path walker = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/SceneWalker.java");
        Path poses = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/WalkPoses.java");
        for (Path p : List.of(walker, poses)) {
            bad.addAll(checkCodeLines(p, Pattern.compile("\\bkeyOf\\(|Long2IntOpenHashMap|\\.parentKey\\(\\)|\\.parentId\\(\\)")));
        }
        // M3b-4c-2b-3b-2a: グループ・マスクの層も列の範囲（錨から何個）でなく階層から引く
        Path spec = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/model/LayerSpec.java");
        bad.addAll(checkCodeLines(walker, Pattern.compile("\\.span\\(\\)|maskFrom|fxAnchors")));
        bad.addAll(checkCodeLines(spec, Pattern.compile("\\bint span\\b|\\bmaskFrom\\b|withSpan\\(")));
        assertEquals(List.of(), bad, "走査器が列から鍵・ID・範囲で親・グループ・保持層を引き直している（シーンのたどりが渡す錨を読む。計画書 §3.4 M3b-4.24b）");
    }

    /**
     * M3b-4.27b: シーンは節から層を引く索引を持たない（節 → 層の表・道の表 {@code ScenePaths}。シーンの実体ごとに文書全体をなめて作り、シーンを
     * 組み直すフレームの費用が文書の大きさに比例していた）。問いは根から番号の範囲で下りる（{@code SceneNodeSearch}）。補間を描き続ける時刻は
     * 層の値から読み（{@code SceneAnimations} はシーンをたどらない）、生成器は前回の子を位置から引いて、外れたときだけ表を作る（{@code PrevLayers}）。
     */
    @Test
    void sceneHoldsNoPerSceneNodeIndexes() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("ScenePaths")));
        Path scene = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/scene");
        bad.addAll(checkCodeLines(scene.resolve("DisplayScene.java"), Pattern.compile("HashMap|\\bMap<|private\\s+(volatile\\s+)?(List|ScenePaths)")));
        bad.addAll(checkCodeLines(scene.resolve("SceneAnimations.java"), Pattern.compile("children\\.chunks|\\bfor\\s*\\(")));
        bad.addAll(checkCodeLines(scene.resolve("SceneEmitter.java"), Pattern.compile("\\bchildIndex\\(")));
        assertEquals(List.of(), bad, "シーンの実体ごとに文書全体をなめる索引が戻った（計画書 §3.4 M3b-4.27b）");
    }

    /** M3b-4.28 で消した、GPU の描画器が CPU の描画器へフレームを任せる窓口（とその GL・Vulkan の実装）と、画布へ丸めを問い返す口。 */
    static final List<String> M3B428_DELETED_TYPES = List.of("CpuFallback", "CpuLayerFallback", "VkCpuFallback", "GpuReplaySink");

    /**
     * M3b-4.28: GPU と CPU の描画器は呼び合わない。以前は GPU の描画器が {@code cpu.renderOnto(…, this)} で CPU の描画器にフレームを任せ、
     * CPU の描画器が図形ごとに GPU の描画器（{@code GpuSink}）へ問い返していた。今は GPU の描画器が自分の {@code SceneRasterizer} を回し、
     * 図形はまず自分の画布（{@code GpuCanvas}）へ、画布が断った図形だけを CPU の画素へ描かせる（一方向）。
     * ① 消した型が戻らない ② GPU の描画器と GL・Vulkan の窓口は {@code GpuSink} を実装しない（自分を渡して呼び返させない）
     * ③ CPU の描画器は画布を受け取る口（{@code renderOnto}）を持たない ④ CPU の側（{@code core.paint.software}）は GPU の描画器のパッケージを読まない
     * ⑤ GPU の側（{@code core.paint.gpu}・GL・Vulkan）は CPU の描画器（{@code SoftwareRenderBackend}）を読まない。
     */
    @Test
    void gpuAndCpuBackendsDoNotCallEachOther() throws Exception {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B428_DELETED_TYPES));

        Class<?> sink = Class.forName("com.nishiyu.enderframelib.core.paint.port.GpuSink");
        for (String backend : List.of("com.nishiyu.enderframelib.core.paint.gpu.GpuRenderBackend",
                "com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend")) {
            // 初期化はしない（GL の窓口は静的初期化で何も作らないが、読むだけにとどめる）
            if (sink.isAssignableFrom(Class.forName(backend, false, getClass().getClassLoader()))) bad.add(backend + " が GpuSink を実装している");
        }
        // Vulkan の窓口は Java 25 のモジュールで、この試験（Java 21）からは読めないので、ソースで GpuSink を一切知らないことを見る（M6c ⑤）
        bad.addAll(checkCodeLines(repoRoot().resolve("core-vulkan/src/main/java"), Pattern.compile("\\bGpuSink\\b")));
        Class<?> cpu = Class.forName("com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend");
        for (java.lang.reflect.Method m : cpu.getDeclaredMethods()) {
            if (m.getName().equals("renderOnto") || Arrays.stream(m.getParameterTypes()).anyMatch(sink::isAssignableFrom)) {
                bad.add("SoftwareRenderBackend#" + m.getName() + " が画布を受け取る");
            }
        }

        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "software"), Pattern.compile("paint\\.gpu\\.|\\bGpuRenderBackend\\b|\\bGpuCanvas\\b")));
        Pattern cpuBackend = Pattern.compile("\\bSoftwareRenderBackend\\b|\\brenderOnto\\(");
        for (String dir : List.of(paint + "gpu", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(dir), cpuBackend));
        }
        // GL・Vulkan の窓口は CPU の画素を描く部品も知らない（回すのは共通の GpuRenderBackend）
        for (String dir : List.of("core-gl/src/main/java", "core-vulkan/src/main/java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(dir), Pattern.compile("\\bSceneRasterizer\\b")));
        }
        // GPU の描画器が部品へ自分を画布として渡さない（渡すのは画布 GpuCanvas）
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "gpu/GpuRenderBackend.java"), Pattern.compile("paintOver\\([^;]*\\bthis\\b")));
        assertEquals(List.of(), bad, "GPU と CPU の描画器が呼び合っている（計画書 §3.4 M3b-4.28。GPU は自分の SceneRasterizer を回す）");
    }

    /**
     * M3b-4.29: 描画側は描く項目を層の命令の語から読む（{@code PaintItem}。シーンの項目は使い回す読み口 {@code OpItem}）。走査・組み立て・描画器・
     * 補間の状態・描き直す範囲は、項目のメタ・付帯情報のオブジェクト（{@code meta()}・{@code hints()}）を読まず、組み立ては値の項目・メタ・付帯情報を
     * 作らない。命令のカーソルはメタを値に戻さない（M3b-4.30d で調べ・テスト用の {@code metaValue} も消した）。項目の実体で覚える表（描画器の項目ごとの
     * クリップ・文字の下ごしらえ）を戻さない（使い回す読み口は実体で引けない）。
     */
    @Test
    void paintersReadItemsFromWordsNotMetaObjects() throws IOException {
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        List<String> bad = new ArrayList<>();
        Pattern metaObjects = Pattern.compile("\\.(meta|hints)\\(\\)");
        for (String f : List.of("SceneWalker", "WalkPoses", "ItemComposer", "SceneTraversal",
                "OutsideSceneRecord", "SceneDamage", "HostContentCollector", "AlphaMask", "software/SceneRasterizer", "software/ItemRaster",
                "software/TextRaster", "software/ItemClips", "software/ScrollRetain", "emit/ShapeGeometry", "emit/GpuAttempt", "gpu/GpuCanvas")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f + ".java"), metaObjects));
        }
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "ItemComposer.java"),
                Pattern.compile("\\bnew (DisplayItem|RenderMeta|RenderHints)\\(|\\b(DisplayItem|RenderMeta|RenderHints)\\b")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "software"), Pattern.compile("IdentityHashMap<(DisplayItem|PaintItem)")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/DrawOps.java"), Pattern.compile("MetaWords\\.read\\(|\\bmetaValue\\(")));
        assertEquals(List.of(), bad, "描画側が項目のメタ・付帯情報のオブジェクトを読む・作る（計画書 §3.4 M3b-4.29。語から読む PaintItem で読む）");
    }

    /**
     * M3b-4.30a: 節の錨は描く項目ではない。錨は層の命令の列の錨の記録から、組み立て（{@code ItemComposer}）が使い回す錨へ直接写し、描くフレームで
     * 錨ごとに錨・読み口のオブジェクトを作らない（錨を作るのは組み立ての使い回しの表だけ。読み口を作るのは
     * 組み立ての 1 つと錨の中の 1 つだけ）。描く命令を読む側（描き直す範囲・メディア）は錨の種類で飛ばさない（カーソルが飛ばす）。
     */
    @Test
    void anchorsAreReusedRecordsNotPerFrameItems() throws IOException {
        Path paint = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint");
        List<String> bad = new ArrayList<>();
        for (String hit : checkCodeLines(paint, Pattern.compile("\\bnew WalkAnchor\\("))) {
            if (!hit.startsWith("ItemComposer.java:")) bad.add(hit);
        }
        for (String hit : checkCodeLines(paint, Pattern.compile("\\bnew OpItem\\("))) {
            if (hit.startsWith("ItemComposer.java:") && hit.contains("private final OpItem item = new OpItem()")) continue;
            if (hit.startsWith("WalkAnchor.java:") && hit.contains("this.own = new OpItem()")) continue;
            if (hit.startsWith("SceneWalker.java:") && hit.contains("private final OpItem held = new OpItem()")) continue; // 待たせる項目の置き場（4.30f）
            bad.add(hit);
        }
        for (String f : List.of("SceneDamage.java", "scene/SceneMedia.java")) {
            bad.addAll(checkCodeLines(paint.resolve(f), Pattern.compile("ElementType\\.NODE")));
        }
        assertEquals(List.of(), bad, "節の錨を描くフレームごとに作るか、描く命令の読み手が錨を見ている（計画書 §3.4 M3b-4.30a）");
    }

    /**
     * M3b-4.30f: 描くフレームは項目ごとの写し・積み直したクリップ・ずらした影の形とグラデーション・字の色の表を作らない。待たせる項目は走査器の
     * 置き場へ写し（{@code OpItem#copyFrom}。写しのオブジェクトを作る口 {@code stable()} は無い）、命令が自分で狭めたクリップは祖先のクリップと別に
     * 渡して描画側のクリップの組み立て（{@code ItemClips}）が積み、影の形とグラデーションの基準のずれは描画側が足す（読み口は形を作らない）。
     * 字の色の表は文字の描画器の置き場から引く。
     */
    @Test
    void walkMakesNoPerItemCopiesOrShiftedValues() throws IOException {
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        List<String> bad = new ArrayList<>();
        Pattern stable = Pattern.compile("\\bstable\\(\\)");
        for (String root : ALL_MODULE_MAIN_ROOTS) bad.addAll(checkCodeLines(repoRoot().resolve(root), stable));
        bad.addAll(checkCodeLines(repoRoot().resolve("core/src/testFixtures/java"), stable));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/OpItem.java"), Pattern.compile("\\.offset\\(|\\bnew OpItem\\(")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "ItemComposer.java"),
                Pattern.compile("intersectClipRect|appendChain|\\brebased?\\(|\\bnew ClipRect\\(")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "software/ItemRaster.java"), Pattern.compile("\\.offset\\(")));
        for (String hit : checkCodeLines(repoRoot().resolve(paint + "software/TextRaster.java"), Pattern.compile("new int\\[256\\]"))) {
            if (hit.contains("luts[lutCount] = new int[256]") || hit.contains("lut = new int[256]; // 置き場の外")) continue;
            bad.add(hit);
        }
        assertEquals(List.of(), bad, "描くフレームが項目ごとの写し・積み直したクリップ・ずらした形・字の色の表を作っている（計画書 §3.4 M3b-4.30f）");
    }

    /**
     * M3b-4.24a・4.24b: 走査器は描く順に 1 回だけたどる（4.24b からシーンを直接たどる）。描く前に先にたどる処理（グループの部品の数え・
     * 位置ごとに保持層の範囲を全部なめる照合）を戻さない。補間・外の事情の範囲と描く前の判定は前の走査の記録（{@code OutsideSceneRecord}）から求め、
     * 列だけのフレームは M3b-4.30b で消した（走査器は列を読まない）。
     */
    @Test
    void walkerReadsTheListOnceForward() throws IOException {
        Path walker = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/SceneWalker.java");
        List<String> bad = new ArrayList<>(checkCodeLines(walker, Pattern.compile("\\bmembers\\[|extraMembers|\\bretainAt\\(|\\.drawList\\(\\)")));
        assertEquals(List.of(), bad, "走査器が描く前に先にたどっている（描く順に 1 回。計画書 §3.4 M3b-4.24a・4.24b）");
    }

    /**
     * M3b-4c-2b-3b-2b-4a: 描画側（{@code Painter} の実装）は項目・保持層の中身を層の文脈（{@code LayerContext}）で受け取り、項目の列の位置で
     * 走査器に姿勢・祖先・範囲を問わない（走査器が列でなくシーンをたどるようになっても描画側が変わらないため）。
     */
    @Test
    void paintersReadTheLayerContextNotListPositions() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern byPosition = Pattern.compile("\\.(resolveAt|animAt|ancestorById|parentIndex)\\(|\\bwalker\\.items\\(\\)");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path r = repoRoot().resolve(root);
            if (!Files.isDirectory(r)) continue;
            for (String hit : checkCodeLines(r, byPosition)) if (!hit.contains("SceneWalker.java")) bad.add(hit);
        }
        Path painter = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/Painter.java");
        bad.addAll(checkCodeLines(painter, Pattern.compile("\\bint\\s+(index|nodeIndex|from|to)\\b")));
        assertEquals(List.of(), bad, "描画側が列の位置で走査器に問うている（層の文脈 LayerContext を読む。計画書 §3.4 M3b-4c-2b-3b-2b-4a）");
    }

    /**
     * M3b-4.30b: 描くフレームはシーンと重ね描き（詰めた命令の列 {@code OverlayOps}）だけで、列だけのフレーム（{@code RenderFrame#items}・
     * {@code RenderFrame.of(列)}・{@code drawList}・{@code ListFrames}・走査器の {@code run(列)}・列を渡す {@code hasActiveAnimation}）を戻さない。
     * 値の項目は 4.30c で消した（{@link #valueItemsStayGone}）。
     */
    @Test
    void framesHoldOnlySceneAndPackedOverlays() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        Pattern listFrames = Pattern.compile("\\bRenderFrame\\.of\\(|\\.drawList\\(\\)|\\bListFrames\\b|hasActiveAnimation\\([^)\"]*,");
        for (String root : roots) {
            Path r = repoRoot().resolve(root);
            if (Files.isDirectory(r)) for (String hit : checkCodeLines(r, listFrames)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "列だけのフレームが戻った（重ね描きは OverlayOps。計画書 §3.4 M3b-4.30b）");
    }

    /** M3b-4.30c で消した値の項目と、その値・平坦な列を扱った道具。 */
    static final List<String> M3B430C_DELETED_TYPES = List.of("DisplayItem", "PaintCell", "TestFlatItems", "DisplayItemFonts");

    /**
     * M3b-4.30c: 値の項目 {@code DisplayItem}（と位置・色の値 {@code PaintCell}）は全モジュール・テスト・ベンチから消した。描く項目は語から読む
     * {@code PaintItem}（本体は {@code OpItem}）、鍵と部品の番号は {@code PaintKeys}、テストは道具の値 {@code TestItem}（{@code TestItems} が
     * 走査から写す。平坦な列も {@code TestItems#absolute}）。メタ・付帯情報のオブジェクト（{@code RenderMeta}・{@code RenderHints}）は本体の
     * 生成器が命令の語へ書く値としてだけ残り、テストの道具と MOD は読まない。描く項目はメタを値に戻す口（{@code metaValue}）を持たない
     * （ホストの中身は書体の高さとベースラインを欄で持つ）。
     */
    @Test
    void valueItemsStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B430C_DELETED_TYPES));
        for (String root : List.of("core/src/testFixtures/java", "mod/src/main/java", "mod/src/test/java")) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), List.of("RenderMeta", "RenderHints"))) bad.add(root + "/" + hit);
        }
        String model = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        for (String f : List.of("model/PaintItem", "model/HostContent", "scene/OpItem", "scene/DrawOps")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(model + f + ".java"), Pattern.compile("\\bmetaValue\\(|\\bRenderMeta\\s+meta\\b")));
        }
        assertEquals(List.of(), bad, "値の項目かその道具が戻った、またはテストの道具・MOD がメタのオブジェクトを読む（計画書 §3.4 M3b-4.30c）");
    }

    /**
     * M3b-4.30d: 付帯情報のオブジェクト {@code RenderHints} は全モジュール・テスト・ベンチから消した。生成器は部品の付帯情報（{@code ItemProps}）を
     * 組み立て器の使い回す欄（{@code DrawOpsBuilder.Hints}）へ写し、組み立て器がメタの語へ直接書く（{@code MetaWords}）。生成器の入力のメタ
     * {@code RenderMeta} は付帯情報を持たず（{@code withHints} は無い）、語からメタを値に戻す口（{@code MetaWords#read}・カーソルの
     * {@code metaValue}・組み立て器の {@code meta(i)}・{@code setMeta}）も無い。
     */
    @Test
    void renderHintsStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("RenderHints")));
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        bad.addAll(checkCodeLines(repoRoot().resolve(paint), Pattern.compile("\\b(withHints|hintsReuse|reuseCandidate)\\(|\\.hints\\(\\)\\.")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/MetaWords.java"), Pattern.compile("\\bnew RenderMeta\\(|static RenderMeta ")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/DrawOpsBuilder.java"),
                Pattern.compile("RenderMeta\\[\\]|\\bsetMeta\\(|public RenderMeta meta\\(")));
        assertEquals(List.of(), bad, "付帯情報のオブジェクトか、メタを値に戻す口が戻った（付帯情報は語へ直接書く。計画書 §3.4 M3b-4.30d）");
    }

    /**
     * M3b-4.30e: 命令は描画 ID の綴りの語を持たない（同一性は鍵だけ。ID は読む側が持ち主の節の鍵と鍵の部品の番号から組む。{@code PaintParts}）。
     * 持ち主の ID・接尾辞・通し番号の語と層の持ち主の ID の欄、生成器が ID の文字列を渡す口、節ごとの部品の ID の記憶（{@code partKey}）を戻さない。
     */
    @Test
    void drawIdSpellingWordsStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        Pattern words = Pattern.compile("\\b(HAS_BASE|BASE_OWNER|ID_SAME|ID_SUFFIX|ID_NUMBER|ID_FULL|idMask)\\b|\\bowner\\s*=\\s*-1|\\b(b|ops)\\.owner\\b");
        for (String f : List.of("scene/DrawOps.java", "scene/DrawOpsBuilder.java", "scene/OpItem.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), words));
        }
        bad.addAll(checkCodeLines(repoRoot().resolve(paint), Pattern.compile("\\bString baseNodeId, String id\\b|\\bpartId\\(|\\.partKey\\(\\d")));
        bad.addAll(checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/dom/"),
                Pattern.compile("\\bpartKey(Cache|Base)?\\b")));
        assertEquals(List.of(), bad, "命令の描画 ID の綴りの語か、生成器が ID の文字列を渡す口が戻った（ID は持ち主の節と部品の番号から組む。計画書 §3.4 M3b-4.30e）");
    }

    /** M3b-4b-4b で消した、項目の同一性で静止フレーム・変化を見る型と、列全体を絶対座標へ直す本番の型。 */
    static final List<String> M3B4B4B_DELETED_TYPES = List.of("StaticFrameGate", "ItemDiff", "AbsoluteItems");

    @Test
    void legacyStaticFrameTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B4B4B_DELETED_TYPES));
        assertEquals(List.of(), bad, "M3b-4b-4b で消した StaticFrameGate / ItemDiff / AbsoluteItems が戻った（静止の判定は描画器の needsRepaint。計画書 §3.4）");
    }

    /**
     * M3b-4.24b: 走査器がシーンを直接たどるので、一時アダプタ（{@code SceneDisplayListAdapter}・親つきの箱 {@code SceneAdapterBox}・組み立て
     * {@code OpComposer}・受け口 {@code ItemSink}）・描画器の準備が組む列 {@code FrameComposer}・列の階層 {@code FrameStructure} を戻さない。
     * たどりの箱 {@code WalkBox} を読むのはたどりの部品だけ（残す部品〔項目の生成器・{@code LayerOps}・{@code SceneDamage}〕は {@code SceneLayer} と
     * 明示した置き場所を読む。計画書 §1.4 の 4）。
     */
    static final Set<String> WALK_BOX_READERS = Set.of(
            "WalkBox.java", "WalkSupport.java", "SceneTraversal.java", "ItemComposer.java");

    @Test
    void legacySceneAdapterTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) {
            bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B424B_DELETED_TYPES));
            for (String hit : checkTypeNames(repoRoot().resolve(root), List.of("WalkBox"))) {
                String file = hit.substring(0, hit.indexOf(':'));
                if (!WALK_BOX_READERS.contains(file.substring(file.lastIndexOf('/') + 1))) bad.add(root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "M3b-4.24b で消した一時アダプタ・準備の列・列の階層が戻った、またはたどりの箱 WalkBox をたどりの外が読んだ（計画書 §3.4）");
    }

    /**
     * M3b-4c-2b-1: ホストは表示項目の列でなくビューのフレームの値（{@code EngineView#renderFrame}。シーン・除く節・重ね描き）を描画器へ渡し、
     * 要素の位置はシーンから引く（{@code EngineView#locate}）。M3b-4c-2b-2b からビューは列を持たず、{@code relativeElements()} はその場で組む。
     * M3b-4c-2b-3b-2b-1 から本体でそれを呼ぶのはビュー自身だけ（IME の位置は重ね描きから、MOD の面のキャレット・ツールチップはシーンから引く。
     * MOD のメディアはシーンの命令から読む {@code EngineView#videos}）。MOD は描画器の準備した列（{@code PreparedFrame#drawList}）を読まない
     * （Minecraft が描く中身は準備が集めた値 {@code PreparedFrame#hostContents}。M3b-4c-2b-3b-2b-2）。M3b-4c-2b-3b-2b-3 から本体は列を組む口
     * （{@code relativeElements}・{@code FrameRender.Frame#items}・{@code SoftwareRendering.displayList}・{@code renderDocument}）を持たず、
     * 列はテストの道具（{@code TestItems}）だけが組む。
     */
    static final Set<String> VIEW_LIST_READERS = Set.of();
    static final Set<String> MOD_PREPARED_LIST_READERS = Set.of();
    private static final Pattern PREPARED_LIST_READ = Pattern.compile("\\.drawList\\(\\)");
    private static final Pattern VIEW_LIST_READ = Pattern.compile(
            "\\.(renderCache|relativeElements)\\(\\)|SoftwareRendering\\.displayList\\(|\\.renderDocument\\(|> relativeElements\\(|\\bdisplayList\\(String");

    @Test
    void hostsDrawTheViewFrameNotTheViewList() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), VIEW_LIST_READ)) {
                String file = hit.substring(0, hit.indexOf(':')).replace('\\', '/');
                if (!VIEW_LIST_READERS.contains(file.substring(file.lastIndexOf('/') + 1))) bad.add(root + "/" + hit);
            }
        }
        for (String hit : checkCodeLines(repoRoot().resolve("mod/src/main/java"), PREPARED_LIST_READ)) {
            String file = hit.substring(0, hit.indexOf(':')).replace('\\', '/');
            if (!MOD_PREPARED_LIST_READERS.contains(file.substring(file.lastIndexOf('/') + 1))) bad.add("mod/src/main/java/" + hit);
        }
        assertEquals(List.of(), bad, "ホストがビューの表示項目の列を読んだ（描くのは EngineView#renderFrame、位置は EngineView#locate。計画書 §3.4 M3b-4c-2b-1・2b-3b-2b-1）");
    }

    // ---- 12. 使い手の無いまま残っていた部品・散っていた「消した型」の番人を 1 か所に（2026-11-30 のテストの棚卸し） ----

    /**
     * 本流から呼ばれず、テストだけが残していた部品と、以前は各テストに散っていた「消した型」。前者は M3a で MOD の描画器を消したときに
     * :core に残った部品（角丸の帯・世界内の面の字形の切り抜き・MC の字形の置き場・FBO のプールと層の矩形）、M3b-3 で使い手が消えた
     * {@code ClipResolver}、未接続の層の置き場・GSUB・SIMD のレイアウト部品、別名だけのシェーダーの型、呼ばれないホログラムの管理。
     * {@code StickyShift}・{@code ScrollContentInfo} は表示リストの時代のスクロールの中身の記録で、M3b-5b で走査の記録
     * {@code SceneTraversal.Content} へ吸収した（計画書 §3.4 の削除対象）。
     * 戻すなら本流へ接続してから、この一覧から外す（計画書 §5 運用ルール 7）。
     */
    static final List<String> UNWIRED_OR_REMOVED_TYPES = List.of(
            "RoundedRectGeometry", "QuadClip", "AtlasCache", "AtlasFootprint", "AtlasSizing", "GlyphKey", "LayerPool", "VramBudget",
            "LayerBounds", "ClipResolver", "LayerAtlas", "GpuRectShader", "GpuAnimation", "GsubTable", "ShapedLine", "IntArrayListLite",
            "ServerHologramManager", "ScalarSimd", "SimdBackend", "SimdBackends", "SimdLayoutKernel", "SimdHitTester", "LayoutResultCache",
            "CalcProgram", "StyleStructs", "ItemKeys", "RenderKeys", "EnderFrameStandalone", "AwtDisplayItemDrawer", "EnderPanel",
            "AwtFontResolver", "StickyShift", "ScrollContentInfo",
            "CssAnimator", "AnimationStates", "AnchorMotion", // M3d-6: 補間の表は論理の側の StyleMotion の 1 つ
            "StandaloneView", // M4-4b: 窓のホストは StandaloneHost（入力の振り分けは InputRouter）
            "ShorthandPlan", // M5-8b: ショートハンドは解析のときに展開する（Shorthands）。要素ごとの展開とその記憶は無い
            "DynamicSceneState", // M3d-3: フレームの値は property tree（PropertyTrees。層を置く式は ScrollTree#place の 1 か所）
            "GpuTreeStore", // M3d-4: GPU は平坦な記録の表（GpuRecords・GpuRecordStore）。階層と補間は CPU の property tree が解く（決定 BL）
            "TransformOverride", // M3d-4: 当たり判定・CSSOM の今の姿勢は変形の木（TransformTree#local）の 1 つの口
            "StyleSet"); // M3f-4: 照合は MatchedRules、カスケードは StyleResolver#cascade（対話の規則の判定を解いて捨てる包みを消した）

    @Test
    void unwiredAndRemovedTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "mod/src/test/java"));
        for (String root : roots) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), UNWIRED_OR_REMOVED_TYPES)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "使い手の無い部品か消した型が戻った（戻すなら本流へ接続してから一覧を外す。計画書 §5 運用ルール 7）");
    }

    /** 照合の正解・GPU の単体テストの道具としてテスト側にだけ置く型。本番から参照しない（本番の書き手・評価は別にある）。 */
    static final List<String> TEST_ONLY_TYPES = List.of("SimdTileSoftwareRenderer", "GpuSceneSync");

    @Test
    void testOnlyReferencesStayOutOfMain() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), TEST_ONLY_TYPES)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "テスト専用の照合の正解・道具を本番が参照した（矩形の書き手は RectStream）");
    }

    /**
     * CPU の描画器 {@code SceneRasterizer} から部品へ移した処理が戻らない（以前は部品ごとのテスト 17 本が同じ形で 1 ファイルを読んでいた）。
     * GpuSink は一切直接呼ばない（図形・層の GPU 試行は {@code GpuAttempt}・{@code GpuLayerAttempt}、経路は {@code GpuRoute}）。
     */
    static final Map<String, List<String>> SCENE_RASTERIZER_MOVED_OUT = Map.of(
            "GpuAttempt", List.of("GpuClip[] gpuClips(", "boolean drawExternalTexture(", "boolean strokeOnGpu(", "boolean glyphOnGpu(",
                    "boolean glyphTransformedOnGpu("),
            "GpuRoute", List.of("private GpuSink", "rootSink", "sink = "),
            "ShapeGeometry", List.of("SHADOW_REACH * blur", "BorderPath.length(", "BorderPath.pattern(", "float[] sideH", "ObjectFit.place(",
                    "circleBorder()", "SUBPIXEL_STEPS", "Math.abs(pose.b()) < 1e-9", "g.left() / s"),
            "CpuRasterParts", List.of("record ClipPart(", "record Clip(", "class Ring ", "interface Shader ", "class Scratch ", "float maxOf("),
            "GlyphCache", List.of("GLYPH_CACHE_LIMIT", "static float strokeCoverage(", "static float sampleRaw(", "static float sampleCoverage(",
                    "static float quantize(", "static boolean isLight("),
            "PixelOps", List.of("class PaintOp", "class GradientOp", "class GlyphOp", "static void paintPixels(", "static void paintGradientPixels(",
                    "int ringRow(", "static int spanColor(", "ArrayDeque<"),
            "CpuRaster", List.of("new Pixmap(", "new PixmapPool(", "new DirtyRect(", "class Layer", "LayerFx.", "blendPixel(", "ArrayList<Layer>",
                    "private Pixmap target", "private Pixmap rootPixmap", "dirtyX0", "dirtyY1", "layerPool.pollFirst", "layerPool.addFirst"),
            "TileQueue", List.of("flushPending", "parallel()", "abstract static class Op"));

    @Test
    void sceneRasterizerKeepsItsExtractedPartsOut() throws IOException {
        Path src = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/paint/software/SceneRasterizer.java");
        String code = RatchetSupport.stripCommentsAndStrings(Files.readString(src, StandardCharsets.UTF_8), false);
        List<String> bad = new ArrayList<>();
        Matcher sinkCall = Pattern.compile("\\b(?:sink|rootSink|s)\\.\\w+\\(").matcher(code);
        while (sinkCall.find()) bad.add("GpuSink の直接呼び出し: " + sinkCall.group());
        SCENE_RASTERIZER_MOVED_OUT.forEach((part, needles) -> {
            for (String n : needles) if (code.contains(n)) bad.add(n + "（" + part + " へ移した）");
        });
        assertEquals(List.of(), bad, "SceneRasterizer に部品へ移した処理が戻った");
    }

    /**
     * M3f-1（計画書 §1.16 の 1・§2.1）: DOM の節とビューが節ごとに持つ状態（{@code StateFlags}）は汚れの印を持たない。変化の入口は変更台帳
     * {@code ChangeLedger} 1 本で、「次のフレームに仕事があるか」も凍結の前の台帳が空か（{@code ChangeLedger#hasPending}）で答える。
     * {@code core.dom} の下には {@code dirty} を名に含む識別子（印の欄・ビット・数・立てる口・片付ける口）を置かず、全てのモジュールから
     * 印を数える・問う口を呼ばない。
     */
    static final Pattern DOM_DIRTY_MARK = Pattern.compile("(?i)dirty");
    static final Pattern DIRTY_NODE_QUERY = Pattern.compile(
            "\\b(hasDirtyNodes|mayHaveDirtyNodes|styleDirtyOnlyIn|clearAllStyleDirty|clearStyleDirty\\w*|isStyleDirty|markStyleDirty"
                    + "|markSubtreeDirty|markDirtyBelow|subtreeDirty|dirtyBelow|dirtyBits|pruneRestyle)\\b");

    @Test
    void domNodesCarryNoDirtyMarks() throws IOException {
        List<String> bad = new ArrayList<>(checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/dom"), DOM_DIRTY_MARK));
        for (String root : ALL_MODULE_MAIN_ROOTS) bad.addAll(checkCodeLines(repoRoot().resolve(root), DIRTY_NODE_QUERY));
        assertEquals(List.of(), bad, "DOM の節に汚れの印が戻った（入口は変更台帳だけ。計画書 §1.16 の 1・M3f-1）");
    }

    /** 版の数（{@code version} を名に含む識別子）。規則の集合・宣言・DOM の属性は不変の値を {@code ==} で比べる（M3f-2）。 */
    static final Pattern VERSION_COUNTER = Pattern.compile("(?i)version");

    @Test
    void ruleSetsAndDomCarryNoVersionCounters() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String dir : List.of("core/css", "core/dom", "core/box", "common/Document.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/" + dir), VERSION_COUNTER));
        }
        assertEquals(List.of(), bad, "規則の集合・宣言・DOM の属性に版の数が戻った（派生は不変の値の一部で、読み手は == で比べる。計画書 §1.16 の 2・3・M3f-2）");
    }

    /**
     * 不変の {@code Style} に掛ける記憶（{@code paintMemo}・{@code paintMemoSelf}）に、空の入れ物を置いて後から書き換える形
     * （{@code s -> new Holder()}）。M3f-3 で角の半径・丸めた角・シェーダーのグラデーションの 3 つを消した（計画書 §1.16 の外れ 4）。
     * 記憶に置くのはスタイルだけで決まる不変の値で、寸法に依る値は使う所で純な関数として解く。
     */
    private static final Pattern STYLE_MEMO_HOLDER = Pattern.compile("paintMemo(?:Self)?\\([^;]*->\\s*new\\s+\\w+\\s*\\(\\s*\\)\\s*\\)");

    @Test
    void styleMemosHoldNoMutableHolders() throws IOException {
        List<String> bad = checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib"), STYLE_MEMO_HOLDER);
        assertEquals(List.of(), bad, "不変の Style に書き換える入れ物の記憶が戻った（スタイルだけで決まる不変の値を置く。寸法に依る値は純な関数で解く。M3f-3）");
    }

    @Test
    void styleMemoHolderDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Painter.java",
                "class Painter {\n  /** paintMemoSelf(K, s -> new Box()) は注釈 */\n  Box a = style.paintMemoSelf(K, s -> new Box());\n"
                        + "  List<X> b = style.paintMemoSelf(K, Painter::layers);\n  C c = style.paintMemo(K, k -> new C(1, 2));\n}"),
                dir -> assertEquals(1, checkCodeLines(dir, STYLE_MEMO_HOLDER).size(), "空の入れ物を置く形だけを数える"));
    }

    @Test
    void versionCounterDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Rules.java",
                "class Rules {\n  /** version は注釈なので数えない */\n  private int indexedVersion = -1;\n  int attrVersion() { return 0; }\n}"),
                dir -> assertEquals(2, checkCodeLines(dir, VERSION_COUNTER).size(), "注釈の外の版の数を数える"));
    }

    @Test
    void domDirtyMarkDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Flags.java",
                "class Flags {\n  /** dirty は注釈なので数えない */\n  private int dirty = 1;\n  boolean isStyleDirty() { return true; }\n}"),
                dir -> {
                    assertEquals(2, checkCodeLines(dir, DOM_DIRTY_MARK).size(), "注釈の外の dirty を数える");
                    assertEquals(1, checkCodeLines(dir, DIRTY_NODE_QUERY).size(), "印を問う口を数える");
                });
    }

    @Test
    void legacyTypeDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Old.java",
                "class Old {\n  LayoutBox b;\n  /** LayoutBox は注釈なので数えない */\n  String s = \"MeasureMemo\";\n  int layoutBoxCount;\n}"),
                dir -> assertEquals(1, checkLegacyTypes(dir).size(), "識別子の LayoutBox だけを数える"));
    }
}
