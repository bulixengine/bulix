package io.github.bulixengine.core.l1_base.stage_timing;

import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.ProfilingRenderBackend;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** 計測を有効にしても描画結果が変わらないこと、パイプラインの各段が実際に記録されること。 */
class PipelineProfilingTest {

    private static final String HTML = "<html><head><style>li{height:20px;background:#eee;border-radius:4px}"
            + " li.hot{color:#f00}</style></head><body style='margin:0'><ul>"
            + "<li id='a'>one</li><li>two</li><li>three</li></ul></body></html>";

    private static int[] renderPixels(boolean profiled) {
        StandaloneHost view = new StandaloneHost(HTML, 160, 120);
        view.ui().profiler().enable(profiled);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(160, 120, 1f)) {
            view.frame(1000, cpu, true);
            return Arrays.copyOf(cpu.pixmap().pixels(), 160 * 120);
        }
    }

    @Test
    void profilingDoesNotChangePixels() {
        int[] off = renderPixels(false);
        int[] on = renderPixels(true);
        assertArrayEquals(off, on);
    }

    @Test
    void profilingDoesNotChangeDisplayList() {
        List<TestItem> off = TestItems.of(new StandaloneHost(HTML, 160, 120).ui());
        StandaloneHost on = new StandaloneHost(HTML, 160, 120);
        on.ui().profiler().enable(true);
        assertEquals(off, TestItems.of(on.ui()));
    }

    @Test
    void everyPipelineStageIsRecorded() {
        StandaloneHost view = new StandaloneHost(HTML, 160, 120, io.github.bulixengine.core.l1_base.text.font.SystemFonts.system());
        StageProfiler profiler = view.ui().profiler();
        profiler.enable(true);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(160, 120, 1f)) {
            view.frame(1000, cpu, true);
            view.root().getElementById("a").addClass("hot");
            view.frame(1016, cpu, false);
        }
        Set<PipelineStage> seen = profiler.snapshot().stream().map(StageProfiler.StageStats::stage).collect(Collectors.toSet());
        // 新経路の段（スタイルは箱の木を組むときに解き、測ると置くは分けない。BX-176 ④）
        for (PipelineStage s : List.of(PipelineStage.BOX_TREE, PipelineStage.LAYOUT, PipelineStage.PAINT_TREE,
                PipelineStage.PAINT)) {
            assertTrue(seen.contains(s), "記録されていない段: " + s + " / 記録: " + seen);
        }
        assertFalse(seen.contains(PipelineStage.GPU), "GPU 版を使っていないので GPU は空");
        profiler.snapshot().forEach(s -> assertTrue(s.totalMs() >= 0 && s.maxMs() >= s.p50Ms()));
    }

    /** 計測器はビューごと: 片方のビューを測っても、もう片方の計測器には入らない（BX-362C。前はプロセスに 1 つで混ざった）。 */
    @Test
    void eachViewKeepsItsOwnStages() {
        StandaloneHost a = new StandaloneHost(HTML, 160, 120);
        StandaloneHost b = new StandaloneHost(HTML, 160, 120);
        a.ui().profiler().enable(true);
        try (SoftwareRenderBackend ca = new SoftwareRenderBackend(160, 120, 1f);
             SoftwareRenderBackend cb = new SoftwareRenderBackend(160, 120, 1f)) {
            a.frame(1000, ca, true);
            b.frame(1000, cb, true);
            b.root().getElementById("a").addClass("hot");
            b.frame(1016, cb, false);
        }
        assertFalse(a.ui().profiler().snapshot().isEmpty(), "測ったビューには段がある");
        assertTrue(b.ui().profiler().snapshot().isEmpty(), "測っていないビューの段は空");
        assertThrows(IllegalStateException.class, () -> StageProfiler.OFF.enable(true), "OFF は有効にできない");
    }

    /** 包みは描画の所要を渡した計測器に記録する。 */
    @Test
    void wrapperRecordsPaintIntoItsProfiler() {
        StageProfiler p = new StageProfiler();
        p.enable(true);
        StandaloneHost view = new StandaloneHost(HTML, 160, 120);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(160, 120, 1f);
             ProfilingRenderBackend wrapped = new ProfilingRenderBackend(cpu, p)) {
            view.frame(1000, wrapped, true);
        }
        assertTrue(p.snapshot().stream().anyMatch(s -> s.stage() == PipelineStage.PAINT), "包みの計測器に描画の段");
        assertTrue(view.ui().profiler().snapshot().isEmpty(), "ビューの計測器は有効にしていない");
    }

    @Test
    void profilingBackendDelegatesEverything() {
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(32, 24, 2f);
             ProfilingRenderBackend wrapped = new ProfilingRenderBackend(cpu, StageProfiler.OFF)) {
            assertSame(cpu, wrapped.delegate());
            assertEquals(2f, wrapped.devicePixelRatio());
            assertSame(cpu.pixmap(), wrapped.pixmap());
        }
    }

    /**
     * 包みはシーン（{@code SceneSource}）と描かないフレームの判定をそのまま渡す（BX-210 まで包みがシーンを捨てていて、costGate の
     * cpu の行は部分の描き直しでなく毎フレームの全面描画を測っていた）。
     */
    @Test
    void wrapperForwardsTheSceneAndTheRepaintDecision() {
        StandaloneHost view = new StandaloneHost(HTML, 160, 120);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(160, 120, 1f);
             ProfilingRenderBackend wrapped = new ProfilingRenderBackend(cpu, StageProfiler.OFF)) {
            view.frame(1000, wrapped, true);
            view.frame(1016, wrapped, true);
            assertTrue(cpu.partialFrames() > 0, "シーンが届けば 2 枚目は部分の描き直し");
            var ui = view.ui();
            assertFalse(wrapped.prepare(ui.renderFrame(null, null, 1032)).needsRepaint(),
                    "何も変わらなければ包み越しでも描かないと答える");
        }
    }
}
