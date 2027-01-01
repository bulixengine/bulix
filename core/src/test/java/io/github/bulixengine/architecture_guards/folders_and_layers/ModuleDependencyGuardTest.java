package io.github.bulixengine.architecture_guards.folders_and_layers;

import static io.github.bulixengine.architecture_guards.ArchitectureSources.ALL_MODULE_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.FFM_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.PURE_JAVA_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.allSourceRoots;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkTypeNames;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.repoRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.architecture_guards.code_shape.EngineNameRatchetTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 依存の向きの番人: {@code :core} は Minecraft・上位層・プレビュー API・LWJGL・ネイティブの橋に依らず、ホストの名前を持たない。GPU と CPU の
 * 描画器は呼び合わず、試験だけの型は本体に現れない。
 */
class ModuleDependencyGuardTest {

    static List<String> checkCorePurity(Path root) throws IOException {
        List<String> violations = new ArrayList<>();
        Path corePkgRoot = root.resolve("core/src/main/java/io/github/bulixengine");
        for (String forbiddenDir : List.of("client", "server", "content")) {
            if (Files.exists(corePkgRoot.resolve(forbiddenDir))) {
                violations.add(":core に禁止ディレクトリが存在: " + forbiddenDir);
            }
        }
        List<String> forbiddenRefs = List.of(
                "net.minecraft.", "net.neoforged.", "com.mojang.",
                EngineNameRatchetTest.MOD_NAMESPACE, // MOD の全てのパッケージ（BX-341 でエンジンは io.github.bulixengine へ移った）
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
        List<Path> lower = new ArrayList<>(); // L5（ホストとビュー）より下の層
        try (var s = Files.list(corePkgRoot.resolve("core"))) {
            s.filter(d -> Files.isDirectory(d) && !d.endsWith("l5_host")).forEach(d -> lower.addAll(filesIn(d)));
        }
        // 公開の面のうち、下の層が見てよいのは Web の標準の棚・取り寄せと誤りの通知・GPU の種類だけ（ビュー・診断・試験の道具・橋は見ない）。装置の契約 spi は L1〜L4 が使う
        Pattern outwardApi = Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?io\\.github\\.bulixengine\\.(?:core\\.l5_host\\.|api_bridge\\."
                + "|api\\.(?!(?:dom|event|transfer|cssom|selection|canvas|form|html|observer)\\.|(?:ErrorReport|HttpFetcher|NetworkPolicy|frame\\.GpuApi)\\b))");
        for (Path f : lower) {
            String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            if (outwardApi.matcher(code).find()) {
                violations.add(RatchetSupport.rel(root, f) + " -> l5_host/api 逆参照");
            }
        }
        return violations;
    }

    private static List<Path> filesIn(Path dir) {
        try {
            return RatchetSupport.javaFiles(dir);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void coreModuleBoundaryPurity() throws IOException {
        List<String> violations = checkCorePurity(repoRoot());
        assertEquals(List.of(), violations, ":core 境界純度違反（Minecraft・上位層非依存）");
    }

    /**
     * エンジンのモジュールの本体（コードの識別子と文字列・資源の CSS と HTML。注釈は数えない）が持つホスト（Minecraft）の名前
     * （計画書 BX-340・決定 DL）。Minecraft の要素の既定のスタイルは MOD の {@code ElementProvider#styleSheet}（利用者の層）、書体の名前・
     * テーマ・資源の名前空間・設定は MOD が持つ。段組みの局所変数 {@code mc} は名前に数えない。MOD のゴーストの品物の属性
     * {@code data-ghost-*} は MOD の重ね描き（{@code GhostItemOverlay}）が読み、エンジンの描画は読まない（BX-323B ②）。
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
        assertEquals(List.of(), hostNames(repoRoot()), ":core 系がホスト（Minecraft）の名前を持つ（MOD の ElementProvider#styleSheet・書体の判定・資源の読み口へ。計画書 BX-340）");
    }

    @Test
    void hostNamePatternCatchesEachForm() {
        for (String s : List.of("\"minecraft:air\"", ".mc-slot { }", "var(--mc-red)", "<mc-scene>", "MC_ASCENT", "/data/x/enderframe_ui/", "\"enderframelib:dark.css\"", "NeoForge", "\"data-ghost-item\"")) {
            assertTrue(HOST_NAME.matcher(s).find(), "拾う: " + s);
        }
        for (String s : List.of("Multicol.Columns mc = null;", "boolean[] mc = map();", "/io/github/bulixengine/css/ua.css", "emc-x", "promc-x")) {
            assertFalse(HOST_NAME.matcher(s).find(), "拾わない: " + s);
        }
    }

    /**
     * BX-215: 書体は純 Java（{@code core.l1_base.text.font.font_file}）で読み、塗るので、{@code :core} の本体は LWJGL（FreeType を含む）を
     * 参照しない（決定 CC・CF の依存 0）。BX-259 ⑤: Vulkan はローダを FFM で呼ぶので、{@code :core-vulkan} の本体も LWJGL を参照しない。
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
            String build = RatchetSupport.buildScript(root, module);
            assertTrue(!build.contains("api \"org.lwjgl") && !build.contains("implementation \"org.lwjgl") && !build.contains("lwjgl-freetype")
                            && !build.contains("\"org.lwjgl:lwjgl-vulkan"),
                    module + " の公開の依存に LWJGL・FreeType を戻さない");
        }
        assertEquals(List.of(), violations, ":core・:core-vulkan の本体が LWJGL を参照している");
    }

    /**
     * BX-261・BX-263 ⑦: エンジンのモジュール（{@code :mod} を除く）は、ネイティブの橋（JNA）・外部のプログラムの起動・
     * ローカルの HTTP サーバーを持たない。動画の DLL・ループバックの中継・yt-dlp は MOD の実装（{@code client.media}）だけにあり、
     * エンジンは復号の口 {@code spi.media.VideoDecoder} だけを読む（計画書 §3.8 BX-261）。注釈と文字列は数えない。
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
        assertEquals(List.of(), bad, ":core 系に JNA・ProcessBuilder・Runtime.exec・jdk.httpserver が戻った（動画の DLL・中継・yt-dlp は MOD の実装だけ。BX-261）");
    }

    /** エンジンのモジュールはネイティブのライブラリを同梱しない（動画は OS のデコーダ。BX-216 ④。MOD の同梱と HTTP サーバーは MOD の {@code ModHealthRatchetTest}）。 */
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
        assertEquals(List.of(), bad, "同梱のネイティブが戻った（動画は Java の分離器と OS のデコーダ。lunex_video.dll は BX-216 ④ で消した）");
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

    /** BX-207 で消した、GPU の描画器が CPU の描画器へフレームを任せる窓口（とその GL・Vulkan の実装）と、画布へ丸めを問い返す口。 */
    static final List<String> M3B428_DELETED_TYPES = List.of("CpuFallback", "CpuLayerFallback", "VkCpuFallback", "GpuReplaySink");

    /**
     * BX-207: GPU と CPU の描画器は呼び合わない。以前は GPU の描画器が {@code cpu.renderOnto(…, this)} で CPU の描画器にフレームを任せ、
     * CPU の描画器が図形ごとに GPU の描画器（{@code GpuSink}）へ問い返していた。今は GPU の描画器が自分の {@code SceneRasterizer} を回し、
     * 図形はまず自分の画布（{@code GpuCanvas}）へ、画布が断った図形だけを CPU の画素へ描かせる（一方向）。
     * ① 消した型が戻らない ② GPU の描画器と GL・Vulkan の窓口は {@code GpuSink} を実装しない（自分を渡して呼び返させない）
     * ③ CPU の描画器は画布を受け取る口（{@code renderOnto}）を持たない ④ CPU の側（{@code core.l4_paint.software_renderer}）は GPU の描画器のパッケージを読まない
     * ⑤ GPU の側（{@code core.l4_paint.gpu_renderer}・GL・Vulkan）は CPU の描画器（{@code SoftwareRenderBackend}）を読まない。
     */
    @Test
    void gpuAndCpuBackendsDoNotCallEachOther() throws Exception {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M3B428_DELETED_TYPES));

        Class<?> sink = Class.forName("io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink");
        // 初期化はせず、読むだけにとどめる
        if (sink.isAssignableFrom(Class.forName("io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend", false, getClass().getClassLoader()))) {
            bad.add("GpuRenderBackend が GpuSink を実装している");
        }
        // Vulkan の窓口は Java 25 のモジュールで、この試験（Java 21）からは読めないので、ソースで GpuSink を一切知らないことを見る（BX-259 ⑤）
        bad.addAll(checkCodeLines(repoRoot().resolve("core-vulkan/src/main/java"), Pattern.compile("\\bGpuSink\\b")));
        Class<?> cpu = Class.forName("io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend");
        for (java.lang.reflect.Method m : cpu.getDeclaredMethods()) {
            if (m.getName().equals("renderOnto") || Arrays.stream(m.getParameterTypes()).anyMatch(sink::isAssignableFrom)) {
                bad.add("SoftwareRenderBackend#" + m.getName() + " が画布を受け取る");
            }
        }

        String paint = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        for (var e : ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/core/l4_paint/software_renderer").entrySet()) {
            for (String c : e.getValue().classes()) if (c.startsWith("io/github/bulixengine/core/l4_paint/gpu_renderer/")) bad.add(e.getKey() + ": " + c);
        }
        Pattern cpuBackend = Pattern.compile("\\bSoftwareRenderBackend\\b|\\brenderOnto\\(");
        for (String dir : List.of(paint + "gpu", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(dir), cpuBackend));
        }
        // GL・Vulkan の窓口は CPU の画素を描く部品も知らない（回すのは共通の GpuRenderBackend）
        for (String dir : List.of("core-gl/src/main/java", "core-vulkan/src/main/java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve(dir), Pattern.compile("\\bSceneRasterizer\\b")));
        }
        // GPU の描画器が部品へ自分を画布として渡さない（渡すのは画布 GpuCanvas）
        bad.addAll(checkCodeLines(RatchetSupport.source("GpuRenderBackend"), Pattern.compile("paintOver\\([^;]*\\bthis\\b")));
        assertEquals(List.of(), bad, "GPU と CPU の描画器が呼び合っている（計画書 §3.4 BX-207。GPU は自分の SceneRasterizer を回す）");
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
}
