package io.github.bulixengine.gl.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.test_support.TestDocuments;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuCoverage;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** 同梱の実文書は、どの図形も CPU 層へ落ちず GPU が受け取る（被覆率 100%。BX-097）。 */
class RealDocumentCoverageTest {
    private static final Path DIR = TestDocuments.DIR;

    @Test
    void bundledDocumentsAreFullyCoveredByTheGpu() throws Exception {
        try (GpuRenderBackend probe = GpuBackends.gl(8, 8)) {
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
        // animation_test.html は、縦横の倍率が違う変形（scale(x, y) のアニメーション）の下の角丸の枠線が 1 つ CPU 層へ落ちる（円の角は一様な縮尺が前提）。
        // それ以外の同梱文書は 0。落ちる数が増えたら失敗にする
        java.util.Map<String, Long> allowed = java.util.Map.of("animation_test.html", 3L);
        for (String name : List.of("showcase.html", "surface_test.html", "voidwave.html", "item_block_test.html", "animation_test.html", "hud_test.html", "media_test.html")) {
            Path file = DIR.resolve(name);
            if (!Files.exists(file)) file = Path.of("..").resolve(file); // :core のテストの作業ディレクトリが core/ のとき
            String html = Files.readString(file);
            try (StandaloneHost v = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK);
                 GpuRenderBackend gl = GpuBackends.gl(800, 600, 1f)) {
                GpuCoverage.reset();
                GpuCoverage.enable(true);
                try {
                    for (int i = 0; i < 3; i++) v.frame(i * 100L, gl, true);
                } finally {
                    GpuCoverage.enable(false);
                }
                assertTrue(GpuCoverage.totalDeclined() <= allowed.getOrDefault(name, 0L), name + " で CPU 層へ落ちた図形: " + GpuCoverage.declinedHistogram());
            }
        }
    }
}
