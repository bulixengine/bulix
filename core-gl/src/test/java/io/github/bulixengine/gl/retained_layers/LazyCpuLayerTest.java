package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** GPU 描画で、CPU の画面サイズの画素と重ね用テクスチャを、CPU が実際に描くまで確保しないこと。 */
class LazyCpuLayerTest {

    private static final String HEAD = "<html><body style='margin:0'>";

    private static GpuRenderBackend render(String body) {
        return render(body, io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend.DEFAULT_MAX_LAYER_DEPTH);
    }

    /** 層の深さの上限 {@code depth}（描画器ごとの設定。BX-245A）で描く。 */
    private static GpuRenderBackend render(String body, int depth) {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(64, 64, 1f).maxLayerDepth(depth);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return null;
        }
        SoftwareRendering.renderHtml(HEAD + body + "</body></html>", 64, 64, 10_000L, b);
        return b;
    }

    @Test
    void shapeOnlyPageNeverAllocatesCpuPixelsOrOverlayTexture() {
        GpuRenderBackend b = render("<div style='width:40px;height:30px;background:#336699;border-radius:6px;border:2px solid #fff'></div>");
        try {
            assertFalse(b.cpuPixelsAllocated(), "矩形だけのページで CPU の画面サイズの画素を確保している");
            assertFalse(b.overlayTextureAllocated(), "矩形だけのページで重ね用テクスチャを確保している");
            assertTrue(b.drawCallCount() > 0, "何も描かれていない");
        } finally {
            b.close();
        }
    }

    @Test
    void cpuLayerFallbackStillAllocatesAndMatchesTheCpuRenderer() {
        // GPU の層の深さの上限を絞って、入れ子の不透明度の層を CPU の層に落とす
        String body = "<div style='opacity:.8;width:50px;height:50px;background:#336699'>"
                + "<div style='opacity:.7;width:40px;height:40px;background:#cc3300'>"
                + "<div style='opacity:.6;width:30px;height:30px;background:#33cc00'>"
                + "<div style='opacity:.5;width:20px;height:20px;background:#ffffff'></div></div></div></div>";
        GpuRenderBackend b = null;
        try {
            b = render(body, 3);
            assertTrue(b.cpuPixelsAllocated(), "上限を絞ったのに CPU の層に落ちなかった");
            assertTrue(b.overlayTextureAllocated(), "CPU が塗ったのに重ね用テクスチャが無い");
            SoftwareRenderBackend ref = SoftwareRendering.renderHtml(HEAD + body + "</body></html>", 64, 64, 1f, 10_000L);
            var got = b.pixmap();
            int worst = 0;
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                int p = got.get(x, y), q = ref.pixmap().get(x, y);
                for (int sh = 0; sh < 32; sh += 8) worst = Math.max(worst, Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF)));
            }
            assertTrue(worst <= 3, "CPU 版と画素が違う: 最大差 " + worst);
        } finally {
            if (b != null) b.close();
        }
    }

    /** 計画書 §1.2 の 70: CPU の層が背景を読み戻すとき、まだ重ねていない CPU の画素があると、同じ置き場を取り合って「出力が足りない」で落ちた。 */
    @Test
    void aCpuLayerReadsTheTargetWhilePixelsAreWaitingToBeUploaded() {
        String body = "<div style='opacity:.9;width:60px;height:50px'><div style='opacity:.8;width:50px;height:40px;background:#0af4'>"
                + "<div style='backdrop-filter:invert(1);width:30px;height:20px'></div></div></div>";
        SoftwareRenderBackend ref = SoftwareRendering.renderHtml(HEAD + body + "</body></html>", 64, 64, 1f, 10_000L);
        for (int depth : new int[]{2, 3, 4}) {
            GpuRenderBackend b;
            try {
                b = GpuBackends.gl(64, 64, 1f).maxLayerDepth(depth).rectTrees(false);
            } catch (Throwable t) {
                Assumptions.abort("OpenGL を使えない: " + t);
                return;
            }
            try (b) {
                SoftwareRendering.renderHtml(HEAD + body + "</body></html>", 64, 64, 10_000L, b);
                int worst = 0;
                for (int i = 0; i < 64 * 64; i++) {
                    int p = b.pixmap().pixels()[i], q = ref.pixmap().pixels()[i];
                    for (int sh = 0; sh < 32; sh += 8) worst = Math.max(worst, Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF)));
                }
                assertTrue(worst <= 3, "深さ " + depth + ": CPU 版と画素が違う: 最大差 " + worst);
            }
        }
    }

    @Test
    void softwareBackendAllocatesItsRootOnFirstUse() {
        SoftwareRenderBackend sw = new SoftwareRenderBackend(32, 16, 2f);
        assertFalse(sw.isRootAllocated(), "生成しただけでは確保しない");
        assertEquals(64, sw.pixmap().width());
        assertEquals(32, sw.pixmap().height());
        assertTrue(sw.isRootAllocated());
        SoftwareRenderBackend painted = SoftwareRendering.renderHtml(HEAD + "<div style='width:8px;height:8px;background:#f00'></div></body></html>", 32, 16, 1f, 10_000L);
        assertTrue(painted.isRootAllocated());
        assertEquals(0xFFFF0000, painted.pixmap().get(2, 2));
    }

    @Test
    void fontAndImageQueriesDoNotGoThroughTheCpuRenderer() throws Exception {
        // 構造の番人: GPU 版は CPU の描画器を経ず、自分の SceneRasterizer を回して重ね（dirtyBounds/pixmap/clearDirty）だけを読む
        // （フォント／画像は PaintResources を共有）。補間の状態はフレームのシーンが持つビューの表で、描画器はセッションの名前を持たない（BX-245A）
        String src = java.nio.file.Files.readString(java.nio.file.Path.of(
                "core/src/main/java/io/github/bulixengine/core/l4_paint/gpu_renderer/GpuRenderBackend.java")); // BX-365A: GL の包みを消し、描画器を直に見る
        for (String banned : new String[]{"sessionId(", "hasActiveAnimation(", "cpu.fonts(", "cpu.images("}) {
            assertFalse(src.contains(banned), banned + " が戻っている");
        }
    }
}
