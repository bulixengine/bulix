package io.github.bulixengine.architecture_guards.public_surface;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * BX-365A: 公式のモジュール（GL・LWJGL・Vulkan・デスクトップ）の本体は、外の利用者と同じく公開の面（{@link PublicFaces#PACKAGES}。
 * 装置の契約は {@code platform}）だけで書く。エンジンの内部（{@code core.*}）の型を import・完全名・静的 import で
 * 参照しない・内部のパッケージに型を置かない（同じパッケージの名前で内部へ届かない）。注釈と文字列の中の名前は数えない。
 *
 * <p>エンジンの描画器・窓の描画器・動画の復号器はエンジンが装置の契約の上に組み（{@code GpuBackends}・{@code WindowRenderer}・
 * {@code VideoDecoderBridge#os}）、公式のモジュールは装置（面・窓・OS の呼び出し）だけを出す。MOD は移行の台帳
 * （{@code mod-internal-imports.txt}）で BX-365B・BX-365C に移す。</p>
 */
class OfficialModulesUsePublicFacesTest {

    /** 公式のモジュールの本体のソースの根（リポジトリの直下から）。 */
    static final List<String> OFFICIAL_MAIN_ROOTS = List.of(
            "core-gl/src/main/java", "core-lwjgl/src/main/java", "core-vulkan/src/main/java", "core-desktop/src/main/java");

    private static final Pattern INTERNAL_REF = Pattern.compile("\\bio\\.github\\.bulixengine\\.(core|common|internal)\\b(\\.\\w+)*");
    /** モジュールの記述子の {@code requires}（モジュールの名前 {@code io.github.bulixengine.core} はパッケージの参照でない。BX-367D）。 */
    private static final Pattern REQUIRES = Pattern.compile("\\brequires\\s+(?:(?:static|transitive)\\s+)*[\\w.]+\\s*;");
    private static final Pattern PACKAGE_DECL = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);

    @Test
    void officialModulesReferenceOnlyPublicFaces() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : OFFICIAL_MAIN_ROOTS) {
            Path dir = Path.of(root);
            assertTrue(Files.isDirectory(dir), "公式のモジュールのソースが無い: " + root);
            bad.addAll(internalReferences(dir, root));
        }
        assertEquals(List.of(), bad, "公式のモジュールがエンジンの内部を参照している（装置の契約 platform か、公開の面へ移す）");
    }

    @Test
    void guardCatchesImportsQualifiedNamesStaticImportsAndInternalPackages() throws IOException {
        RatchetSupport.withTempSources(Map.of(
                "a/A.java", "package io.github.bulixengine.gl;\nimport io.github.bulixengine.core.l4_paint.RenderBackend;\nclass A {}",
                "b/B.java", "package io.github.bulixengine.vulkan;\nclass B { Object o = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(\"\", 1, 1); }",
                "c/C.java", "package io.github.bulixengine.desktop;\nimport static io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys.*;\nclass C {}",
                "d/D.java", "package io.github.bulixengine.core.l4_paint.gl;\nclass D {}",
                "e/E.java", "package io.github.bulixengine.lwjgl;\n/** {@link io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend} */\n"
                        + "class E { String s = \"io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys\"; io.github.bulixengine.platform.gpu.GpuSurface ok; }",
                "f/module-info.java", "module m { requires io.github.bulixengine.core; requires static transitive io.github.bulixengine.core;\n"
                        + "uses io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder; }",
                "g/G.java", "package io.github.bulixengine.gl;\nclass G { io.github.bulixengine.internal.EnginePlatform p; }"),
                dir -> {
                    List<String> found = internalReferences(dir, "x");
                    assertEquals(6, found.size(), found.toString());
                    assertTrue(found.stream().filter(f -> f.contains("module-info.java")).count() == 1
                            && found.stream().anyMatch(f -> f.contains("module-info.java") && f.contains("raster.image_decoding.ImageDecoder")),
                            "記述子の requires（モジュールの名前）は数えず、uses の内部の型は数える: " + found);
                    assertTrue(found.stream().noneMatch(f -> f.contains("E.java")), "注釈・文字列・公開の面は数えない: " + found);
                    assertTrue(found.stream().anyMatch(f -> f.contains("D.java") && f.contains("package")), "内部のパッケージに置いた型も数える: " + found);
                });
    }

    /** {@code dir} の下の .java がエンジンの内部を参照している所（{@code 根/相対パス: 何}）。 */
    static List<String> internalReferences(Path dir, String label) throws IOException {
        List<String> out = new ArrayList<>();
        for (Path f : RatchetSupport.javaFiles(dir)) {
            String rel = label + "/" + RatchetSupport.rel(dir, f);
            String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            if (f.getFileName().toString().equals("module-info.java")) code = REQUIRES.matcher(code).replaceAll("");
            Matcher pkg = PACKAGE_DECL.matcher(code);
            if (pkg.find() && INTERNAL_REF.matcher(pkg.group(1)).lookingAt()) out.add(rel + ": package " + pkg.group(1));
            Matcher m = INTERNAL_REF.matcher(code);
            int from = pkg.find(0) ? pkg.end() : 0;
            while (m.find(from)) {
                out.add(rel + ": " + m.group());
                from = m.end();
            }
        }
        return out;
    }
}
