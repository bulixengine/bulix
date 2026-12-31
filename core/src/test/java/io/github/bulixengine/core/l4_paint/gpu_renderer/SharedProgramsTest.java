package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuShared;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuSurface;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 組み立てたシェーダーを、同じ装置の組の描画器が分け合う（BX-403。計画書 §2.3 の {@code GpuPrograms}）。
 *
 * <p>何が遅かったか: ビューを開くたびに同じシェーダーを組み立て、GL で 9〜11 ms かかった。</p>
 */
class SharedProgramsTest {
    private final GpuShared shared = GpuShared.of(ResourcePool.unlimited());
    private final Object group = new Object();
    private final List<RecordingGpuDevice> devices = new ArrayList<>();

    /** 記録だけの装置の面。{@code lost} にすると、文脈へもう入れない。 */
    private static final class Surface implements GpuSurface {
        final RecordingGpuDevice device;
        boolean lost;

        Surface(RecordingGpuDevice device) { this.device = device; }

        @Override public GpuDevice device() { return device; }
        @Override public void enter() { if (lost) throw new IllegalStateException("文脈が無い"); }
    }

    private Surface surface(Object group) {
        RecordingGpuDevice d = new RecordingGpuDevice().shareGroup(group);
        devices.add(d);
        return new Surface(d);
    }

    private GpuRenderBackend open(Object group) {
        return new GpuRenderBackend(surface(group), 80, 60, 1f, shared);
    }

    /** 組み立てたシェーダー（同じ物を 2 度組み立てていれば落とす）。 */
    private Set<String> built() {
        Set<String> once = new HashSet<>();
        for (RecordingGpuDevice d : devices) {
            for (Command c : d.commands()) if (c instanceof Command.CreatePipeline p) assertTrue(once.add(p.shaderId()), "2 度組み立てた: " + p.shaderId());
        }
        return once;
    }

    @Test
    void renderersOnOneGpuBuildEachShaderOnce() {
        List<GpuRenderBackend> all = new ArrayList<>();
        for (int i = 0; i < 5; i++) all.add(open(group));
        assertEquals(Set.of("tex", "fx", "rects"), built());
        all.remove(0).close(); // 組み立てた描画器が先に閉じる
        all.add(open(group));
        assertEquals(3, built().size());
        for (GpuRenderBackend b : all) b.close();
        devices.clear();
        open(group).close();
        assertEquals(3, built().size(), "全て閉じた後は、組み立て直す");
    }

    @Test
    void renderersThatCannotShareBuildTheirOwn() {
        try (GpuRenderBackend a = open(group); GpuRenderBackend b = open(new Object())) {
            for (RecordingGpuDevice d : devices) assertEquals(3, d.commands().stream().filter(Command.CreatePipeline.class::isInstance)
                    .map(c -> ((Command.CreatePipeline) c).shaderId()).distinct().count());
        }
    }

    /** 文脈を失って閉じられなかった描画器の物は、残りの描画器が使わない。 */
    @Test
    void aLostRendererLeavesNothingToShare() {
        Surface gone = surface(group);
        GpuRenderBackend first = new GpuRenderBackend(gone, 80, 60, 1f, shared);
        gone.lost = true;
        assertThrows(IllegalStateException.class, first::close);
        devices.clear();
        open(group).close();
        assertEquals(3, built().size(), "失った文脈の物を分け合わない");
    }
}
