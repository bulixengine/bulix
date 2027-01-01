package io.github.bulixengine.architecture_guards.folders_and_layers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * L4 の描画パイプラインの依存の向きのラチェット（ENGINE_REARCHITECTURE_PLAN BX-138・BX-207）。
 * 共有の型（{@code paint.model}・{@code paint.resource}・{@code paint.port}・{@code paint.emit}）は描画実装（{@code paint.gpu}・{@code paint.software}）を知らない。
 *
 * <p>GPU と CPU の向きは一方向（BX-207）: CPU の側（{@code paint.software}）は GPU の側を知らない。GPU の描画器は、走査と図形への分解・
 * 画布が断った図形の CPU の画素の部品 {@code SceneRasterizer} だけを読み、自分で回す。以前は「互いに参照しない」を守るために
 * {@code port} の工場（{@code CpuFallback}）越しに CPU の描画器へフレームを任せ、CPU の描画器が GPU の描画器へ問い返していた（呼び合い）。
 */
class PaintPipelineDirectionRatchetTest {
    private static final String GPU = "core.l4_paint.gpu_renderer";
    private static final String SOFTWARE = "core.l4_paint.software_renderer";
    private static final Set<String> SHARED = Set.of("core.l4_paint.paint_item", "core.l4_paint.renderer_ports", "core.l4_paint.image_resources", "core.l4_paint.shape_emission");

    /** {@code pkg} が {@code roots} のどれかか、その下の葉か（葉へ分けたフォルダーも同じ側に数える。BX-419B）。 */
    private static boolean under(String pkg, Set<String> roots) {
        return roots.stream().anyMatch(r -> pkg.equals(r) || pkg.startsWith(r + "."));
    }

    private static Set<String> violations(Set<String> from, Set<String> forbidden) throws IOException {
        Map<String, Set<String>> g = PackageCycleRatchetTest.graph();
        Set<String> bad = new TreeSet<>();
        for (var e : g.entrySet()) {
            if (!under(e.getKey(), from)) continue;
            for (String ref : e.getValue()) if (under(ref, forbidden)) bad.add(e.getKey() + " -> " + ref);
        }
        return bad;
    }

    @Test
    void sharedPackagesDoNotKnowTheBackends() throws IOException {
        assertEquals(Set.of(), violations(SHARED, Set.of(GPU, SOFTWARE)),
                "共有の型の置き場が GPU/CPU の描画実装を参照している（共有するものは paint_item / renderer_ports / image_resources に置く）");
    }

    /** CPU の側の型の参照（GPU の側が読んでよいのは {@code SceneRasterizer} とその切り替え {@code SceneRasterizer.Switches} だけ）。 */
    private static final java.util.regex.Pattern SOFTWARE_TYPE_REF = java.util.regex.Pattern.compile(
            "l4_paint\\.software_renderer\\.(?:[a-z]\\w*\\.)*([A-Z]\\w*)|\\b(SoftwareRenderBackend|CpuRaster|ItemRaster|TextRaster|ItemClips|LayerFx|PixelOps|GradientOp|ImageOp|StripQueue|GlyphCache)\\b");

    @Test
    void softwareDoesNotKnowTheGpuSide() throws IOException {
        assertEquals(Set.of(), violations(Set.of(SOFTWARE), Set.of(GPU)), "software_renderer が gpu_renderer を参照している（GPU と CPU の向きは一方向）");
    }

    @Test
    void gpuReadsOnlyTheSceneRasterizerFromTheSoftwareSide() throws IOException {
        Path gpu = RatchetSupport.mainRoot().resolve("core/l4_paint/gpu_renderer");
        assertTrue(Files.isDirectory(gpu), "gpu_renderer が無い（空振りの合格を防ぐ）");
        Set<String> bad = new TreeSet<>();
        for (Path f : RatchetSupport.javaFiles(gpu)) {
            String code = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            java.util.regex.Matcher m = SOFTWARE_TYPE_REF.matcher(code);
            while (m.find()) {
                String type = m.group(1) != null ? m.group(1) : m.group(2);
                if (!type.equals("SceneRasterizer")) bad.add(f.getFileName() + " -> " + type);
            }
        }
        assertEquals(Set.of(), bad, "gpu_renderer が SceneRasterizer 以外の CPU の側の型を読んでいる（CPU の描画器へフレームを任せない。BX-207）");
    }

    @Test
    void thePackagesExistAndAreScanned() throws IOException {
        Map<String, Set<String>> g = PackageCycleRatchetTest.graph();
        for (String p : Set.of(GPU, GPU + ".gpu_resources", SOFTWARE, SOFTWARE + ".layer_raster", "core.l4_paint.renderer_ports", "core.l4_paint.image_resources", "core.l4_paint.shape_emission")) {
            assertTrue(g.containsKey(p), p + " がグラフに無い（パッケージ名が変わったらこのテストも直す。空振りの合格を防ぐ）");
        }
    }
}
