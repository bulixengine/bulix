package io.github.bulixengine.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.StringEntry;
import java.lang.module.Configuration;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleFinder;
import java.lang.module.ModuleReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 5 成果物の明示の JPMS（計画書 §2.5 の BX-367D）を、ビルドした JAR の実際の記述子で確かめる。
 *
 * <ul>
 *   <li>名前は {@code io.github.bulixengine.{core,gl,lwjgl,vulkan,desktop}}。自動モジュールでも開いたモジュールでもない。</li>
 *   <li>一般に export するのは core の公開の面のパッケージだけ。GL の描画器は LWJGL と desktop、Vulkan の描画器は desktop にだけ出す。</li>
 *   <li>{@code requires} は JDK の {@code jdeps --check} が示す、クラスが実際に使うモジュールと一致する。5 成果物と依存の間に分割
 *       パッケージが無い（解決できる）。</li>
 *   <li>{@code provides} はクラスパス用の {@code META-INF/services} と一致し、ソースの {@code ServiceLoader.load} は全て {@code uses} にある。</li>
 *   <li>外のモジュールは内部のパッケージを参照するとコンパイルに失敗し、公開の面だけを使えばモジュールパスで描ける。</li>
 * </ul>
 *
 * <p>試験そのものはクラスパスで動き、モジュールパスは Gradle が渡す JAR の一覧（{@code bulix.jpms.modulePath}）で組む。</p>
 */
class JpmsDescriptorTest {
    static final String ROOT = "io.github.bulixengine.";

    /** 成果物の JAR の名前の頭 → モジュールの名前。 */
    static final Map<String, String> ARTIFACTS = new LinkedHashMap<>();

    static {
        for (String m : List.of("core", "gl", "lwjgl", "vulkan", "desktop")) ARTIFACTS.put("bulix-" + m + "-", ROOT + m);
    }

    /** 各モジュールのソースの根（ServiceLoader の呼び出し箇所を読む）。 */
    static final Map<String, Path> SOURCES = Map.of(
            ROOT + "core", Path.of("core/src/main/java"),
            ROOT + "gl", Path.of("core-gl/src/main/java"),
            ROOT + "lwjgl", Path.of("core-lwjgl/src/main/java"),
            ROOT + "vulkan", Path.of("core-vulkan/src/main/java"),
            ROOT + "desktop", Path.of("core-desktop/src/main/java"));

    /** 一般に export する公開の棚（計画書 §2.5 の BX-421。core だけが持つ）。 */
    static final Set<String> PUBLIC_PACKAGES = Stream.of("api", "api.accessibility", "api.canvas", "api.cssom", "api.devtools", "api.dom",
            "api.event", "api.form", "api.frame", "api.html", "api.input", "api.observer", "api.scene3d", "api.scene3d.animation",
            "api.scene3d.camera", "api.scene3d.light", "api.scene3d.material", "api.scene3d.math", "api.selection", "api.signal", "api.testing",
            "api.transfer", "api.ui", "api.ui.css", "spi", "spi.element", "spi.font", "spi.gpu", "spi.gpu.description", "spi.image", "spi.lifetime",
            "spi.media", "spi.window").map(p -> ROOT + p).collect(Collectors.toSet());

    /** 限った相手にだけ出す実装のパッケージ（パッケージ → 相手のモジュール）。 */
    static final Map<String, Set<String>> FRIEND_EXPORTS = Map.of(
            ROOT + "gl", Set.of(ROOT + "lwjgl", ROOT + "desktop"),
            ROOT + "vulkan", Set.of(ROOT + "desktop"));

    static List<Path> modulePath;
    static Map<String, Path> engineJars;
    static Map<String, ModuleDescriptor> descriptors;

