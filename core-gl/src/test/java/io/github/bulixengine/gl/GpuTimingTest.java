package io.github.bulixengine.gl;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** GPU のタイマークエリ。GL を作れない環境・タイマークエリの無い GL ではスキップする。 */
class GpuTimingTest {

    private static final String HTML = "<html><body style='margin:0'>"
            + "<div style='width:200px;height:100px;background:#36c;border-radius:12px;box-shadow:0 4px 12px #000'></div>"
            + "</body></html>";

    private static GpuRenderBackend open() {
        try {
            return GpuBackends.gl(256, 128, 1f);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return null;
        }
    }

    @Test
    void timingIsOffByDefaultAndTouchesNoQueries() {
        try (GpuRenderBackend gl = open()) {
            assertEquals(-1.0, gl.surface().lastGpuMillis());
            StandaloneHost view = new StandaloneHost(HTML, 256, 128);
            for (int i = 0; i < 5; i++) view.frame(1000 + i * 16L, gl, true);
            assertEquals(-1.0, gl.surface().lastGpuMillis());
        }
    }

    @Test
    void enabledTimingDeliversResultsWithoutChangingPixels() {
        try (GpuRenderBackend plain = open(); GpuRenderBackend timed = open()) {
            Assumptions.assumeTrue(timed.surface().enableGpuTiming(), "タイマークエリ非対応");
            assertTrue(timed.surface().enableGpuTiming(), "2 回呼んでもよい");
            StageProfiler profiler = new StageProfiler();
            profiler.enable(true);
            timed.profiler(profiler);
            {
                StandaloneHost a = new StandaloneHost(HTML, 256, 128);
                StandaloneHost b = new StandaloneHost(HTML, 256, 128);
                for (int i = 0; i < 40; i++) {
                    a.frame(1000 + i * 16L, plain, true);
                    b.frame(1000 + i * 16L, timed, true);
                }
                assertArrayEquals(plain.pixmap().pixels(), timed.pixmap().pixels(), "計測は絵を変えない");
                assertTrue(timed.surface().lastGpuMillis() >= 0, "40 フレーム描けば結果が届く");
                assertTrue(profiler.snapshot().stream().anyMatch(s -> s.stage() == PipelineStage.GPU), "描画器に渡した計測器に GPU の段");
            }
        }
    }
}
