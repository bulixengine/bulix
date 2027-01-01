package io.github.bulixengine.whole_page.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

/**
 * 大きさの変更（BX-403）: 描画器を作り直さず、同じ描画器の {@link RenderBackend#resize} で変える。変えた後の絵は、初めからその大きさの描画器と同じ。
 *
 * <p>何が遅かったか: 公開のビューだけが大きさの変更のたびに描画器を作り直し、GPU ではシェーダーを組み立て直した（1 回 7〜8 ms）。</p>
 */
class ResizedRendererTest {
    private static final int[][] SIZES = {{300, 200}, {120, 90}, {120, 260}, {200, 140}};
    private static final float[] SCALES = {1f, 1.5f, 1f, 2f};
    private static final String PAGE = "<style>body{margin:0;font:14px sans-serif;background:linear-gradient(#fff,#cde)}"
            + "#m{will-change:transform;width:40px;height:20px;background:#c34}"
            + "#s{width:100px;height:50px;overflow:auto}</style>"
            + "<p id=t>text 0</p><div style='opacity:.5;width:50%;height:30%;position:absolute;right:0;bottom:0;background:#39c'>half</div>"
            + "<div id=m>m</div><div id=s><div style='height:400px;background:linear-gradient(red,blue)'>scroll</div></div>"
            + "<div style='filter:blur(2px);width:40px;height:20px;background:#084'></div>";

    private static StandaloneHost page(int w, int h) {
        StandaloneHost v = new StandaloneHost(PAGE, w, h, FontResolver.FALLBACK);
        v.clock(new Clock.Manual());
        return v;
    }

    private static void step(StandaloneHost v, int i) {
        v.ui().findNode("t").setTextContent("text " + i);
        v.ui().findNode("m").setStyleProperty("transform", "translate(" + 3 * i + "px," + i + "px)");
    }

    @Test
    void aResizedCpuRendererPaintsLikeANewOne() {
        int clear = 0x80FF8800;
        try (SoftwareRenderBackend kept = new SoftwareRenderBackend(200, 140, 1f).clearColor(clear)) {
            for (int i = 0; i < SIZES.length; i++) {
                int w = SIZES[i][0], h = SIZES[i][1];
                kept.resize(w, h, SCALES[i]);
                try (StandaloneHost a = page(w, h); StandaloneHost b = page(w, h); SoftwareRenderBackend fresh = new SoftwareRenderBackend(w, h, SCALES[i]).clearColor(clear)) {
                    for (int f = 0; f < 5; f++) {
                        step(a, f);
                        step(b, f);
                        a.frame(1000 + 16 * f, kept, f == 0);
                        b.frame(1000 + 16 * f, fresh, f == 0);
                        String when = w + "x" + h + "@" + SCALES[i] + " フレーム " + f;
                        assertEquals(fresh.pixmap().width(), kept.pixmap().width(), when);
                        assertArrayEquals(fresh.pixmap().pixels(), kept.pixmap().pixels(), when);
                    }
                }
            }
        }
    }

    @Test
    void theGpuRendererBuildsNoShaderAndNoBufferWhenItIsResized() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend b = new GpuRenderBackend(() -> rec, 200, 140, 1f); StandaloneHost v = page(200, 140)) {
            for (int f = 0; f < 3; f++) {
                step(v, f);
                v.frame(1000 + 16 * f, b, f == 0);
            }
            rec.clearLog();
            for (int i = 0; i < SIZES.length; i++) {
                b.resize(SIZES[i][0], SIZES[i][1], SCALES[i]);
                v.resize(SIZES[i][0], SIZES[i][1]);
                v.frame(2000 + 16 * i, b, true);
            }
            assertEquals(0, rec.count(Command.CreatePipeline.class) + rec.count(Command.SharePipeline.class), "描く口");
            assertEquals(0, rec.count(Command.CreateBuffer.class), "バッファ");
        }
        assertEquals(0, rec.liveTextures());
    }

    @Test
    void aViewKeepsItsRendererWhenItIsResized() {
        try (View v = BulixEngine.html(PAGE).size(200, 140).manualTime().build()) {
            RenderBackend first = ((EngineSurface) v).backend();
            v.frame(0, true);
            for (int i = 0; i < SIZES.length; i++) {
                v.resize(SIZES[i][0], SIZES[i][1], SCALES[i]);
                v.frame(16 * (i + 1), true);
                assertSame(first, ((EngineSurface) v).backend());
                assertEquals(Math.round(SIZES[i][0] * SCALES[i]) * Math.round(SIZES[i][1] * SCALES[i]), v.pixels().length);
            }
        }
    }
}
