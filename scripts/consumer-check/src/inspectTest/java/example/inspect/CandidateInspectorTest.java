package example.inspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.constant.ModuleDesc;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 候補の検査（{@link CandidateInspector}）が欠陥を見逃さないこと: 正しい置き場所の写しは合格し、欠陥を 1 つずつ入れた写しがそれぞれ
 * 名指しで落ちる。
 */
class CandidateInspectorTest {
    static final String V = "9.9.9-rc.1";

    /** 正しい形の 5 成果物の置き場所を作る。{@code tweak} が成果物ごとの中身を変える。 */
    static Path repo(Path root, Consumer<Map<String, Map<String, byte[]>>> tweak) throws IOException {
        Map<String, Map<String, byte[]>> jars = new LinkedHashMap<>();
        for (String a : CandidateInspector.ARTIFACTS) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            entries.put("module-info.class", descriptor("io.github.bulixengine." + a, V));
            entries.put("io/github/bulixengine/" + a + "/Thing.class", plainClass("io/github/bulixengine/" + a + "/Thing"));
            entries.put("META-INF/LICENSE", utf8("Apache License\n"));
            entries.put("META-INF/NOTICE", utf8("Bulix\nCopyright 2025-2026 Nishiyu\n"));
            entries.put("META-INF/THIRD_PARTY_LICENSES.txt", utf8("(nothing bundled)\n"));
            jars.put(a, entries);
        }
        tweak.accept(jars);
        for (String a : CandidateInspector.ARTIFACTS) {
            var f = CandidateInspector.files(root, a, V);
            Files.createDirectories(f.jar().getParent());
            Files.write(f.jar(), zip(jars.get(a)));
            Files.write(f.sources(), zip(Map.of("x.java", new byte[0])));
            Files.write(f.javadoc(), zip(Map.of("index.html", new byte[0])));
            Files.writeString(f.pom(), "<project><version>" + V + "</version><dependencies><dependency><artifactId>gson</artifactId>"
                    + "</dependency></dependencies></project>", StandardCharsets.UTF_8);
            Files.writeString(f.module(), "{\"component\":{\"version\":\"" + V + "\"}}", StandardCharsets.UTF_8);
        }
        return root;
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** モジュールの記述子（{@code version} が null なら版を持たない。rc.3 までの JAR の形）。 */
    static byte[] descriptor(String name, String version) {
        return descriptor(name, version, null);
    }

    /** {@code javaBase} は javac が書く java.base の版（組んだ JDK の版。null なら書かない）。 */
    static byte[] descriptor(String name, String version, String javaBase) {
        return ClassFile.of().buildModule(ModuleAttribute.of(ModuleDesc.of(name), m -> {
            m.requires(ModuleDesc.of("java.base"), ClassFile.ACC_MANDATED, javaBase);
            if (version != null) m.moduleVersion(version);
        }));
    }

    static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (var e : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    static byte[] plainClass(String internalName) {
        return ClassFile.of().build(ClassDesc.ofInternalName(internalName), b -> b.withSuperclass(ConstantDescs.CD_Object));
    }

    /** {@code target} の型を new するメソッドを持つクラス（定数に型の名前が載る）。 */
    static byte[] classUsing(String internalName, String target) {
        ClassDesc t = ClassDesc.ofInternalName(target);
        return ClassFile.of().build(ClassDesc.ofInternalName(internalName), b -> b.withSuperclass(ConstantDescs.CD_Object)
                .withMethodBody("use", MethodTypeDesc.of(ConstantDescs.CD_void), ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.new_(t).dup().invokespecial(t, "<init>", MethodTypeDesc.of(ConstantDescs.CD_void)).pop().return_()));
    }

    static List<String> problems(Path root) throws IOException {
        return CandidateInspector.inspect(root, V, null);
    }

    static void assertOneProblem(List<String> problems, String containing) {
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.getFirst().contains(containing), problems.toString());
    }

    @Test
    void aWellFormedCandidatePasses(@TempDir Path tmp) throws IOException {
        assertEquals(List.of(), problems(repo(tmp, j -> { })));
    }