    @BeforeAll
    static void readJars() throws IOException {
        String mp = System.getProperty("bulix.jpms.modulePath");
        assertNotNull(mp, "Gradle の test が bulix.jpms.modulePath を渡す（:core-desktop:test で流す）");
        modulePath = Stream.of(mp.split(java.io.File.pathSeparator)).map(Path::of).toList();
        engineJars = new TreeMap<>();
        descriptors = new TreeMap<>();
        for (Path jar : modulePath) {
            String file = jar.getFileName().toString();
            for (var e : ARTIFACTS.entrySet()) {
                if (!file.startsWith(e.getKey()) || file.contains("-sources") || file.contains("-javadoc")) continue;
                engineJars.put(e.getValue(), jar);
                try (JarFile j = new JarFile(jar.toFile())) {
                    assertNotNull(j.getEntry("module-info.class"), jar + " の根に module-info.class がある");
                }
                // 記述子のパッケージの一覧は JAR の中を見て数える（javac の記述子は ModulePackages を持たないので、読んだだけでは
                // export とサービスの実装のパッケージしか分からない）
                Set<ModuleReference> found = ModuleFinder.of(jar).findAll();
                assertEquals(1, found.size(), jar.toString());
                descriptors.put(e.getValue(), found.iterator().next().descriptor());
            }
        }
        assertEquals(new TreeSet<>(ARTIFACTS.values()), engineJars.keySet(), "5 成果物の JAR がモジュールパスにある: " + modulePath);
    }

    @Test
    void eachArtifactIsAnExplicitModuleWithItsFixedName() {
        for (var e : descriptors.entrySet()) {
            ModuleDescriptor d = e.getValue();
            assertEquals(e.getKey(), d.name(), engineJars.get(e.getKey()).toString());
            assertFalse(d.isAutomatic(), d.name() + " は明示のモジュール");
            assertFalse(d.isOpen(), d.name() + " は開いたモジュールにしない");
            assertEquals(Set.of(), d.opens(), d.name() + " は反射のために開くパッケージを持たない");
        }
    }

    /**
     * 5 成果物の記述子はエンジンの版を持つ（BX-368A）。公式の装置は core と同じ版とだけ組む約束で、利用者（MOD の起動時の照合など）は
     * 実際に読み込まれた版を記述子から読んで比べる。以前の JAR は版を持たず（MANIFEST も空）、混ざっても見分けられなかった。
     */
    @Test
    void eachArtifactRecordsTheEngineVersion() {
        String version = System.getProperty("bulix.jpms.version");
        assertNotNull(version, "Gradle の test が bulix.jpms.version を渡す");
        for (var e : descriptors.entrySet()) {
            assertEquals(java.util.Optional.of(version), e.getValue().rawVersion(), e.getKey() + " の記述子の版");
        }
    }

    @Test
    void onlyThePublicFacesAreExportedToEveryone() {
        List<String> bad = new ArrayList<>();
        for (ModuleDescriptor d : descriptors.values()) {
            for (ModuleDescriptor.Exports x : d.exports()) {
                if (!x.isQualified()) {
                    if (!d.name().equals(ROOT + "core") || !PUBLIC_PACKAGES.contains(x.source())) bad.add(d.name() + " が一般に export: " + x.source());
                } else if (!x.targets().equals(FRIEND_EXPORTS.get(x.source()))) {
                    bad.add(d.name() + " の限った export " + x.source() + " → " + x.targets() + "（期待は " + FRIEND_EXPORTS.get(x.source()) + "）");
                }
            }
        }
        Set<String> coreExports = descriptors.get(ROOT + "core").exports().stream().map(ModuleDescriptor.Exports::source).collect(Collectors.toSet());
        assertEquals(PUBLIC_PACKAGES, coreExports, "core は公開の面を全て、それだけを export する");
        Set<String> friends = new TreeSet<>();
        descriptors.values().forEach(d -> d.exports().stream().filter(ModuleDescriptor.Exports::isQualified).forEach(x -> friends.add(x.source())));
        assertEquals(new TreeSet<>(FRIEND_EXPORTS.keySet()), friends, "限った export は GL と Vulkan の描画器だけ");
        assertEquals(List.of(), bad);
        Set<String> internal = descriptors.get(ROOT + "core").packages().stream()
                .filter(p -> p.startsWith(ROOT + "core") || p.startsWith(ROOT + "common") || p.startsWith(ROOT + "api_bridge")).collect(Collectors.toSet());
        assertTrue(internal.containsAll(Set.of(ROOT + "api_bridge", ROOT + "core.l5_host.document_loading", ROOT + "core.l5_host.live_view", ROOT + "core.l5_host.user_input", ROOT + "core.l5_host.view_surface", ROOT + "core.l5_host.native_window")), "実装と起動用の橋は core の中にある: " + internal);
        internal.forEach(p -> assertFalse(coreExports.contains(p), "実装のパッケージを出さない: " + p));
    }

