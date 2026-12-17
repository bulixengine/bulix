package com.nishiyu.enderframelib.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 *       除いたコードの行（{@link RatchetSupport#codeLines}）。生成物（{@link RatchetSupport#isGenerated}）は 600 行の上限から外す（M7-0）。</li>
 *   <li>グローバル mutable static 数: {@code static volatile}・{@code ThreadLocal}・{@code Atomic*}/{@code LongAdder}・{@code *EPOCH} の上限（以下なら通す。
 *       不変の表 {@code IMMUTABLE_TABLE} に分類した欄は数えない。M7-0）。</li>
 *   <li>パッケージ循環数（SCC）: {@code :core} と MOD 本体の強連結成分（SCC）の増加・拡大禁止。</li>
 *   <li>{@code :core} 境界純度: Minecraft / NeoForge / 上位層 / プレビュー API への非依存。</li>
 *   <li>プロセス共有の切り替えの表 {@code Shortcut}・{@code EngineFlags} が戻らない（M0 で凍結し、M3b-4.31 で型ごと消した。切り替えは読む所の設定）。</li>
 *   <li>新経路のレイアウト（{@code core/layout/fragment}）は描画だけの群（{@code Style.inheritedPaint}・{@code Style.visual}）を読まない
 *       （M2c。描画だけの変化はレイアウトの入力の木を変えないので、読むと古い値を読む。計画書 §3.4.2-3）。生きた DOM の木も読まない
 *       （M8-1。要素の意味は {@code BoxNode.role} の写し）。</li>
 *   <li>全モジュールの本体は、プロセスに 1 つの状態を持つと決めたファイル（{@link #PROCESS_SWITCH_HOLDERS}）のほか {@code Shortcut}・
 *       {@code EngineFlags}・文脈の切り替え・{@code static volatile}・{@code ThreadLocal} を読まない（計画書 §5-4。状態は 1 ビューに閉じる。
 *       M7-0 で新経路の手書きの一覧をやめ、新しいクラスは足さなくても見張る）。</li>
 *   <li>描画（{@code core/paint}）は DOM の節の属性・文字・状態の規則の照合を読まない（M3b-1・決定 F。描画が読む値は箱の木が
 *       {@code BoxNode.values} に写す）。</li>
 *   <li>消した型（{@link #REMOVED_TYPES}。段ごとの一覧を 1 つの表にした。M7-0）が全モジュールの本体・テストに戻らない。</li>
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
    static final int MAX_VOLATILE_STATIC = 20; // M6e: 34 → 33。M6c ①: 33 → 32。M7-0: 不変の表（IMMUTABLE_TABLE）を数えなくして 32 → 31。M6a-3: 設定（EnderFrameBuiltInConfig）の 11 欄を MOD へ移して 31 → 20
    static final int MAX_THREAD_LOCAL_STATIC = 3;
    static final int MAX_ATOMIC_STATIC = 3; // M6e: yt-dlp の取得と動画の中継の番号を MOD へ移して 5 → 3
    static final int MAX_EPOCH_STATIC = 0;

    private static final String CEILINGS_TABLE = "architecture-health-ceilings.txt";
    private static final List<String> ALL_MODULE_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", "core-desktop/src/main/java", RatchetSupport.GENERATED_CSS_ROOT);
    private static final List<String> PURE_JAVA_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", RatchetSupport.GENERATED_CSS_ROOT);
    /** FFM（{@code java.lang.foreign}）で OS・ドライバを呼ぶ Java 25 のモジュールのうち、上の走査に入るもの（M6c ⑤: Vulkan のローダ）。 */
    private static final Set<String> FFM_MAIN_ROOTS = Set.of("core-vulkan/src/main/java");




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
        Map<String, Integer> generated = new TreeMap<>();
        for (String moduleRoot : ALL_MODULE_MAIN_ROOTS) {
            Path dir = root.resolve(moduleRoot);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String rel = RatchetSupport.rel(root, f);
                if (RatchetSupport.isGenerated(f)) generated.put(rel, RatchetSupport.codeLines(f)); // 600 行の上限から外す（M7-0）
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
                "1,000 行超のファイルが受け持つ段の決まった一覧と合わない（:core と MOD は 0。M5 の完了ゲート。計画書 §3.7）");
    }

    // ---- 1b. 前のフレームから持ち越す状態は CrossFrameStateRatchetTest（表 cross-frame-state.txt）が見る。行数の合計は見ない ----

    // ---- 2. グローバル mutable static 数 ----

    record StaticCounts(int volatileFields, int threadLocals, int atomics, int epochs) {}

    static StaticCounts countGlobalMutableStatics(Path dir) throws IOException {
        return countGlobalMutableStatics(dir, Set.of());
    }

    /** {@code immutable}（鍵は {@code dir} からの相対パス#欄）に載る欄は数えない（M7-0: 一度だけ埋めて読むだけの不変の表は可変の状態でない）。 */
    static StaticCounts countGlobalMutableStatics(Path dir, Set<String> immutable) throws IOException {
        int vol = 0, tl = 0, atom = 0, epoch = 0;
        for (Path f : RatchetSupport.javaFiles(dir)) {
            String rel = RatchetSupport.rel(dir, f);
            String stripped = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            for (String line : stripped.split("\\R")) {
                Matcher m = STATIC_FIELD_DECL.matcher(line);
                if (!m.find()) continue;
                String decl = m.group(1);
                String name = m.group(2);
                if (immutable.contains(rel + "#" + name)) continue;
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
        Set<String> immutable = new TreeSet<>();
        try (java.io.InputStream in = ArchitectureHealthTest.class.getResourceAsStream("/static-state-classification.txt")) {
            assertTrue(in != null, "static-state-classification.txt がテストのリソースに無い");
            StaticFieldScan.readTable(in).forEach((k, v) -> { if (v[0].equals("IMMUTABLE_TABLE")) immutable.add(k); });
        }
        StaticCounts c = countGlobalMutableStatics(coreMain, immutable);
        System.out.println("STATICS " + c);
        assertTrue(c.volatileFields() >= 15 && c.atomics() >= 2, "検出器が壊れている: " + c);
        assertTrue(c.volatileFields() <= MAX_VOLATILE_STATIC,
                "static volatile が増加: " + c.volatileFields() + " > " + MAX_VOLATILE_STATIC);
        assertTrue(c.threadLocals() <= MAX_THREAD_LOCAL_STATIC,
                "static ThreadLocal が増加: " + c.threadLocals() + " > " + MAX_THREAD_LOCAL_STATIC);
        assertTrue(c.atomics() <= MAX_ATOMIC_STATIC,
                "static Atomic/LongAdder が増加: " + c.atomics() + " > " + MAX_ATOMIC_STATIC);
        assertTrue(c.epochs() <= MAX_EPOCH_STATIC,
                "共有 EPOCH カウンタが増加: " + c.epochs() + " > " + MAX_EPOCH_STATIC);
        // 上限以下なら通す（M7-0・決定 CY。以前は減ったら上限を下げる厳密な一致）。1 つずつの理由は StaticStateRatchetTest の表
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
     * エンジンのモジュールの本体（コードの識別子と文字列・資源の CSS と HTML。注釈は数えない）が持つホスト（Minecraft）の名前
     * （計画書 M6a-3・決定 DL）。Minecraft の要素の既定のスタイルは MOD の {@code ElementProvider#styleSheet}（利用者の層）、書体の名前・
     * テーマ・資源の名前空間・設定は MOD が持つ。段組みの局所変数 {@code mc} は名前に数えない。MOD のゴーストの品物の属性
     * {@code data-ghost-*} は MOD の重ね描き（{@code GhostItemOverlay}）が読み、エンジンの描画は読まない（M9-3B ②）。
     */
    static final Pattern HOST_NAME = Pattern.compile(
            "(?i)minecraft|mojang|neoforge|(?<![\\w-])-{0,2}mc-[a-z]|\\bmc_[a-z]|enderframe_ui|enderframelib:|data-ghost-");

    static List<String> hostNames(Path root) throws IOException {
        List<String> hits = new ArrayList<>();
        for (String moduleRoot : PURE_JAVA_MAIN_ROOTS) {
            Path dir = root.resolve(moduleRoot);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                hostNameLines(RatchetSupport.rel(root, f), RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), true), hits);
            }
        }
        for (String module : List.of("core", "core-gl", "core-vulkan", "core-lwjgl")) {
            Path res = root.resolve(module + "/src/main/resources");
            if (!Files.isDirectory(res)) continue;
            List<Path> files;
            try (var walk = Files.walk(res)) {
                files = walk.filter(Files::isRegularFile).filter(f -> f.toString().matches(".*\\.(css|html|js|json|txt|properties)$")).sorted().toList();
            }
            for (Path f : files) {
                String text = blankComments(blankComments(Files.readString(f, StandardCharsets.UTF_8), "(?s)/\\*.*?\\*/"), "(?s)<!--.*?-->");
                hostNameLines(RatchetSupport.rel(root, f), text, hits);
            }
        }
        return hits;
    }

    /** 注釈を消す。改行は残し、報告の行番号を元のファイルと合わせる。 */
    private static String blankComments(String text, String regex) {
        return Pattern.compile(regex).matcher(text).replaceAll(m -> m.group().replaceAll("[^\n]", " "));
    }

    private static void hostNameLines(String rel, String text, List<String> hits) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = HOST_NAME.matcher(lines[i]);
            if (m.find()) hits.add(rel + ":" + (i + 1) + ": " + m.group());
        }
    }

    @Test
    void coreHoldsNoHostNames() throws IOException {
        assertEquals(List.of(), hostNames(repoRoot()), ":core 系がホスト（Minecraft）の名前を持つ（MOD の ElementProvider#styleSheet・書体の判定・資源の読み口へ。計画書 M6a-3）");
    }

    @Test
    void hostNamePatternCatchesEachForm() {
        for (String s : List.of("\"minecraft:air\"", ".mc-slot { }", "var(--mc-red)", "<mc-scene>", "MC_ASCENT", "/data/x/enderframe_ui/", "\"enderframelib:dark.css\"", "NeoForge", "\"data-ghost-item\"")) {
            assertTrue(HOST_NAME.matcher(s).find(), "拾う: " + s);
        }
        for (String s : List.of("Multicol.Columns mc = null;", "boolean[] mc = map();", "/assets/enderframelib/css/ua.css", "emc-x", "promc-x")) {
            assertFalse(HOST_NAME.matcher(s).find(), "拾わない: " + s);
        }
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
     * GPU の描画器は描画器ごとの {@code rectTrees}・{@code boundedLayers}・{@code downsampledBlur}（M9-2F で {@code retainScrollLayers} は保つ層の {@code retainLayers} へ一本化）、ワーカー数は
     * {@code LayoutTaskPool#setWorkerThreads}（起動引数はホストと計測の入口が読む）、段別計測は {@code StageProfiler#enable}。誰も既定値から
     * 変えていなかった切り替え（レイアウトの並列・分割数・行の直列化・矩形の容量・改行の空白・確保量の計測・GPU のスクロール量の丸め・シートの雛形）は
     * 切り替えごと消した。
     */
    static final List<String> M3B431_DELETED_TYPES = List.of("Shortcut", "EngineFlags");

    @Test
    void processSwitchTablesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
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
        return RatchetSupport.codeLineHits(path, p);
    }

    @Test
    void fragmentLayoutDoesNotReadPaintOnlyGroups() throws IOException {
        List<String> bad = checkPaintGroupReads(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core/layout/fragment"));
        assertEquals(List.of(), bad, "新経路のレイアウトが描画だけの群を読んでいる（M2c）");
    }

    /**
     * 描画（{@code core/paint}）とレイアウト（{@code core/layout}）は生きた DOM の木を読まない（決定 F・M8-1）。描画が読む DOM の値は箱の木が
     * {@code BoxNode.values}（{@code DomValues}）に写し、要素の意味（文書の根・ルート要素・{@code fieldset}・{@code legend}・{@code br}・{@code wbr}）は
     * {@code BoxNode.role}、置換要素の属性は {@code BoxNode.replaced()} から読む（DOM を読むと、箱が {@code ==} のまま DOM だけが変わったときに
     * キャッシュが古い値を返す）。M8-8 ①: 以前は属性・文字の getter の名前と {@code .node.} の綴りだけを見て、局所の名前・別の補助
     * （{@code DomUtils}）を通した読み・節の生成を数えなかった（計画書 §1.5 ⑤）。今はコンパイルしたクラスの定数プールの DOM の型のメンバーを
     * 数える（{@link BoundaryGuards.Guard#DOM_READ}）。M9-3D（決定 DN）: 節の番号と鍵（{@code HtmlNode#key}・{@code #paintHandle} ほか）も数える
     * （確定したフレームは箱が写した番号と鍵を読み、生きた DOM を読まない）。
     */
    @Test
    void paintAndLayoutDoNotReadTheDom() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DOM_READ, "描画・レイアウトが DOM の型のメンバーを読んでいる（箱の木が写した値を読む。決定 F・M8-8 ②）");
    }

    /** 要素の名前（{@code HtmlNode#tag}）と節から引く要素の定義の読みは上限で止める（M9-3C で 0。箱が写した {@code def} を読む）。 */
    @Test
    void elementNamesAreReadOnlyUnderTheCeilings() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DOM_TAG, "描画・レイアウトが要素の名前・節の要素の定義を新しく読んでいる（箱の def を読む。M9-3C で 0）");
    }

    // ---- 6b. レイアウトと描画の境界（M8-3。決定 DA・DC。式と表は BoundaryGuards） ----

    /** レイアウトは物理の辺・寸法・事実を論理の読み口 {@code LogicalBox} と許した境界の外で読まない（M8-5 で 0。新しい読み手は 0）。 */
    @Test
    void layoutReadsPhysicalStyleOnlyThroughLogicalBox() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PHYSICAL_STYLE, "レイアウトが物理のスタイルを LogicalBox の外で読んでいる（論理の辺で読む）");
    }

    /** {@code box.overflowX/Y} を直に読まない（paint containment の正規化を迂回する。{@code facts.overflowX/Y} を読む）。 */
    @Test
    void layoutReadsOverflowThroughStyleFacts() throws IOException {
        assertBoundary(BoundaryGuards.Guard.OVERFLOW_BYPASS, "box.overflowX/Y を直に読んでいる（facts.overflowX/Y を読む）");
    }

    /** 前の断片を DOM の節の同一性だけで照らさない（同じ要素の擬似要素の箱を取り違える。{@code pseudo} も照らす）。 */
    @Test
    void priorFragmentsAreMatchedWithTheirPseudoKind() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PRIOR_WITHOUT_PSEUDO, "前の断片を node == だけで照らしている（pseudo も照らす）");
    }

    /** レイアウトと描画は CSS の値を文字列から読み直さない（型付きの群の値を読む。決定 DB）。 */
    @Test
    void layoutAndPaintDoNotReparseCssStrings() throws IOException {
        assertBoundary(BoundaryGuards.Guard.CSS_STRING_PARSE, "レイアウト・描画が CSS の値を文字列から読み直している（型付きの値を読む）");
    }

    /**
     * 宣言の前処理・展開・確かめの経路は字句を読み直さない（M8-4 ①: 解析で読んだ {@code ParsedValue} を通す。以前は受け取るかの照合・
     * 展開・展開した値の照合のたびに読み直し、文書を開く経路でスタイルシートの字数の約 1.8 倍を余分に読んでいた）。
     */
    @Test
    void declarationPathDoesNotRetokenizeValues() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DECLARATION_RETOKENIZE, "宣言の経路が字句を読み直している（ParsedValue を通す）");
    }

    /**
     * ベースラインの式（行に揃える・字を描くベースライン・半分の行間・行の中の置き方・合成）の名前。描画の命令の欄 {@code runBaseline(i)} は
     * 読むだけなので当てない。
     */
    static final Pattern BASELINE_FORMULA = Pattern.compile(
            "\\bBaselines\\b|\\b(alignBaseline|leadingAbove|centralBaseline|baselineOf|itemBaseline)\\b|InlineFlow\\.runBaseline");

    /**
     * ベースラインの規則は {@code Baselines} の 1 か所（M8-6 ④・決定 DA）: 描画（{@code core/paint}）とはみ出しの計算
     * （{@code ScrollableOverflow}）はレイアウトが行の片に記録した文字の並びの位置を読むだけで、式を写さない。レイアウトの中でも式の名前を
     * 持つメソッドを {@code Baselines} の外に定義しない（以前は 6 か所に写しがあり、中央のベースラインを直すと写しの一部を直し忘れた）。
     */
    @Test
    void baselineFormulasLiveInOnePlace() throws IOException {
        Path main = repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/core");
        List<String> bad = new ArrayList<>(checkCodeLines(main.resolve("paint"), BASELINE_FORMULA));
        bad.addAll(checkCodeLines(main.resolve("layout/fragment/ScrollableOverflow.java"), BASELINE_FORMULA));
        // はみ出しの計算は書体を引いて文字の並びを測り直さない（字の下も行の片の記録 descent を読む）
        bad.addAll(checkCodeLines(main.resolve("layout/fragment/ScrollableOverflow.java"), Pattern.compile("\\.face\\(")));
        Pattern definition = Pattern.compile("\\bstatic\\s+\\w+\\s+(alignBaseline|runBaseline|leadingAbove|centralBaseline|baselineOf|itemBaseline|baselineY|synthesize)\\s*\\(");
        for (String hit : checkCodeLines(main, definition)) {
            if (!hit.replace('\\', '/').startsWith("layout/fragment/Baselines.java:")) bad.add(hit);
        }
        assertEquals(List.of(), bad, "ベースラインの式が Baselines の外にある（描画とはみ出しは行の片の記録を読む。M8-6 ④）");
    }

    /**
     * ベースラインの式は名前でなく形でも見る（M8-8 ①: 描画に名前の違う予備の式〔{@code (h + ascent - descent) / 2}〕が残っていた。§1.5 ⑩）。
     * 描画とはみ出しの計算の中の、ascent と descent を同じ式で半分にする行を上限で止める（M8-8 ⑤ で 0）。
     */
    @Test
    void baselineFormulaShapesStayBounded() throws IOException {
        assertBoundary(BoundaryGuards.Guard.BASELINE_SHAPE, "描画が ascent・descent を半分にして縦に置く式を新しく持った（行の片の記録を読む）");
    }

    /**
     * レイアウトは出力を論理の軸のまま出し、物理の枠へは描画の出口が写す（決定 DA。M8-8 ⑤・§1.5 ⑩）。許した境界は流れの外の箱の余白だけ。
     */
    @Test
    void layoutLeavesPhysicalMappingToTheExit() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PHYSICAL_OUT, "レイアウトが出力を物理の枠へ写している（論理のまま出し、SceneEmitter が写す）");
    }

    /** 単位の表は {@code CssUnits} の 1 か所（決定 DB）。外の単位の名前の照合を上限で止める（M8-8 ①。§1.5 ⑦）。 */
    @Test
    void unitNamesAreMatchedOnlyInCssUnits() throws IOException {
        assertBoundary(BoundaryGuards.Guard.UNIT_TABLE, "CssUnits の外で単位の名前を照らしている（単位は CssUnits・CssMath で読む）");
    }

    /**
     * 描画とレイアウトは文字列を受け取る {@code core.css}・{@code core.media} の補助を通して CSS の値を読み直さない（M8-8 ①: 綴りで見る
     * {@code css-parse} は {@code ImageSources}・{@code TransformOrigin} の中を数えなかった。§1.5 ⑦⑧）。
     */
    @Test
    void paintAndLayoutDoNotReparseThroughCssHelpers() throws IOException {
        assertBoundary(BoundaryGuards.Guard.CSS_HELPER, "描画・レイアウトが文字列を受け取る CSS の補助を新しく呼んでいる（型付きの値を読む）");
    }

    /** 型の参照の番人は局所の名前・メソッド参照・org.w3c.dom の口を持ち主の型で数え（節の番号と鍵も。M9-3D）、値の読みでない口は数えない。 */
    @Test
    void classGuardsCountMembersByOwnerType() throws IOException {
        ClassRefs.Refs refs;
        try (var in = BoundaryFixture.class.getResourceAsStream("BoundaryFixture.class")) {
            refs = ClassRefs.read(in);
        }
        assertEquals(List.of("HtmlNode#parent", "HtmlNode#paintHandle", "HtmlNode#key", "Element#getAttribute"), BoundaryGuards.Guard.DOM_READ.members(refs).stream().sorted(
                java.util.Comparator.reverseOrder()).toList());
        assertEquals(Set.of("HtmlNode#tag", "HtmlNode#is", "HtmlNode#definition"), Set.copyOf(BoundaryGuards.Guard.DOM_TAG.members(refs)));
        assertEquals(List.of("LengthResolver#parseDim"), BoundaryGuards.Guard.CSS_HELPER.members(refs));
    }

    private static void assertBoundary(BoundaryGuards.Guard g, String message) throws IOException {
        Path main = RatchetSupport.mainRoot();
        if (RatchetSupport.UPDATE) {
            BoundaryGuards.update(main);
            return;
        }
        assertEquals(List.of(), BoundaryGuards.check(g, BoundaryGuards.measure(g, main), BoundaryGuards.ceilings(g)),
                message + "（表 " + BoundaryGuards.TABLE + "。M8-3）");
    }

    /** 境界の番人は、合成のソースの新しい読み手を数え、許した境界と注釈は数えない（番人が空振りしていないことの確認）。 */
    @Test
    void boundaryGuardsCatchNewReaders() throws IOException {
        String physical = "class A { float f(Style st, LayoutFragment f) { var b = st.box; return len(st.box.marginTop) + b.paddingLeft"
                + " + (st.facts.widthAuto ? 1 : 0) + f.marginLeft + iw.marginLeft(); /* st.box.marginTop */ } }";
        String overflow = "class B { boolean v(Style st) { return st.box.overflowX == null && st.facts.overflowY == null; } }";
        String prior = "class C { X f(Y prior, Z box) { if (prior.box.node == box.node) return 1;\n"
                + " if (p.box.node == box.node && p.box.pseudo == box.pseudo) return 2; } }";
        String parse = "class D { float f(String v) { return v.trim().equals(\"auto\") ? 0 : Float.parseFloat(v.split(\" \")[0]); } }";
        String units = "class E { float f(String v) { if (v.endsWith(\"rem\")) return 1; return switch (v) { case \"px\", \"em\" -> 2; default -> 3; }; }\n"
                + " String g() { return \"px\"; /* v.endsWith(\"em\") */ } }";
        String baseline = "class F { float y(Face face, float lh) { float asc = face.ascent(1), d = face.descent(1); float a = (lh + asc - d) / 2f;\n"
                + " return a + (lh - (face.ascent(1) + face.descent(1))) * 0.5f; }\n float z(float ascent, float descent) { return ascent - descent; } }";
        String exit = "class G { float[] f(int wm) { return WritingModeConverter.rect(wm, 0, 0, 1, 1, 2, 2); }\n"
                + " float g(int wm) { return WritingModeConverter.logicalX(wm, 0, 0, 0, 0, 0, 0); } }";
        RatchetSupport.withTempSources(Map.of("core/layout/fragment/A.java", physical, "core/layout/fragment/G.java", exit, "core/layout/fragment/LogicalBox.java", physical,
                "core/box/B.java", overflow, "core/layout/fragment/C.java", prior, "core/paint/D.java", parse, "core/media/E.java", units,
                "core/paint/F.java", baseline, "core/kernel/style/CssUnits.java", units), dir -> {
            assertEquals(Map.of("core/layout/fragment/A.java", 3), BoundaryGuards.measure(BoundaryGuards.Guard.PHYSICAL_STYLE, dir),
                    "box の物理の欄・局所の名前・物理の事実を数え、断片の位置・メソッド・注釈・LogicalBox は数えない");
            assertEquals(Map.of("core/box/B.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.OVERFLOW_BYPASS, dir));
            assertEquals(Map.of("core/layout/fragment/C.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.PRIOR_WITHOUT_PSEUDO, dir));
            assertEquals(Map.of("core/paint/D.java", 4), BoundaryGuards.measure(BoundaryGuards.Guard.CSS_STRING_PARSE, dir));
            assertEquals(Map.of(), BoundaryGuards.measure(BoundaryGuards.Guard.DECLARATION_RETOKENIZE, dir), "宣言の経路の外は数えない");
            assertEquals(Map.of("core/media/E.java", 2), BoundaryGuards.measure(BoundaryGuards.Guard.UNIT_TABLE, dir),
                    "単位の照合を数え、出力の綴り・注釈・CssUnits は数えない");
            assertEquals(Map.of("core/paint/F.java", 2), BoundaryGuards.measure(BoundaryGuards.Guard.BASELINE_SHAPE, dir),
                    "書体の ascent と descent を同じ行で半分にする式を数える（受けた局所の名前に依らない。半分にしない式は数えない）");
            assertEquals(Map.of("core/layout/fragment/G.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.PHYSICAL_OUT, dir),
                    "物理への写しを数え、論理への写しは数えない");
            assertEquals(List.of("core/paint/D.java: 4 件（上限 0）— 新しい読み手を足さない"),
                    BoundaryGuards.check(BoundaryGuards.Guard.CSS_STRING_PARSE, Map.of("core/paint/D.java", 4), Map.of()));
        });
    }

    // ---- 7. 新経路はプロセス共有の切り替え・可変状態を読まない（M2c） ----

    /**
     * プロセスに 1 つの状態・切り替えを持つと決めたファイル（全モジュールの本体からのリポジトリ相対パス）。ここに無いファイルは
     * {@link #newPathDoesNotReadProcessSwitches} が見張る（M7-0・決定 CY: 以前は新経路のソースを手で足す一覧 {@code NEW_PATH_SOURCES} で、
     * 足し忘れたクラスは見張られなかった。今は新しいクラスを足さなくても見張る）。どれも {@code StaticStateRatchetTest}・
     * {@code ModStaticStateRatchetTest} の表に分類と理由がある（文脈の口・書体の目録・計測・MOD のゲームのクライアントとサーバーの登録簿ほか）。
     * 切り替えを読まなくなったファイルは一覧から外す（{@link #newPathDoesNotReadProcessSwitches} が古い行を落とす）。
     */
    static final List<String> PROCESS_SWITCH_HOLDERS = List.of(
            "core/src/main/java/com/nishiyu/enderframelib/core/EngineContext.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/css/GlyphUnits.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/diag/StageProfiler.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/BindingHooks.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/node/DomUtils.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/node/HostSyntax.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/node/VoidElements.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/parser/CharacterReferences.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/node/ElementRegistry.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/dom/parser/HtmlParser.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/layout/LayoutTaskPool.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/paint/PaintServices.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/paint/port/GpuCoverage.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/paint/software/SoftwareScene3DRasterizer.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/raster/ImageDecoder.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/raster/svg/SvgSources.java",
                        "core/src/main/java/com/nishiyu/enderframelib/core/text/font/FontFaceRules.java",
            "core/src/main/java/com/nishiyu/enderframelib/core/text/font/SystemFonts.java");

    /**
     * 近道・切り分けの切り替え（{@code Shortcut}・{@code EngineFlags}・文脈の {@code ContextFlags} とその読み口 {@code ctx.flags()}・{@code EngineContext.current().flags()}）・
     * {@code static volatile}・{@code ThreadLocal}。描画命令の {@code flags()}（座標の基準の印）は切り替えではないので数えない。
     */
    private static final Pattern PROCESS_SWITCH_READ = Pattern.compile(
            "\\b(Shortcut|EngineFlags|ContextFlags|ThreadLocal)\\b|\\bstatic\\s+volatile\\b|parentRelativeSource|\\b(ctx|context|current\\(\\))\\.flags\\(\\)");

    @Test
    void newPathDoesNotReadProcessSwitches() throws IOException {
        List<String> bad = new ArrayList<>();
        Set<String> holders = new TreeSet<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                List<String> hits = checkCodeLines(f, PROCESS_SWITCH_READ);
                if (hits.isEmpty()) continue;
                String rel = RatchetSupport.rel(repoRoot(), f);
                if (PROCESS_SWITCH_HOLDERS.contains(rel)) holders.add(rel);
                else for (String h : hits) bad.add(rel + " " + h);
            }
        }
        for (String h : PROCESS_SWITCH_HOLDERS) if (!holders.contains(h)) bad.add("一覧の行が古い（もう切り替えを読まない・無い。一覧から外す）: " + h);
        assertEquals(List.of(), bad, "プロセス共有の切り替え・可変状態を読んでいる（計画書 §5-4。状態は 1 ビューに閉じる。プロセスに 1 つの状態なら"
                + " static の表に分類して PROCESS_SWITCH_HOLDERS へ）");
    }

    /** プロセスの文脈（global）の差し込み口を書き換える呼び出し。 */
    private static final Pattern GLOBAL_CONTEXT_WRITE = Pattern.compile("\\bglobal\\(\\)\\s*\\.\\s*updateHost\\b");

    /**
     * エンジンのモジュールはプロセスの文脈（{@code EngineContext.global()}）を書き換えない（計画書 M6a-0）: 面の翻訳・資源・{@code @font-face} の
     * 登録簿は面ごとの文脈が持つ（以前は面を作るたびに JVM 全体の翻訳・資源を書き換え、後の面が前の面を上書きした）。global を書き換えるのは
     * プロセスのホスト（MOD の初期化など、エンジンの外）だけ。
     */
    @Test
    void engineModulesDoNotRewriteTheGlobalContext() throws IOException {
        assertTrue(GLOBAL_CONTEXT_WRITE.matcher("EngineContext.global().updateHost(h -> h)").find(), "検査器が書き換えを見つける");
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                for (String h : checkCodeLines(f, GLOBAL_CONTEXT_WRITE)) bad.add(RatchetSupport.rel(repoRoot(), f) + " " + h);
            }
        }
        assertEquals(List.of(), bad, "エンジンがプロセスの文脈を書き換えている（面ごとの文脈 EngineContext(HostServices) へ渡す。M6a-0）");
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
        return RatchetSupport.typeNameHits(base, names);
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
            bad.addAll(nativeBridgeOrProcessUses(repoRoot().resolve(root)));
        }
        assertEquals(List.of(), bad, ":core 系に JNA・ProcessBuilder・Runtime.exec・jdk.httpserver が戻った（動画の DLL・中継・yt-dlp は MOD の実装だけ。M6e）");
    }

    /** エンジンのモジュールはネイティブのライブラリを同梱しない（動画は OS のデコーダ。M6i ④。MOD の同梱と HTTP サーバーは MOD の {@code ModHealthRatchetTest}）。 */
    @Test
    void noModuleBundlesNativeLibraries() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String module : List.of("core", "core-gl", "core-vulkan", "core-lwjgl", "core-desktop")) {
            Path res = repoRoot().resolve(module + "/src/main/resources");
            if (!Files.isDirectory(res)) continue;
            try (var files = Files.walk(res)) {
                files.filter(Files::isRegularFile).map(p -> res.relativize(p).toString().replace('\\', '/'))
                        .filter(p -> p.matches("(?i).*\\.(dll|so|dylib|jnilib)(\\.\\d+)*$")).forEach(p -> bad.add(module + ": " + p));
            }
        }
        assertEquals(List.of(), bad, "同梱のネイティブが戻った（動画は Java の分離器と OS のデコーダ。lunex_video.dll は M6i ④ で消した）");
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

    // ---- 9. MOD の旧レンダラが戻らない（M3a の完了ゲート。計画書 §3.3） ----

    /** M3a で消した MOD の旧レンダラの型と、旧レンダラへ切り替える設定。識別子として現れたら失敗（注釈と文字列は数えない）。 */
    static final List<String> LEGACY_MOD_RENDERER_TYPES = List.of(
            "DisplayItemDrawer", "LayerCompositor", "WebSdfShader", "TextElementRenderer", "OutlineTextRenderer",
            "BackgroundRenderer", "ControlElementRenderer", "MediaElementRenderer", "RoundedRectRasterizer", "RasterTextures",
            "CoreGpuSurface", "McMediaImages", "useCoreBackend", "useSdfShader");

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

    // ---- 10. DOM の木の形を写した番号の表が戻らない（M5-1。計画書 §3.7） ----

    /**
     * M5-1 で消した、DOM の木の形（親・子・兄弟）とタグ・id・Bloom をオフヒープの列に写して子の並びと二重に同期していた型。
     * 番号は {@code NodeIds}（番号と世代だけ）、木の形の正本は子の並び、セレクタの足切りは {@code SelectorIndex}。
     */
    static final List<String> LEGACY_DOM_ARENA_TYPES = List.of("DocumentArena");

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
     * （{@code import static ...style.Css.*} の入口を 1 つにするため。宣言の表から生成する。M7-1）、欄も {@code self()} の下向きのキャストも無い。
     */
    static final Map<String, String> SINGLE_CHILD_SUPERCLASS_ALLOWED = Map.of(
            "BoxProperties", "生成物の静的メソッドの群（Css の鎖）", "BorderProperties", "生成物の静的メソッドの群（Css の鎖）",
            "VisualProperties", "生成物の静的メソッドの群（Css の鎖）", "FlexGridProperties", "生成物の静的メソッドの群（Css の鎖）",
            "TextProperties", "生成物の静的メソッドの群（Css の鎖）", "OtherProperties", "生成物の静的メソッドの群（Css の鎖）",
            "BitmapFontFace", "ホストが継ぐ書体の拡張点（:core の中の子は FontFace.FALLBACK だけ、MOD の McFontResolver がもう 1 つ。M6a-2 で MOD を走査しなくなった）");

    /** 抽象の上位クラスのうち、継ぐ型（名前のある子と匿名の子）がちょうど 1 つのもの（{@code 型名 ← 子}）。源は注釈と文字列を除いた本文。 */
    static List<String> singleChildSuperclasses(Map<String, String> codeByFile) {
        return RatchetSupport.singleChildSuperclasses(codeByFile);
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
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M4_3A_DELETED_TYPES));
        // MOD の側（EditBox・SelectPopup・UiFocus を直接持たない）は MOD の ModHealthRatchetTest が見る（M6a-2）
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
        List<String> roots = allSourceRoots();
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
                com.nishiyu.enderframelib.core.css.MotionCurve.class)) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (LOGIC_SIDE_STATE_TYPES.contains(f.getType().getSimpleName())) bad.add(c.getSimpleName() + "#" + f.getName() + ": " + f.getType().getSimpleName());
            }
        }
        assertEquals(List.of(), bad, "描画の側が論理の側の可変の状態を読んだ（フレームの値の不変の写しだけを読む。計画書 §3.6 M4-5a）");
    }

    /**
     * M3f-6: 窓のホストの描画の側（{@code StandaloneHost#draw}）は、論理の側が確定したフレーム（{@code EngineView#committedFrame}）と自分の
     * 描画の状態だけを読み、論理の側のコード（ビューのほかの口・入力の振り分け・タイマー・3D・論理の側の欄）を呼ばない。論理の側をワーカーで
     * 動かすと、描画のスレッドで論理が動くのはここからだけなので、本体を読んで確かめる（計画書 §3.5c の完了ゲート）。描いた値（描く時刻の不変の
     * フレーム）をビューへ知らせる {@code EngineView#noteDrawn} だけは許す（書くだけで論理の側を読まない。当たり判定が描いた時刻で当てる。M9-4 ⑥）。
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
        while (m.find()) if (!m.group(1).equals("committedFrame") && !m.group(1).equals("noteDrawn")) bad.add("ui." + m.group(1));
        Matcher logic = Pattern.compile("\\b(router|input|loop|tick|facts|redraw|animating|compositorUntil|lastPaintVersion|lastSceneRoot|committedOnce"
                + "|sceneSignature|lastNow|framed|timings|flushInvalidation|timers|scene3d)\\b").matcher(body);
        while (logic.find()) bad.add(logic.group(1));
        assertEquals(List.of(), bad, "窓のホストの描画の側が論理の側を読んだ・呼んだ（確定したフレームだけを読む。計画書 §3.5c M3f-6）");
    }

    /**
     * M3d-6・M9-4 ⑦: 補間（不透明度・変形・文字色・背景色の遷移とキーフレーム）の表はビューの {@code MotionTable} の 1 つだけで、書き手は
     * {@code StyleAnimator} の 1 つ。始まりはスタイルの解決の段が解き直した節の新旧の {@code Style}（群の {@code ==}）から決まり、曲線を作る
     * （{@code MotionCurve.next}・{@code MotionCurve.of}）のは書き手の部品 {@code ChannelCurves} だけ。描画の側（走査器とその部品）・当たり判定・
     * CSSOM は property tree の動いている値（{@code MotionFrame} の不変の曲線）を自分の時刻で引くだけ。
     *
     * <p>以前は、描くときに項目ごとの 10 欄を前の目標と比べて補間を始めた（{@code CssAnimator.AnimState#hasTargetChanged}・描画の側の表
     * {@code AnimationStates}・{@code SceneSource#animations}）。論理の側は前後のシーンの層を位置で対にしてたどり（{@code AnchorMotion}・
     * {@code WalkMotion#pair}）、走査器は見えない節の始まりのために描く範囲の外を組んだ（{@code SceneWalker#walkMotionOnly}）。それらの型と口が
     * 戻ったら落ちる。走査器とその部品が補間の書き手・表を呼ぶ形、ビューの側（{@code common/}・MOD）が補間の値を読む形、本体の
     * {@code ChannelCurves} の外で曲線を作る形（2 本目の持ち手。M9-4 ⑦ で {@code StyleMotion} を消した）も落とす。</p>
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
        Pattern logic = Pattern.compile("\\b(StyleAnimator|MotionTable|ChannelCurves|observeChannels)\\b");
        for (String f : List.of("SceneWalker", "WalkPoses", "WalkAnchor", "WalkMotion", "WalkBox", "MotionDamage", "OutsideSceneRecord", "BackdropRecord",
                "SceneTraversal", "ItemComposer", "SceneSource", "RenderFrame")) {
            for (String hit : checkCodeLines(repoRoot().resolve(paint + f + ".java"), logic)) bad.add(hit);
        }
        Pattern reads = Pattern.compile("\\bAnimatedValues\\b");
        for (String hit : checkCodeLines(repoRoot().resolve("core/src/main/java/com/nishiyu/enderframelib/common"), reads)) bad.add("common/" + hit);
        Pattern builds = Pattern.compile("\\bMotionCurve\\s*\\.\\s*(next|of)\\s*\\(");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), builds)) {
                if (!hit.replace('\\', '/').contains("core/css/ChannelCurves.java:")) bad.add(root + "/" + hit);
            }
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

    /**
     * M3b-4.18・4.24b: 走査器は項目の親・保持層の範囲を、シーンのたどり（{@code SceneTraversal}）が渡す錨と入れ子から読む（以前は列の階層
     * {@code FrameStructure}）。列から鍵・ID で引き直す索引（{@code ScrollContentRanges}・走査器の鍵の表・文字列の鍵 {@code PaintKeys.keyOf}）を戻さない。
     */
    @Test
    void walkerReadsTheTraversalNotKeyIndexes() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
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
        List<String> roots = allSourceRoots();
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
        List<String> roots = allSourceRoots();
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
                "OutsideSceneRecord", "SceneDamage", "HostContentCollector", "software/SceneRasterizer", "software/ItemRaster",
                "software/TextRaster", "software/ItemClips", "emit/ShapeGeometry", "emit/GpuAttempt", "gpu/GpuCanvas")) {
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
        List<String> roots = allSourceRoots();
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
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B430C_DELETED_TYPES));
        for (String hit : checkTypeNames(repoRoot().resolve("core/src/testFixtures/java"), List.of("RenderMeta", "RenderHints"))) {
            bad.add("core/src/testFixtures/java/" + hit);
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
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("RenderHints")));
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        bad.addAll(checkCodeLines(repoRoot().resolve(paint), Pattern.compile("\\b(withHints|hintsReuse|reuseCandidate)\\(|\\.hints\\(\\)\\.")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/MetaWords.java"), Pattern.compile("\\bnew RenderMeta\\(|static RenderMeta ")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "scene/DrawOpsBuilder.java"),
                Pattern.compile("RenderMeta\\[\\]|\\bsetMeta\\(|public RenderMeta meta\\(")));
        assertEquals(List.of(), bad, "付帯情報のオブジェクトか、メタを値に戻す口が戻った（付帯情報は語へ直接書く。計画書 §3.4 M3b-4.30d）");
    }

    /**
     * M9-3B ②: 描く項目は属性の写しの文字列の表（{@code events}）を持たない。置換の中身は型の値（{@code ItemContent}: 動画・キャンバス・
     * 3D の世界・ホストの場面）で渡し、当たり判定・ホストの入力は要素の写し（{@code SceneLayer#values}）を読む。項目の型・命令の列・生成器・
     * ホストの中身の口に文字列の表と {@code events} の口を戻さない（MOD・テストの道具も読まない）。
     */
    @Test
    void itemAttributeTableStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        String paint = "core/src/main/java/com/nishiyu/enderframelib/core/paint/";
        Pattern table = Pattern.compile("Map<String,\\s*String>|\\bHAS_EVENTS\\b|\\bevents\\(\\)");
        for (String f : List.of("model/PaintItem.java", "model/HostContent.java", "scene/OpItem.java", "scene/DrawOps.java",
                "scene/DrawOpsBuilder.java", "OpList.java", "ItemProps.java", "OverlayOps.java", "resource/HostTextures.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), table));
        }
        // 生成器は要素の属性の写し（DomValues）を読んでよいが、項目へ写す口は持たない
        Pattern copy = Pattern.compile("\\bHAS_EVENTS\\b|\\bevents\\(\\)|\\.put\\(\"(media-|canvas-|data-|on)");
        for (String f : List.of("PaintSupport.java", "ControlPainter.java", "BoxItemPainter.java", "LayerImagePainter.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(paint + f), copy));
        }
        Pattern read = Pattern.compile("\\b(it|el|item|c|p|phItem|mp3|wav|gif)\\.events\\(\\)");
        for (String root : allSourceRoots()) bad.addAll(checkCodeLines(repoRoot().resolve(root), read));
        bad.addAll(checkCodeLines(repoRoot().resolve("core/src/testFixtures/java/com/nishiyu/enderframelib/common/TestItem.java"), table));
        assertEquals(List.of(), bad, "描く項目の属性の表が戻った（置換の中身は ItemContent の型で渡す。計画書 §3.5 M9-3B ②）");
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

    /**
     * M3b-4.24b: 走査器がシーンを直接たどるので、一時アダプタ（{@code SceneDisplayListAdapter}・親つきの箱 {@code SceneAdapterBox}・組み立て
     * {@code OpComposer}・受け口 {@code ItemSink}）・描画器の準備が組む列 {@code FrameComposer}・列の階層 {@code FrameStructure} を戻さない。
     * たどりの箱 {@code WalkBox} を読むのはたどりの部品だけ（残す部品〔項目の生成器・{@code LayerOps}・{@code SceneDamage}〕は {@code SceneLayer} と
     * 明示した置き場所を読む。計画書 §1.4 の 4）。
     */
    static final Set<String> WALK_BOX_READERS = Set.of(
            "WalkBox.java", "WalkSupport.java", "SceneTraversal.java", "ItemComposer.java",
            "ClipTextMasks.java"); // background-clip: text のマスクの文字を走査の間だけ組む部品（M9-3B ②）

    @Test
    void legacySceneAdapterTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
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
            "CssAnimator", "AnimationStates", "AnchorMotion", // M3d-6: 補間の表は論理の側の 1 つ（M9-4 ⑦ から MotionTable）
            "StandaloneView", // M4-4b: 窓のホストは StandaloneHost（入力の振り分けは InputRouter）
            "ShorthandPlan", // M5-8b: ショートハンドは解析のときに展開する（Shorthands）。要素ごとの展開とその記憶は無い
            "DynamicSceneState", // M3d-3: フレームの値は property tree（PropertyTrees。層を置く式は ScrollTree#place の 1 か所）
            "GpuTreeStore", // M3d-4: GPU は平坦な記録の表（GpuRecords・GpuRecordStore）。階層と補間は CPU の property tree が解く（決定 BL）
            "TransformOverride", // M3d-4: 当たり判定・CSSOM の今の姿勢は変形の木（TransformTree#local）の 1 つの口
            "StyleSet", // M3f-4: 照合は MatchedRules、カスケードは StyleResolver#cascade（対話の規則の判定を解いて捨てる包みを消した）
            "DocumentPseudoClass", // M7-4a: 文書の状態の擬似クラスは SelectorToken の条件のビット（Selector.Condition）
            // M8-2: 縦書きは論理の座標で組む（書字方向の根は OrthogonalFlow、物理の辺は LogicalBox、出口の写しは WritingModeConverter）。
            // 回転して包む箱と軸を入れ替えたスタイルは無い
            "OrthogonalBoxes", "OrthogonalStyles");

    /** 付加の入力の排他スロット {@code ConstraintSpace.Extra} と、段組の後処理スライスの印 {@code Multicol.Slice}（M8-7。決定 CV）。断片化の印は {@code BreakToken}、付加の入力は {@code ConstraintSpace.Extras}。 */
    static final List<String> M8_7_DELETED_FRAGMENTATION_TYPES = List.of("Extra", "Slice");
    /** 窓の方式の段組の型（M8-7 ⑧ で上から組む断片化〔{@code Fragmenter}・{@code ColumnFlow}〕へ一括で切り替えて消した）。 */
    static final List<String> M8_7_DELETED_WINDOW_TYPES = List.of("ColumnAtoms", "ColumnPacking", "ColumnSlicer", "ColumnRows", "ColumnNest",
            "ColumnOof", "withRest", "priorOfParts");

    /**
     * M9-4 ⑦（2026-12-17）で消した補間の 2 本目の持ち手: 描画の側のチャネルの曲線を作った {@code StyleMotion} と、それが次のフレームの初めに
     * 引き取ったスタイルの変化の記録 {@code StyleMotionLog}（曲線は書き手 {@code StyleAnimator} が同じ始動の時点に作り {@code MotionTable} に載せる）。
     */
    static final List<String> M9_4_DELETED_MOTION_TYPES = List.of("StyleMotion", "StyleMotionLog");
    /** M9-3C で消した要素の名前の判定（性質は要素の定義 {@code ElementDefinition} の欄、引くのは {@code ElementRegistry} だけ）。 */
    static final List<String> M9_3C_DELETED_ELEMENT_TYPES = List.of("ElementTraits", "ReplacedElements");
    /** M9-3B ②（2026-12-16）: エンジン独自の属性 {@code <img data-hit-alpha>} の透過の当たり判定（決定 CH。要るなら利用者の Java の側で持つ）。 */
    static final List<String> M9_3B_DELETED_HIT_ALPHA_TYPES = List.of("AlphaMask", "AlphaMaskProvider", "AlphaMasks", "AlphaHitTest");

    /**
     * 消した型の表（M7-0: 段ごとに同じ形で散っていた 9 本の番人〔{@code legacy*StaysGone}・{@code domArenaCopyStaysGone}・
     * {@code unwiredAndRemovedTypesStayGone}〕を 1 つにした）。鍵は消した段と行き先、値は識別子として戻ってはならない型の名前。
     * 戻すなら本流へ接続してから表を外す（計画書 §5 運用ルール 7）。
     */
    static final Map<String, List<String>> REMOVED_TYPES = Map.ofEntries(
            Map.entry("旧レイアウト経路（M2c-3）", LEGACY_PATH_TYPES),
            Map.entry("MOD の旧レンダラ（M3a。面はコアの描画だけが描く）", LEGACY_MOD_RENDERER_TYPES),
            Map.entry("描画用の木・TreePainter・FragSeq（M3b-2）", M3B2_DELETED_TYPES),
            Map.entry("旧問い合わせ型（M3b-3）", M3B3_DELETED_TYPES),
            Map.entry("描画の駆動・差分の型（M3b-4b-4a。走査器と SceneDamage）", M3B4B4A_DELETED_TYPES),
            Map.entry("静止フレーム・変化を見る型（M3b-4b-4b。静止の判定は描画器の needsRepaint）", M3B4B4B_DELETED_TYPES),
            Map.entry("DOM の木を写した番号の表（M5-1）", LEGACY_DOM_ARENA_TYPES),
            Map.entry("TextShaper の記憶の型（M5-5）", M5_5_DELETED_TEXT_TYPES),
            Map.entry("使い手の無い部品・消した型（2026-11-30 の棚卸しほか）", UNWIRED_OR_REMOVED_TYPES),
            Map.entry("ConstraintSpace.Extra の排他スロットと Multicol.Slice（M8-7。BreakToken と合成できる Extras へ）", M8_7_DELETED_FRAGMENTATION_TYPES),
            Map.entry("窓の方式の段組（M8-7 ⑧。上から組む断片化へ）", M8_7_DELETED_WINDOW_TYPES),
            Map.entry("要素の名前の判定（M9-3C・決定 DM。要素定義の登録表 ElementRegistry と StandardElements へ）", M9_3C_DELETED_ELEMENT_TYPES),
            Map.entry("画像の透過の当たり判定 data-hit-alpha（M9-3B ②・決定 CH。独自の属性を撤去）", M9_3B_DELETED_HIT_ALPHA_TYPES),
            Map.entry("補間の 2 本目の持ち手（M9-4 ⑦。書き手 StyleAnimator と表 MotionTable の 1 つへ）", M9_4_DELETED_MOTION_TYPES));

    /** 全モジュールの本体とテスト・ベンチ・見本のソースの根。 */
    static List<String> allSourceRoots() {
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java"));
        return roots;
    }

    @Test
    void removedTypesStayGone() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : allSourceRoots()) {
            for (var e : new TreeMap<>(REMOVED_TYPES).entrySet()) {
                for (String hit : checkTypeNames(repoRoot().resolve(root), e.getValue())) bad.add(e.getKey() + ": " + root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "消した型が戻った（戻すなら本流へ接続してから REMOVED_TYPES を外す。計画書 §5 運用ルール 7）");
    }

    /** エンジンは独自の属性 {@code data-hit-alpha} を読まない（決定 CH。機能は利用者の Java の API の側で持つ。M9-3B ②）。 */
    @Test
    void hitAlphaAttributeStaysGone() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) bad.addAll(checkCodeLines(repoRoot().resolve(root), Pattern.compile("data-hit-alpha|hitAlpha")));
        assertEquals(List.of(), bad, "独自の属性 data-hit-alpha の読み手が戻った（決定 CH）");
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
    static final Pattern DOM_DIRTY_MARK = Pattern.compile("(?<![a-z])dirty|Dirty|DIRTY"); // 小文字の綴りは語の頭だけ（M7-0。小文字に続けば別の語）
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
    static final Pattern VERSION_COUNTER = Pattern.compile("(?<![a-z])version|Version|VERSION"); // 小文字の綴りは語の頭だけ（M7-0。conversion は版の数でない）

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
                "class Rules {\n  /** version は注釈なので数えない */\n  private int indexedVersion = -1;\n  int attrVersion() { return 0; }\n"
                        + "  float conversion = 1;\n  int inversionCount;\n}"),
                dir -> assertEquals(2, checkCodeLines(dir, VERSION_COUNTER).size(), "注釈の外の版の数を数える（conversion・inversion は数えない）"));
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
