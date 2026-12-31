package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-313J の長時間試験で見つけた不具合の再現: GPU の描画器は大きさを変えると CPU の部品（字形の記憶を持つ）を作り直すので、同じ文字を描いても
 * 字形の画像が別物になる。字形のアトラスは画像の同一性で引くので、修正前は大きさを変えるたびに同じ字形を積み増し、上限（4096²）で全部を
 * 捨てるまで広がり続けた（古い字形の画像も持ち続けた）。今は作り直すときにアトラスも空にする。
 */
class GpuAtlasResizeTest {
    private static String textPage() {
        StringBuilder sb = new StringBuilder("<html><body style='margin:0;background:#fff;font-size:14px'>");
        for (int i = 0; i < 60; i++) sb.append("<p style='margin:2px'>The quick brown fox jumps over the lazy dog ").append(i).append("</p>");
        return sb.append("</body></html>").toString();
    }

    @Test
    void repeatedResizesDoNotGrowTheGlyphAtlas() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        long t = 1000;
        try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 600, 800, 1f);
             StandaloneHost h = new StandaloneHost(textPage(), 600, 800, FontResolver.FALLBACK)) {
            h.frame(t += 16, be, true);
            int first = be.atlasSize();
            long bytes = be.account().usage().categories().get("gpu.atlas");
            assertTrue(be.gpuGlyphCount() > 0, "字形を GPU で描く");
            for (int i = 0; i < 400; i++) {
                int w = 560 + (i % 2) * 40;
                be.resize(w, 800, 1f);
                h.resize(w, 800);
                h.frame(t += 16, be, true);
            }
            be.resize(600, 800, 1f);
            h.resize(600, 800);
            h.frame(t += 16, be, true);
            assertEquals(first, be.atlasSize(), "大きさを 400 回変えてもアトラスは広がらない");
            assertEquals(bytes, be.account().usage().categories().get("gpu.atlas"));
        }
        assertEquals(0, rec.liveTextures());
    }
}