    @Test
    void theModulesResolveTogetherWithoutSplitPackages() {
        ModuleFinder finder = ModuleFinder.of(modulePath.toArray(Path[]::new));
        Configuration cf = Configuration.resolveAndBind(finder, List.of(java.lang.ModuleLayer.boot().configuration()), ModuleFinder.of(),
                descriptors.keySet());
        Map<String, String> owner = new TreeMap<>();
        List<String> split = new ArrayList<>();
        for (var m : cf.modules()) {
            for (String p : m.reference().descriptor().packages()) {
                String before = owner.putIfAbsent(p, m.name());
                if (before != null) split.add(p + ": " + before + " と " + m.name());
            }
        }
        assertEquals(List.of(), split, "分割パッケージ");
        // 解決と結び付け（サービス）で 5 成果物が全て入る
        Set<String> resolved = cf.modules().stream().map(m -> m.name()).collect(Collectors.toSet());
        assertTrue(resolved.containsAll(descriptors.keySet()), "解決したモジュール: " + resolved);
    }

    @Test
    void requiresMatchWhatTheClassesActuallyUse() {
        ToolProvider jdeps = ToolProvider.findFirst("jdeps").orElseThrow();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = jdeps.run(new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8),
                "--multi-release", String.valueOf(Runtime.version().feature()), "--module-path", joined(modulePath),
                "--check", String.join(",", descriptors.keySet()));
        String report = out.toString(StandardCharsets.UTF_8);
        assertEquals(0, code, report + err.toString(StandardCharsets.UTF_8));
        Map<String, Set<String>[]> sections = jdepsCheck(report);
        assertEquals(descriptors.keySet(), sections.keySet(), report);
        for (var e : sections.entrySet()) {
            assertEquals(e.getValue()[1], e.getValue()[0], e.getKey() + " の requires と、クラスが実際に使うモジュール（jdeps の提案）\n" + report);
        }
    }

    /** {@code jdeps --check} の報告から、モジュールごとの [記述子の requires, 提案の requires]（修飾子と版を除いた名前）。 */
    @SuppressWarnings("unchecked")
    static Map<String, Set<String>[]> jdepsCheck(String report) {
        Map<String, Set<String>[]> out = new TreeMap<>();
        String module = null;
        int section = -1;
        for (String line : report.split("\\R")) {
            Matcher head = Pattern.compile("^(\\S+) \\(file:").matcher(line);
            if (head.find()) {
                module = head.group(1);
                out.put(module, new Set[] {new TreeSet<>(), new TreeSet<>()});
                section = -1;
            } else if (line.trim().startsWith("[Module descriptor]")) {
                section = 0;
            } else if (line.trim().startsWith("[Suggested module descriptor")) {
                section = 1;
            } else if (line.trim().startsWith("[")) {
                section = -1;
            } else if (module != null && section >= 0 && line.trim().startsWith("requires ")) {
                String[] words = line.trim().replace(";", "").replaceAll("\\(@[^)]*\\)", "").trim().split("\\s+");
                out.get(module)[section].add(words[words.length - 1]);
            }
        }
        return out;
    }

    @Test
    void providesMatchTheClasspathRegistrations() throws IOException {
        List<String> bad = new ArrayList<>();
        for (var e : engineJars.entrySet()) {
            Map<String, List<String>> services = new TreeMap<>();
            try (JarFile j = new JarFile(e.getValue().toFile())) {
                for (Enumeration<JarEntry> it = j.entries(); it.hasMoreElements(); ) {
                    JarEntry je = it.nextElement();
                    if (je.isDirectory() || !je.getName().startsWith("META-INF/services/")) continue;
                    String text = new String(j.getInputStream(je).readAllBytes(), StandardCharsets.UTF_8);
                    services.put(je.getName().substring("META-INF/services/".length()),
                            text.lines().map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList());
                }
            }
            Map<String, List<String>> provides = new TreeMap<>();
            descriptors.get(e.getKey()).provides().forEach(p -> provides.put(p.service(), p.providers()));
            if (!services.equals(provides)) bad.add(e.getKey() + ": META-INF/services " + services + " と provides " + provides);
            assertFalse(provides.isEmpty() && !e.getKey().endsWith(".gl"), e.getKey() + " は何かを provides する");
        }
        assertEquals(List.of(), bad);
    }

    /** {@code ServiceLoader.load(X.class} の {@code X}（単純名か点つきの名前）。 */
    static final Pattern LOAD = Pattern.compile("ServiceLoader\\.load(?:Installed)?\\(\\s*([\\w.]+)\\.class");

    @Test
    void everyServiceLoaderCallIsDeclaredAsUses() throws IOException {
        List<String> bad = new ArrayList<>();
        for (var e : SOURCES.entrySet()) {
            Set<String> uses = descriptors.get(e.getKey()).uses();
            List<String> called = new ArrayList<>();
            List<Path> files;
            try (Stream<Path> w = Files.walk(e.getValue())) {
                files = w.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            }
            for (Path f : files) {
                String code = Files.readString(f).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
                Matcher m = LOAD.matcher(code);
                while (m.find()) {
                    called.add(m.group(1));
                    if (!declared(m.group(1), uses)) bad.add(e.getValue().relativize(f) + ": ServiceLoader.load(" + m.group(1) + ") が " + e.getKey() + " の uses に無い");
                }
            }
            // 逆向き: 読まれない uses が残っていない（呼び出しを拾い損ねたときもここで落ちる）
            for (String u : uses) {
                if (called.stream().noneMatch(c -> declared(c, Set.of(u)))) bad.add(e.getKey() + ": uses " + u + " を読む ServiceLoader.load が無い");
            }
        }
        assertEquals(List.of(), bad);
    }

    /** 呼び出しの型の名前（単純名・入れ子 {@code A.B}・完全修飾名）が uses のどれかの末尾と一致するか。 */
    static boolean declared(String name, Set<String> uses) {
        for (String binary : uses) {
            String u = binary.replace('$', '.'); // 入れ子の型は記述子では CanvasBacking$Factory
            if (u.equals(name) || u.endsWith("." + name)) return true;
        }
        return false;
    }

    @Test
    void usesCheckIsNotFooledByASimilarName() {
        assertTrue(declared("CanvasBacking.Factory", Set.of(ROOT + "core.l2_document.dom.html_elements.CanvasBacking$Factory")));
        assertTrue(declared("Factory", Set.of(ROOT + "core.l2_document.dom.html_elements.CanvasBacking$Factory")), "入れ子の中からは単純名で呼ぶ");
        assertFalse(declared("Backing.Factory", Set.of(ROOT + "core.l2_document.dom.html_elements.CanvasBacking$Factory")), "名前の途中で切らない");
        assertFalse(declared("WindowSystem", Set.of(ROOT + "spi.gpu.GpuBackendProvider")));
    }

    /** 名前つきのパッケージの参照（内部名 {@code io/github/bulixengine/x/Y}・点の名前 {@code io.github.bulixengine.x.Y}）。 */
    static final Pattern ENGINE_REF = Pattern.compile("io[/.]github[/.]bulixengine[/.]((?:[a-z0-9_]+[/.])*)[A-Z$]");

    @Test
    void theClassFilesNameOnlyPackagesTheirModuleCanRead() throws IOException {
        Map<String, String> packageOwner = new TreeMap<>();
        descriptors.forEach((n, d) -> d.packages().forEach(p -> packageOwner.put(p, n)));
        List<String> bad = new ArrayList<>();
        int classes = 0;
        for (var e : engineJars.entrySet()) {
            String self = e.getKey();
            Set<String> readable = new TreeSet<>(descriptors.get(self).packages());
            for (ModuleDescriptor d : descriptors.values()) {
                if (d.name().equals(self)) continue;
                for (ModuleDescriptor.Exports x : d.exports()) if (!x.isQualified() || x.targets().contains(self)) readable.add(x.source());
            }
            try (JarFile j = new JarFile(e.getValue().toFile())) {
                for (Enumeration<JarEntry> it = j.entries(); it.hasMoreElements(); ) {
                    JarEntry je = it.nextElement();
                    if (!je.getName().endsWith(".class") || je.getName().equals("module-info.class")) continue;
                    classes++;
                    ClassModel cm = ClassFile.of().parse(j.getInputStream(je).readAllBytes());
                    for (PoolEntry pe : cm.constantPool()) {
                        String s = pe instanceof ClassEntry c ? c.asInternalName() : pe instanceof StringEntry str ? str.stringValue() : null;
                        if (s == null) continue;
                        for (String pkg : enginePackages(s)) {
                            if (packageOwner.containsKey(pkg) && !readable.contains(pkg)) bad.add(self + ": " + je.getName() + " → " + pkg);
                        }
                    }
                }
            }
        }
        assertTrue(classes > 1000, "読んだクラスが少なすぎる: " + classes);
        assertEquals(List.of(), bad, "他のモジュールが出していないパッケージを名指す（クラスパスでも境界を越えない）");
    }

    static Set<String> enginePackages(String s) {
        Set<String> out = new TreeSet<>();
        Matcher m = ENGINE_REF.matcher(s);
        while (m.find()) {
            String rest = m.group(1);
            if (rest.isEmpty()) continue;
            out.add(ROOT + rest.substring(0, rest.length() - 1).replace('/', '.'));
        }
        return out;
    }

    @Test
    void packageReferencesAreReadFromDescriptorsAndNames() {
        assertEquals(Set.of(ROOT + "core.l1_base.primitives"), enginePackages("(Lio/github/bulixengine/core/l1_base/primitives/Clock;)V"));
        assertEquals(Set.of(ROOT + "core.l5_host.native_window"), enginePackages("io.github.bulixengine.core.l5_host.native_window.StandaloneViewer"));
        assertEquals(Set.of(ROOT + "api", ROOT + "api_bridge"),
                enginePackages("(Lio/github/bulixengine/api_bridge/ViewSpec;)Lio/github/bulixengine/api/View;"));
        assertEquals(Set.of(), enginePackages("io.github.bulixengine.core"), "パッケージの名前だけ（型が続かない）は数えない");
    }

    // ---- 外のモジュールから見た境界 ----

    /** 外のモジュール {@code consumer.check} の 1 つのソースをモジュールパスでコンパイルし、出た誤りの符号（{@code compiler.err.…}）を返す。 */
    static List<String> compileConsumer(Path dir, String requires, String body) throws IOException {
        Path src = dir.resolve("src");
        Files.createDirectories(src.resolve("check"));
        Files.writeString(src.resolve("module-info.java"), "module consumer.check { " + requires + " }");
        Files.writeString(src.resolve("check/Main.java"), "package check;\npublic final class Main {\n" + body + "\n}\n");
        JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = javac.getStandardFileManager(diags, null, StandardCharsets.UTF_8)) {
            List<String> options = List.of("--module-path", joined(modulePath), "-d", dir.resolve("out").toString(), "-proc:none",
                    "-Xlint:-options");
            boolean ok = javac.getTask(null, fm, diags, options, null,
                    fm.getJavaFileObjects(src.resolve("module-info.java"), src.resolve("check/Main.java"))).call();
            List<String> errors = diags.getDiagnostics().stream().filter(d -> d.getKind() == Diagnostic.Kind.ERROR).map(Diagnostic::getCode).toList();
            assertEquals(ok, errors.isEmpty(), diags.getDiagnostics().toString());
            return errors;
        }
    }

    @Test
    void anOutsideModuleCannotCompileAgainstInternalPackages(@TempDir Path tmp) throws IOException {
        String core = "requires io.github.bulixengine.core;";
        assertEquals(List.of(), compileConsumer(tmp.resolve("ok"), core,
                "static Object v() { return io.github.bulixengine.api.BulixEngine.html(\"<p>x</p>\"); }"), "公開の面は使える");
        Map<String, String[]> internal = new LinkedHashMap<>();
        internal.put("bridge", new String[] {core, "static Object v() { return (io.github.bulixengine.api_bridge.EnginePlatform) null; }"});
        internal.put("common", new String[] {core, "static Object v() { return (io.github.bulixengine.core.l5_host.EngineRuntime) null; }"});
        internal.put("kernel", new String[] {core, "static Object v() { return (io.github.bulixengine.core.l1_base.primitives.Clock) null; }"});
        internal.put("gl", new String[] {core + " requires io.github.bulixengine.gl;", "static Object v() { return (io.github.bulixengine.gl.GlDevice) null; }"});
        internal.put("vulkan", new String[] {core + " requires io.github.bulixengine.vulkan;",
                "static Object v() { return (io.github.bulixengine.vulkan.VkBackendProvider) null; }"});
        internal.put("lwjgl", new String[] {core + " requires io.github.bulixengine.lwjgl;",
                "static Object v() { return (io.github.bulixengine.lwjgl.LwjglGlBackendProvider) null; }"});
        internal.put("desktop", new String[] {core + " requires io.github.bulixengine.desktop;",
                "static Object v() { return (io.github.bulixengine.desktop.FfmNativeCall) null; }"});
        for (var e : internal.entrySet()) {
            List<String> errors = compileConsumer(tmp.resolve(e.getKey()), e.getValue()[0], e.getValue()[1]);
            assertEquals(List.of("compiler.err.package.not.visible"), errors, e.getKey() + " の内部の型を外のモジュールが参照できた");
        }
    }

    static final String SMOKE = """
            static int red(int argb) { return (argb >>> 16) & 0xFF; }
            public static void main(String[] args) throws Exception {
                String html = "<body style='margin:0;background:#00ff00'><div style='width:20px;height:20px;background:rgb(255,0,0)'></div>"
                        + "<p style='font-size:12px'>module path</p></body>";
                int[] corner = new int[1];
                try (io.github.bulixengine.api.View v = io.github.bulixengine.api.BulixEngine.html(html).size(40, 40)
                        .sink((px, w, h) -> corner[0] = px[0]).build()) {
                    if (!v.frame(0, true)) throw new AssertionError("描かなかった");
                }
                if (red(corner[0]) != 255) throw new AssertionError("左上が赤くない: " + Integer.toHexString(corner[0]));
                String systems;
                try {
                    io.github.bulixengine.spi.window.WindowSystem.load("no-such-system");
                    throw new AssertionError("無い名前の窓の系を選べた");
                } catch (IllegalStateException e) {
                    systems = e.getMessage();
                }
                String glfw;
                try {
                    io.github.bulixengine.spi.window.WindowSystem.load("glfw");
                    glfw = "glfw-usable";
                } catch (IllegalStateException e) {
                    glfw = "glfw-unusable";
                }
                System.out.println("MODULE-PATH-SMOKE ok " + systems + " " + glfw);
            }""";

    @Test
    void theEngineDrawsOnTheModulePathAndBindsTheDeviceServices(@TempDir Path tmp) throws Exception {
        assertEquals(List.of(), compileConsumer(tmp, "requires io.github.bulixengine.core;", SMOKE));
        // core とその依存だけ（GPU・窓のモジュールなし）
        List<Path> coreOnly = modulePath.stream().filter(p -> !engineJars.containsValue(p) || p.equals(engineJars.get(ROOT + "core")))
                .filter(p -> !p.getFileName().toString().startsWith("lwjgl")).toList();
        String alone = runConsumer(tmp, coreOnly);
        assertTrue(alone.contains("MODULE-PATH-SMOKE ok") && alone.contains("[]"), "core だけ: 描けて、窓の系は無い\n" + alone);
        // 5 成果物を全て置くと、サービスの結び付けで窓の系（desktop・lwjgl）が見つかる
        String all = runConsumer(tmp, modulePath);
        assertTrue(all.contains("MODULE-PATH-SMOKE ok"), all);
        for (String name : List.of("win32", "wayland", "glfw")) assertTrue(all.contains(name), name + " の窓の系を結び付けた\n" + all);
        // LWJGL は bulix-lwjgl の任意の依存（requires static。BX-367E）: 解決の根に足さなければ GLFW は「使えない」と答える
        // （投げずに選択から外れる）。利用者が LWJGL を解決すれば使える
        assertTrue(all.contains("glfw-unusable"), "LWJGL を解決していないので GLFW は使えない\n" + all);
        String withLwjgl = runConsumer(tmp, modulePath, "--add-modules", "org.lwjgl.glfw,org.lwjgl.opengl");
        assertTrue(withLwjgl.contains("glfw-usable"), "LWJGL を解決すれば GLFW を選べる\n" + withLwjgl);
    }

    static final String RESOURCES = """
            static String hex(int argb) { return Integer.toHexString(argb); }
            public static void main(String[] args) throws Exception {
                String html = "<html><head><link rel='stylesheet' href='demo:page.css'></head><body style='margin:0'>"
                        + "<img src='classpath:/web/red.png' style='display:block;width:10px;height:10px'>"
                        + "<img src='/web/red.png' style='display:block;width:10px;height:10px'>"
                        + "<img src='classpath:/check/hidden.png' style='display:block;width:10px;height:10px'></body></html>";
                int[][] px = new int[1][];
                int[] width = new int[1];
                var b = io.github.bulixengine.api.BulixEngine.html(html).size(40, 40).clearColor(0xFFFFFFFF)
                        .manualTime() // 画像が揃うのを待って描く
                        .sink((p, w, h) -> { px[0] = p.clone(); width[0] = w; });
                if (args[0].equals("opener")) b.classpathResources(Main.class::getResourceAsStream);
                try (io.github.bulixengine.api.View v = b.build()) {
                    v.frame(0, true);
                }
                int w = width[0];
                System.out.println("RESOURCES " + args[0] + " " + hex(px[0][5 * w + 5]) + " " + hex(px[0][15 * w + 5]) + " " + hex(px[0][25 * w + 5])
                        + " " + hex(px[0][5 * w + 30]));
            }""";

    /**
     * 利用者のモジュールの資源（BX-367F。事前レビュー B4）: エンジンを名前のあるモジュールに載せても、利用者が自分のクラスから開く口
     * （{@code classpathResources(Main.class::getResourceAsStream)}）を渡せば、自分のモジュールの CSS と画像を {@code ns:path}・
     * {@code classpath:}・先頭 {@code /} で引ける（{@code opens} は要らない）。渡さない既定（文脈のクラスローダー）では、JPMS の規則どおり
     * {@code opens} しないパッケージ（資源だけのディレクトリもパッケージ）の資源は見えない。
     */
    @Test
    void aConsumerModulesResourcesAreFoundOnTheModulePath(@TempDir Path tmp) throws Exception {
        assertEquals(List.of(), compileConsumer(tmp, "requires io.github.bulixengine.core;", RESOURCES));
        Path out = tmp.resolve("out");
        Files.createDirectories(out.resolve("assets/demo"));
        Files.writeString(out.resolve("assets/demo/page.css"), "body{background:#0000ff}", StandardCharsets.UTF_8);
        java.awt.image.BufferedImage red = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) red.setRGB(x, y, 0xFFFF0000);
        Files.createDirectories(out.resolve("web"));
        javax.imageio.ImageIO.write(red, "png", out.resolve("web/red.png").toFile());
        javax.imageio.ImageIO.write(red, "png", out.resolve("check/hidden.png").toFile()); // check はクラスのあるパッケージ（opens しない）
        List<Path> coreOnly = modulePath.stream().filter(p -> !engineJars.containsValue(p) || p.equals(engineJars.get(ROOT + "core")))
                .filter(p -> !p.getFileName().toString().startsWith("lwjgl")).toList();
        String opener = runConsumer(tmp, coreOnly, List.of("opener"));
        assertTrue(opener.contains("RESOURCES opener ffff0000 ffff0000 ffff0000 ff0000ff"),
                "自分のクラスから開く口: classpath:・先頭 /・クラスのあるパッケージの画像が赤、ns:path の CSS が地を青にする\n" + opener);
        String byDefault = runConsumer(tmp, coreOnly, List.of("default"));
        assertTrue(byDefault.contains("RESOURCES default ffffffff ffffffff ffffffff ffffffff"),
                "既定（文脈のクラスローダー）では opens しないパッケージの資源は見えない\n" + byDefault);
    }

    /**
     * Minecraft の専用サーバーのように LWJGL が無い層でも、bulix-lwjgl は解決できる（BX-367E。MOD は 1 つの JAR に 3 成果物を
     * jarJar で内包し、NeoForge はクライアントとサーバーの両方で全てを層に載せる）。LWJGL への依存は任意（{@code requires static}）で、
     * それ以外の依存は必須のまま。
     */
    @Test
    void theLwjglModuleResolvesWhereNoLwjglExists() {
        List<Path> noLwjgl = modulePath.stream().filter(p -> !p.getFileName().toString().startsWith("lwjgl")).toList();
        ModuleFinder finder = ModuleFinder.of(noLwjgl.toArray(Path[]::new));
        Configuration cf = Configuration.resolveAndBind(finder, List.of(java.lang.ModuleLayer.boot().configuration()), ModuleFinder.of(),
                Set.of(ROOT + "core", ROOT + "gl", ROOT + "lwjgl"));
        Set<String> resolved = cf.modules().stream().map(m -> m.name()).collect(Collectors.toSet());
        assertTrue(resolved.contains(ROOT + "lwjgl"), "解決したモジュール: " + resolved);
        assertFalse(resolved.stream().anyMatch(n -> n.startsWith("org.lwjgl")), "LWJGL は無い: " + resolved);

        Map<String, Boolean> lwjglRequires = new TreeMap<>();
        for (ModuleDescriptor.Requires r : descriptors.get(ROOT + "lwjgl").requires()) {
            if (r.name().startsWith("java.")) continue;
            lwjglRequires.put(r.name(), r.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC));
        }
        assertEquals(Map.of(ROOT + "core", false, ROOT + "gl", false, "org.lwjgl", true, "org.lwjgl.glfw", true, "org.lwjgl.opengl", true),
                lwjglRequires, "bulix-lwjgl の requires（true は static）");
    }

    /** {@code requires static} を許すのはここに書いた組だけ（注釈と、LWJGL の無い層でも解決させる bulix-lwjgl の LWJGL。BX-367E）。 */
    static final Map<String, Set<String>> STATIC_REQUIRES = Map.of(
            ROOT + "core", Set.of("org.jetbrains.annotations"),
            ROOT + "lwjgl", Set.of("org.lwjgl", "org.lwjgl.glfw", "org.lwjgl.opengl"));

    @Test
    void staticRequiresAreOnlyTheListedOnes() {
        Map<String, Set<String>> actual = new TreeMap<>();
        for (ModuleDescriptor d : descriptors.values()) {
            for (ModuleDescriptor.Requires r : d.requires()) {
                if (r.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC)) actual.computeIfAbsent(d.name(), k -> new TreeSet<>()).add(r.name());
            }
        }
        assertEquals(new TreeMap<>(STATIC_REQUIRES), actual.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> Set.copyOf(e.getValue()), (a, b) -> a, TreeMap::new)), "requires static の許可リスト");
    }

    private static String runConsumer(Path dir, List<Path> engine, String... extra) throws Exception {
        return runConsumer(dir, engine, List.of(), extra);
    }

    private static String runConsumer(Path dir, List<Path> engine, List<String> args, String... extra) throws Exception {
        String java = ProcessHandle.current().info().command().orElseThrow();
        List<Path> mp = new ArrayList<>(engine);
        mp.add(dir.resolve("out"));
        List<String> cmd = new ArrayList<>(List.of(java, "--enable-native-access=io.github.bulixengine.desktop,io.github.bulixengine.vulkan",
                "--module-path", joined(mp)));
        cmd.addAll(List.of(extra));
        cmd.addAll(List.of("--module", "consumer.check/check.Main"));
        cmd.addAll(args);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        byte[] out = p.getInputStream().readAllBytes();
        assertTrue(p.waitFor(120, TimeUnit.SECONDS), "子の JVM が終わらない");
        String text = new String(out, StandardCharsets.UTF_8);
        assertEquals(0, p.exitValue(), String.join(" ", cmd) + "\n" + text);
        return text;
    }

    private static String joined(List<Path> paths) {
        return paths.stream().map(Path::toString).collect(Collectors.joining(java.io.File.pathSeparator));
    }
}
