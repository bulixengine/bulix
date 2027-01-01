package io.github.bulixengine.benchmark.microbenchmarks;

import io.github.bulixengine.benchmark.workloads.Workloads;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.openjdk.jmh.annotations.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 完成したディスプレイリストを CPU ラスタで {@code Pixmap} に描く時間（GL を使わないので CI でも測れる）。 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xmx1g"})
@State(Scope.Thread)
public class PaintBench {

    @Param({Workloads.SHOWCASE, Workloads.GUIDEBOOK, Workloads.LARGE_LIST})
    public String doc;

    private SoftwareRenderBackend cpu;
    private io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame frame;
    private long now = 1000;

    @Setup(Level.Trial)
    public void setUp() {
        var document = DocumentLoader.parseDocument(Workloads.html(doc), "", Workloads.VIEWPORT_W, Workloads.VIEWPORT_H);
        frame = io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(document, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, Map.of(),
                new ScrollState(), FontResolver.FALLBACK, new InteractionState()).renderFrame(); // シーンのフレーム（BX-209B で列だけのフレームを消した）
        cpu = new SoftwareRenderBackend(Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, 1f).partialRepaint(false); // 毎回全面を描く
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        cpu.close();
    }

    @Benchmark
    public int softwarePaint() {
        cpu.render(frame.at(now += 16));
        return cpu.pixmap().pixels()[0];
    }
}