    @Test
    void aMissingFileIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> { });
        Files.delete(CandidateInspector.files(root, "vulkan", V).module());
        assertOneProblem(problems(root), "bulix-vulkan-" + V + ".module が無い");
    }

    @Test
    void aStaleOldNameShaderOutputIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> j.get("core").put("com/nishiyu/enderframelib/core/kernel/gpu/shader/spirv/fx.frag.spv", new byte[4]));
        List<String> p = problems(root);
        assertTrue(!p.isEmpty() && p.stream().allMatch(s -> s.contains("改名前の名前")), p.toString());
    }

    @Test
    void aTestClassIsReportedByItsJUnitReferenceNotByItsName(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> {
            j.get("gl").put("io/github/bulixengine/gl/SceneHitTest.class", plainClass("io/github/bulixengine/gl/SceneHitTest"));
            j.get("gl").put("io/github/bulixengine/gl/Helper.class",
                    classUsing("io/github/bulixengine/gl/Helper", "org/junit/jupiter/api/Assertions"));
        });
        assertOneProblem(problems(root), "試験のクラス io/github/bulixengine/gl/Helper.class");
    }

    @Test
    void graalJsFastutilAndTestResourcesInAJarAreReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> {
            j.get("desktop").put("org/graalvm/polyglot/Context.class", new byte[0]);
            j.get("lwjgl").put("it/unimi/dsi/fastutil/ints/IntList.class", new byte[0]);
            j.get("core").put("golden/frames.txt", new byte[0]);
        });
        List<String> p = problems(root);
        assertEquals(3, p.size(), p.toString());
        assertTrue(p.stream().anyMatch(s -> s.startsWith("bulix-desktop: GraalJS")), p.toString());
        assertTrue(p.stream().anyMatch(s -> s.startsWith("bulix-lwjgl: fastutil")), p.toString());
        assertTrue(p.stream().anyMatch(s -> s.startsWith("bulix-core: 試験の資料")), p.toString());
    }

    @Test
    void aJarWithoutAModuleDescriptorIsReported(@TempDir Path tmp) throws IOException {
        assertOneProblem(problems(repo(tmp, j -> j.get("vulkan").remove("module-info.class"))), "bulix-vulkan: 根に module-info.class が無い");
    }

    /**
     * BX-368 の候補の確定: 記述子の版は MOD の {@code EngineVersions.check()} が照合する唯一の手がかり（BX-368A）。版の無い記述子（rc.3 までの形）、
     * 候補と違う版、名前の違うモジュールをそれぞれ名指しで落とす。
     */
    @Test
    void aDescriptorWithoutTheCandidateVersionIsReported(@TempDir Path tmp) throws IOException {
        assertOneProblem(problems(repo(tmp, j -> j.get("lwjgl").put("module-info.class", descriptor("io.github.bulixengine.lwjgl", null)))),
                "bulix-lwjgl: 記述子に版が無い");
    }

    @Test
    void aDescriptorWithAnotherVersionIsReported(@TempDir Path tmp) throws IOException {
        assertOneProblem(problems(repo(tmp, j -> j.get("core").put("module-info.class", descriptor("io.github.bulixengine.core", "2.0.0")))),
                "bulix-core: 記述子の版 2.0.0 が候補の版 " + V + " と違う");
    }

    @Test
    void aDescriptorOfAnotherModuleIsReported(@TempDir Path tmp) throws IOException {
        assertOneProblem(problems(repo(tmp, j -> j.get("desktop").put("module-info.class", descriptor("io.github.bulixengine.gl", V)))),
                "bulix-desktop: 記述子のモジュール名 io.github.bulixengine.gl が io.github.bulixengine.desktop と違う");
    }

    @Test
    void aDuplicateEntryIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> { });
        // 同じ長さの 2 つの名前を書き、後の名前を前の名前に書き換える（ZipOutputStream は重複を書かないので、バイト列で作る）
        byte[] z = zip(Map.of("module-info.class", descriptor("io.github.bulixengine.gl", V), "dupe-A.txt", new byte[1], "dupe-B.txt", new byte[1],
                "META-INF/LICENSE", utf8("Apache License\n"), "META-INF/NOTICE", utf8("Bulix\n"), "META-INF/THIRD_PARTY_LICENSES.txt", utf8("(none)\n")));
        String all = new String(z, StandardCharsets.ISO_8859_1).replace("dupe-B.txt", "dupe-A.txt");
        Files.write(CandidateInspector.files(root, "gl", V).jar(), all.getBytes(StandardCharsets.ISO_8859_1));
        assertOneProblem(problems(root), "bulix-gl: 重複する項目 dupe-A.txt");
    }

    @Test
    void forbiddenDependenciesAndAWrongVersionInTheMetadataAreReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> { });
        Path pom = CandidateInspector.files(root, "core", V).pom();
        Files.writeString(pom, Files.readString(pom).replace("gson", "fastutil"));
        Path module = CandidateInspector.files(root, "gl", V).module();
        Files.writeString(module, Files.readString(module).replace(V, "2.0.0"));
        List<String> p = problems(root);
        assertEquals(2, p.size(), p.toString());
        assertTrue(p.contains("bulix-core-" + V + ".pom: 依存のメタデータに fastutil がある"), p.toString());
        assertTrue(p.contains("bulix-gl-" + V + ".module: 版 " + V + " が無い"), p.toString());
    }

    /** BX-365G: jdeps でクラスの参照を読む（パッケージの名前だけの JAR の項目が無くても、参照があれば落ちる）。 */
    @Test
    void jdepsFindsAReferenceToFastutil(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> j.get("core").put("io/github/bulixengine/core/Uses.class",
                classUsing("io/github/bulixengine/core/Uses", "it/unimi/dsi/fastutil/ints/IntArrayList")));
        List<String> withJdeps = CandidateInspector.inspect(root, V, CandidateInspector.jdeps());
        assertEquals(1, withJdeps.size(), withJdeps.toString());
        assertTrue(withJdeps.stream().anyMatch(s -> s.startsWith("bulix-core-" + V + ".jar: it.unimi.dsi.fastutil を参照する")),
                withJdeps.toString());
    }

    /**
     * BX-367G: テキストの項目の改行は LF だけ（作業木の改行や javadoc を動かした OS に依らず、同じコミットからどの OS でも同じバイト列に
     * なる）。本体・sources・javadoc の CR を名指しで落とし、{@code MANIFEST.MF}（JAR の仕様の CRLF）と画像などのバイナリは見ない。
     */
    @Test
    void aCarriageReturnInATextEntryOfAnyJarIsReported(@TempDir Path tmp) throws IOException {
        byte[] crlf = "a\r\nb\r\n".getBytes(StandardCharsets.UTF_8);
        Path root = repo(tmp, j -> {
            j.get("gl").put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            j.get("gl").put("io/github/bulixengine/gl/shader.spv", new byte[]{3, 2, 0x23, 7, '\r', '\n', 0, 0});
            j.get("core").put("META-INF/LICENSE", crlf);
            j.get("core").put("META-INF/THIRD_PARTY_LICENSES.txt", utf8("UNICODE LICENSE V3\n"));
            j.get("core").put("io/github/bulixengine/core/l1_base/text/line-break.txt", "x\ry\n".getBytes(StandardCharsets.UTF_8));
        });
        Files.write(CandidateInspector.files(root, "vulkan", V).sources(), zip(Map.of("x.java", crlf, "y.java", "ok\n".getBytes(StandardCharsets.UTF_8))));
        Files.write(CandidateInspector.files(root, "desktop", V).javadoc(), zip(Map.of("index.html", crlf, "logo.png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0})));
        Path pom = CandidateInspector.files(root, "gl", V).pom();
        Files.writeString(pom, Files.readString(pom).replace("<dependencies>", "\r\n<dependencies>"));
        List<String> p = problems(root);
        assertEquals(4, p.size(), p.toString());
        assertTrue(p.contains("bulix-gl-" + V + ".pom: 改行に CR がある"), p.toString());
        assertTrue(p.contains("bulix-core: CR を含むテキストの項目 2 件（META-INF/LICENSE, io/github/bulixengine/core/l1_base/text/line-break.txt）"), p.toString());
        assertTrue(p.contains("bulix-vulkan-" + V + "-sources.jar: CR を含むテキストの項目 1 件（x.java）"), p.toString());
        assertTrue(p.contains("bulix-desktop-" + V + "-javadoc.jar: CR を含むテキストの項目 1 件（index.html）"), p.toString());
    }

    /** BX-367G: Windows の JDK 21 の javadoc は legal/ に java.base の告知を指す 1 行だけを写す（JAR の中では指す先が無い）。 */
    @Test
    void aLegalNoticeThatOnlyPointsIntoTheJdkIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> { });
        Files.write(CandidateInspector.files(root, "gl", V).javadoc(), zip(Map.of("legal/LICENSE",
                "Please see ..\\java.base\\LICENSE\n".getBytes(StandardCharsets.UTF_8), "legal/jquery.md", "## jQuery\n".getBytes(StandardCharsets.UTF_8))));
        assertOneProblem(problems(root), "bulix-gl-" + V + "-javadoc.jar: 告知が本文でなく JDK の中を指す legal/LICENSE");
    }

    /** BX-251: rc.10 までの NOTICE は MOD の名前と MOD だけが使う部品（yt-dlp・JNA ほか）を書いていた。 */
    @Test
    void aNoticeThatDescribesTheModIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> {
            j.get("core").put("META-INF/NOTICE", utf8("EnderFrameLib\nCopyright 2025-2026 Nishiyu\n"));
            j.get("gl").put("META-INF/NOTICE", utf8("Bulix\n\n1. yt-dlp (downloaded on demand)\n"));
        });
        List<String> p = problems(root);
        assertEquals(List.of("bulix-core: META-INF/NOTICE の先頭が Bulix でない（EnderFrameLib）", "bulix-core: META-INF/NOTICE にエンジンに無いものがある（EnderFrameLib）",
                "bulix-gl: META-INF/NOTICE にエンジンに無いものがある（yt-dlp）"), p);
    }

    /** BX-251: 同梱する第三者のデータと生成物は、許諾の本文と一緒に配る（rc.10 までは許諾の一覧が無かった）。 */
    @Test
    void bundledThirdPartyDataWithoutItsLicenseIsReported(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> {
            j.get("core").put("io/github/bulixengine/core/l1_base/text/font/font_file/woff_decoding/brotli-dictionary.bin", new byte[]{1, 0});
            j.get("core").put("io/github/bulixengine/core/l1_base/text/line-break.txt", utf8("80 CM\n"));
            j.get("core").put("META-INF/THIRD_PARTY_LICENSES.txt", utf8("Copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors.\n"));
            j.get("desktop").remove("META-INF/THIRD_PARTY_LICENSES.txt");
        });
        List<String> p = problems(root);
        assertEquals(List.of("bulix-core: line-break.txt の許諾（UNICODE LICENSE V3）が META-INF/THIRD_PARTY_LICENSES.txt に無い",
                "bulix-desktop: META-INF/THIRD_PARTY_LICENSES.txt が無い"), p);
    }

    @Test
    void theManifestListsEveryFileWithItsHash(@TempDir Path tmp) throws IOException {
        Path root = repo(tmp, j -> {
            for (String a : List.of("core", "gl", "lwjgl")) j.get(a).put("module-info.class", descriptor("io.github.bulixengine." + a, V, "21.0.12"));
            j.get("vulkan").put("module-info.class", descriptor("io.github.bulixengine.vulkan", V, "25.0.5"));
        });
        String m = CandidateInspector.manifest(root, V, "abc1234");
        assertTrue(m.contains("# commit abc1234"), m);
        // 再現の手がかり: javac が記述子に書いた java.base の版（JDK の版。違う JDK で組むと記述子が違う。BX-367G）
        assertTrue(m.contains("# 記述子の java.base の版\tcore 21.0.12\tgl 21.0.12\tlwjgl 21.0.12\tvulkan 25.0.5\tdesktop (なし)"), m);
        assertEquals(25, m.lines().filter(l -> !l.startsWith("#")).count(), m);
        String jarHash = CandidateInspector.sha256(CandidateInspector.files(root, "core", V).jar());
        assertTrue(m.contains("bulix-core-" + V + ".jar\t") && m.contains(jarHash), m);
    }
}
