package io.github.bulixengine.architecture_guards.folders_and_layers;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 他の描画 API（Vulkan 等）への流用性を守る「ラチェット」。
 * OpenGL / GLFW / AWT へ直接依存してよいファイルは下の一覧だけで、一覧は増やしてはならない。
 * 依存を取り除いたら、そのファイルを一覧から外すこと（残っているとこのテストが失敗する）。
 * 目標: 一覧が空になる（BX-115 で AWT の画像復号を純 Java へ）。
 */
class PortabilityRatchetTest {

    /**
     * 現状の依存。OpenGL・GLFW・Vulkan は BX-128 で {@code :core-gl}・{@code :core-vulkan}・{@code :core-lwjgl} へ出したので、
     * {@code :core} に残るのは AWT の画像復号（L1 の {@code AwtImageDecoder}）だけ（BX-115 で純 Java の復号器へ）。
     */
    private static final Set<String> ALLOWED = Set.of(
            "core/l1_base/raster/awt_decoder/AwtImageDecoder.java");

    private static final Pattern FORBIDDEN = Pattern.compile("org[.]lwjgl[.](opengl|vulkan|glfw)|java[.]awt");

    /** BX-128: {@code :core} の main（OpenGL・GLFW・Vulkan の import 0）。AWT は {@link #platformDependenciesOnlyShrink} が見る。 */
    @Test
    void coreHasNoGraphicsApiImports() throws IOException {
        Path root = Path.of("core/src/main/java");
        Pattern api = Pattern.compile("org[.]lwjgl[.](opengl|vulkan|glfw)");
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (api.matcher(Files.readString(p)).find()) found.add(root.relativize(p).toString().replace(java.io.File.separatorChar, '/'));
            }
        }
        assertEquals(Set.of(), found, ":core は OpenGL・GLFW・Vulkan を import しない（GPU 実装は :core-gl / :core-vulkan、窓は :core-lwjgl）");
    }

    /**
     * BX-259 ③: GL の描画器（{@code :core-gl}）は口 {@code GlApi} だけで GL を呼び、LWJGL・FFM・JNA のどれにも依らない（口の実装は
     * LWJGL のモジュールとデスクトップのモジュール）。
     */
    @Test
    void glRendererCallsGlOnlyThroughThePort() throws IOException {
        Path root = Path.of("core-gl/src/main/java");
        Pattern bindings = Pattern.compile("org[.]lwjgl[.]|java[.]lang[.]foreign|com[.]sun[.]jna");
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (bindings.matcher(Files.readString(p)).find()) found.add(root.relativize(p).toString().replace(java.io.File.separatorChar, '/'));
            }
        }
        assertEquals(Set.of(), found, ":core-gl は GL の口 GlApi だけを呼ぶ（LWJGL・FFM・JNA を import しない）");
        assertFalse(RatchetSupport.buildScript(Path.of(""), "core-gl").contains("org.lwjgl"), ":core-gl は LWJGL に依存しない");
        assertFalse(Files.isDirectory(Path.of("core-glfw")), ":core-glfw は LWJGL のモジュールへ移して消した（BX-260）");
    }

    /**
     * BX-365G: Bulix（{@code :core}・{@code :core-gl}・{@code :core-lwjgl}・{@code :core-vulkan}・{@code :core-desktop}）は fastutil に依らない。
     * 本番・試験の原文に {@code it.unimi.dsi} が無く、ビルドの設定に依存が無く、:core の試験の実行時のクラスパスにも無い（MOD は Minecraft が
     * 持つ fastutil を使うので対象の外）。以前は {@code MotionTable.EMPTY} の初期化にも要り、JAR を外すと画面を開けなかった。
     */
    @Test
    void bulixDoesNotDependOnFastutil() throws IOException {
        Set<String> found = new TreeSet<>();
        for (String module : new String[] {"core", "core-gl", "core-lwjgl", "core-vulkan", "core-desktop"}) {
            if (RatchetSupport.buildScript(Path.of(""), module).lines().anyMatch(l -> !l.strip().startsWith("//") && l.contains("fastutil"))) {
                found.add(module + " のビルドの設定");
            }
            Path src = Path.of(module, "src");
            if (!Files.isDirectory(src)) continue;
            try (Stream<Path> files = Files.walk(src)) {
                for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    if (Files.readString(p).contains(FASTUTIL)) found.add(p.toString().replace(java.io.File.separatorChar, '/'));
                }
            }
        }
        assertEquals(Set.of(), found, "Bulix は fastutil に依らない（BX-365G）");
        assertFalse(isOnClasspath(FASTUTIL + ".ints.IntArrayList"), ":core の試験の実行時のクラスパスに fastutil が無い");
    }

    /** fastutil のパッケージ（この試験の原文に続けて書かない）。 */
    private static final String FASTUTIL = "it.unimi." + "dsi.fastutil";

    private static boolean isOnClasspath(String className) {
        try {
            Class.forName(className, false, PortabilityRatchetTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Test
    void platformDependenciesOnlyShrink() throws IOException {
        Path root = Path.of("core/src/main/java/io/github/bulixengine");
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (FORBIDDEN.matcher(Files.readString(p)).find()) {
                    found.add(root.relativize(p).toString().replace(java.io.File.separatorChar, '/'));
                }
            }
        }
        Set<String> added = new TreeSet<>(found);
        added.removeAll(ALLOWED);
        Set<String> removed = new TreeSet<>(ALLOWED);
        removed.removeAll(found);
        assertEquals(Set.of(), added, "新たに GL / GLFW / AWT へ依存したファイル（L1 に持ち込まない。§6.1）");
        assertEquals(Set.of(), removed, "依存がなくなったファイルを ALLOWED から外すこと（ラチェットを締める）");
    }

    // ------------------------------------------------------------------ BX-124: GLSL とパッケージ境界のラチェット（ENGINE_REARCHITECTURE_PLAN §3）

    /**
     * GLSL のシェーダー本体（{@code void main()}）を持つファイルと、その本数。BX-127（シェーダーの単一ソース化）で
     * {@code core.l1_base.primitives.gpu_buffers.shader_sources} の 3 つ（{@code ShaderSources}・BX-242 で分けた {@code LayerShaderSources}・{@code Scene3DShaderSources}）へ集め終えた。ここ以外へ GLSL を書き足してはならない。
     * 版の行（{@code #version}）は {@code Glsl}（API ごとの前置き）だけが持つ。
     */
    private static final Map<String, Integer> GLSL_SOURCES = Map.of(
            "core/l1_base/primitives/gpu_buffers/shader_sources/ShaderSources.java", 2,
            "core/l1_base/primitives/gpu_buffers/shader_sources/LayerShaderSources.java", 5, // 貼るだけの 2 本は BX-405F
            "core/l1_base/primitives/gpu_buffers/shader_sources/Scene3DShaderSources.java", 4);

    /** 版の行（GLSL の {@code #version N}）を書いてよいファイル（行頭または文字列の先頭。Javadoc の言及は数えない）。 */
    private static final Set<String> GLSL_VERSION_FILES = Set.of("spi/gpu/description/Glsl.java"); // BX-365A: 前置きは装置の契約（GL の実装が本体に付ける）

    /**
     * GL のパッケージ（{@code io.github.bulixengine.gl}。BX-365A で {@code core.paint.gl} から移した）の外から、その型を参照しているファイル
     * （エンジンのモジュールの main。{@code :core-gl} 自身は除く）。{@code :core} は BX-128 の {@code ServiceLoader}（{@code GpuBackendProvider}）で
     * 見つけるので 1 つも持たない。残るのは、GL の口と面を作る LWJGL の実装（{@code :core-lwjgl}。BX-365A で {@code core.paint.gl.lwjgl} と
     * {@code common.glfw} を {@code lwjgl} へ移したので、パッケージの外になった）と FFM の GL の口。MOD の側（{@code MinecraftHostSurface}
     * だけ）は MOD の {@code ModHealthRatchetTest} が見る（BX-339）。
     */
    private static final Set<String> GL_PACKAGE_IMPORTERS = Set.of(
            "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl/GlfwGlPlatform.java",
            "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl/GlfwWindow.java",
            "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl/HostContext.java", // BX-398: ホストのコンテキストを借りる口（GLFW を使わない）
            "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl/LwjglGl.java",
            "core-lwjgl/src/main/java/io/github/bulixengine/lwjgl/LwjglGlApi.java",
            // BX-259 ③: FFM 版の GL の口（生成した呼び出しの部品の上）と、Win32 の窓の DC に作る WGL のコンテキストと GPU の描画先
            "core-desktop/src/main/java/io/github/bulixengine/desktop/gl/FfmGlApi.java",
            "core-desktop/src/main/java/io/github/bulixengine/desktop/win32/WglPlatform.java",
            "core-desktop/src/main/java/io/github/bulixengine/desktop/win32/Win32GlTarget.java",
            // BX-258 ③: Wayland の窓の面に EGL で作る GL のコンテキストと GPU の描画先
            "core-desktop/src/main/java/io/github/bulixengine/desktop/wayland/EglPlatform.java",
            "core-desktop/src/main/java/io/github/bulixengine/desktop/wayland/WaylandGpuTarget.java");

    private static final Pattern MAIN_FUNCTION = Pattern.compile("void\\s+main\\s*\\(\\s*\\)");
    private static final Pattern VERSION_LINE = Pattern.compile("(?m)(^[ \\t]*|\")#version[ \\t]+\\d+");
    private static final Pattern GL_PACKAGE_REF = Pattern.compile("io[.]github[.]bulixengine[.]gl[.]");

    @Test
    void glslSourcesOnlyShrinkOrMove() throws IOException {
        Path root = Path.of("core/src/main/java/io/github/bulixengine");
        Map<String, Integer> found = new java.util.TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                int n = (int) MAIN_FUNCTION.matcher(Files.readString(p)).results().count();
                if (n > 0) found.put(root.relativize(p).toString().replace(java.io.File.separatorChar, '/'), n);
            }
        }
        assertEquals(new java.util.TreeMap<>(GLSL_SOURCES), found,
                "GLSL を持つファイル・本数が一覧と違う（シェーダーは core.l1_base.primitives.gpu_buffers.shader_sources の *ShaderSources だけに書く）");
    }

    @Test
    void glslVersionLinesLiveOnlyInThePreamble() throws IOException {
        Path root = Path.of("core/src/main/java/io/github/bulixengine");
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (VERSION_LINE.matcher(Files.readString(p)).find()) found.add(root.relativize(p).toString().replace(java.io.File.separatorChar, '/'));
            }
        }
        assertEquals(new TreeSet<>(GLSL_VERSION_FILES), found, "GLSL の版の行は Glsl（前置き）だけが持つ");
    }

    @Test
    void glPackageIsImportedFromOutsideOnlyByTheKnownEntryPoints() throws IOException {
        Set<String> found = new TreeSet<>();
        for (String base : new String[]{"core/src/main/java", "core-vulkan/src/main/java", "core-lwjgl/src/main/java", "core-desktop/src/main/java"}) {
            Path root = Path.of(base);
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> files = Files.walk(root)) {
                for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    String rel = p.toString().replace(java.io.File.separatorChar, '/');
                    if (rel.contains("/bulixengine/gl/")) continue; // パッケージの内側
                    if (GL_PACKAGE_REF.matcher(Files.readString(p)).find()) found.add(rel);
                }
            }
        }
        assertEquals(new TreeSet<>(GL_PACKAGE_IMPORTERS), found,
                "GL のパッケージを外から参照するファイルが一覧と違う（増やさない。外したら一覧から外す）");
    }
}
