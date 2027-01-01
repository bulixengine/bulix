package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ResourceBudget;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewOutput;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.web.HTMLElement;
import org.junit.jupiter.api.Test;

/**
 * 描画先は、描くときに持つ（BX-403）: 初めて描くまで作らず、見えないビューは低メモリの知らせで返し、次に描くか画素を求めると同じ絵を描き直す。
 *
 * <p>何が無駄だったか: 描画先を、ビューを作ったときに確保して閉じるまで持った。追加の出力だけで見せるビューも（1152×768・2 倍で 13.5 MB）、見えない
 * ビューも持ち続け、ホストは GPU のメモリのために頁を閉じて、状態を失っていた。</p>
 */
class DrawTargetLifetimeTest {
    private static final String PAGE = "<style>body{margin:0;background:linear-gradient(#fff,#cde);font:14px sans-serif}#m{will-change:transform;width:30px;height:20px;background:#c34}</style>"
            + "<p id=t>text</p><div id=m>m</div><div style='opacity:.5;filter:blur(2px);width:40px;height:20px;background:#084'>x</div>";
    private static final int W = 160, H = 120;

    private final RecordingGpuDevice device = new RecordingGpuDevice();

    private View gpu(BulixEngine engine) {
        return engine.createView().html(PAGE).size(W, H).manualTime().target(BulixEngine.Target.GPU).hostDevice(HostGpu.device(device, Runnable::run)).build();
    }

    private static long held(View v, String category) {
        return v.resourceUsage().categories().getOrDefault(category, 0L);
    }

    @Test
    void aTargetIsMadeWhenTheViewIsFirstDrawn() {
        try (BulixEngine engine = BulixEngine.builder().build(); View v = gpu(engine)) {
            assertTrue(v.texture().isEmpty(), "まだ描いていない");
            assertEquals(0, held(v, "gpu.target"));
            v.stepLogic(0);
            ViewOutput out = v.openOutput(2f);
            assertTrue(out.texture().isEmpty(), "まだ描いていない出力");
            assertTrue(out.render(v.frames().committed().orElseThrow(), 0));
            assertEquals(2 * W, out.texture().orElseThrow().width());
            assertTrue(v.texture().isEmpty(), "追加の出力だけで見せるビューは、自分の描画先を持たない");
            assertTrue(v.frame(16, true));
            assertEquals(W, v.texture().orElseThrow().width());
            assertEquals(4L * W * H, held(v, "gpu.target"));
            v.resize(W + 40, H);
            assertTrue(v.texture().isEmpty(), "大きさを変えて、まだ描いていない");
            v.frame(32, false);
            assertEquals(W + 40, v.texture().orElseThrow().width());
        }
        assertEquals(0, device.liveTextures());
    }

    @Test
    void aHiddenViewGivesEverythingBackWhenMemoryIsLow() {
        try (BulixEngine engine = BulixEngine.builder().build(); View v = gpu(engine); View shown = gpu(engine)) {
            v.frame(0, true);
            shown.frame(0, true);
            v.setVisible(false);
            assertFalse(v.frame(16, false));
            assertTrue(v.texture().isPresent(), "求められるまでは持っておく");
            engine.budget().trim();
            assertEquals(0, v.untilNextFrameMs(), "返すための番を求める");
            assertFalse(v.frame(32, false));
            shown.frame(32, false);
            assertTrue(v.texture().isEmpty());
            assertEquals(0, v.resourceUsage().gpuBytes(), () -> v.resourceUsage().toString());
            assertTrue(shown.texture().isPresent(), "見えるビューは描画先を持ち続ける");
            assertEquals(4L * W * H, held(shown, "gpu.target"));
            assertFalse(v.frame(48, false));
            assertTrue(v.texture().isEmpty(), "見えない間は作り直さない");
            v.setVisible(true);
            assertEquals(0, v.untilNextFrameMs());
            assertTrue(v.frame(64, false), "見えた後の最初のフレーム");
            assertTrue(v.texture().isPresent());
            v.setVisible(false);
            engine.budget().trim();
            v.frame(80, false);
            assertTrue(v.texture().isEmpty());
            assertTrue(v.render(v.frames().committed().orElseThrow(), 80), "見えなくても、フレームを指せば（同じフレームでも）描く");
            assertTrue(v.texture().isPresent());
        }
        assertEquals(0, device.liveTextures());
    }

    @Test
    void aHiddenViewGivesEverythingBackWhenTheBudgetIsExceeded() {
        try (BulixEngine engine = BulixEngine.builder().build(); View v = gpu(engine)) {
            v.frame(0, true);
            v.setVisible(false);
            v.frame(16, false);
            engine.budget().limits(ResourceBudget.UNLIMITED, 1000);
            v.frame(32, false);
            assertEquals(0, v.resourceUsage().gpuBytes());
            v.setVisible(true);
            assertTrue(v.frame(48, false));
            assertEquals(4L * W * H, held(v, "gpu.target"), "見えるビューの描画先は、上限を超えても減らさない");
        }
        assertEquals(0, device.liveTextures());
    }

    /** CPU の描画でも同じ。返した後の画素は、返さなかったビューと同じ。 */
    @Test
    void thePictureComesBackTheSame() {
        try (BulixEngine engine = BulixEngine.builder().build();
             View v = engine.createView().html(PAGE).size(W, H).manualTime().build(); View kept = engine.createView().html(PAGE).size(W, H).manualTime().build()) {
            for (int i = 0; i < 5; i++) {
                for (View w : new View[]{v, kept}) {
                    if (i > 0) ((HTMLElement) w.window().getDocument().getElementById("m")).getStyle().setProperty("transform", "translate(" + 7 * i + "px,3px)");
                    w.frame(100 * i, true);
                }
                assertArrayEquals(kept.pixels(), v.pixels(), "返す前 " + i);
                v.setVisible(false);
                v.frame(100 * i + 16, false);
                engine.budget().trim();
                v.frame(100 * i + 32, false);
                assertEquals(0, held(v, "cpu.screen") / (4L * W * H), "画面の画素を返した");
                if (i % 2 == 0) assertArrayEquals(kept.pixels(), v.pixels(), "見えないまま画素を求めた " + i);
                v.setVisible(true);
                assertTrue(v.frame(100 * i + 48, false));
                kept.frame(100 * i + 48, false);
                assertArrayEquals(kept.pixels(), v.pixels(), "見えた後 " + i);
            }
        }
    }
}
