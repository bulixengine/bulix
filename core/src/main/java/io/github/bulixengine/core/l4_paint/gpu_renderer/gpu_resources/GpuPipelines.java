package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.util.HashMap;
import java.util.Map;

/**
 * 描画器 1 つが使う描く口（BX-403）: 記述ごとに 1 つを、初めに要るときに置き場 {@link GpuPrograms} から開き、描画器を閉じるまで持つ（中身は変わらない
 * ので、終えられなかったフレームの後も使い続ける）。部品（図形・3D）は借りて使うだけで、閉じない。
 */
public final class GpuPipelines implements AutoCloseable {
    public final GpuDevice device;
    private final GpuPrograms programs;
    private final Map<PipelineDesc, GpuPipeline> open = new HashMap<>();

    public GpuPipelines(GpuDevice device, GpuPrograms programs) {
        this.device = device;
        this.programs = programs;
    }

    /** ほかと分け合わずに {@code device} で開く。 */
    public static GpuPipelines alone(GpuDevice device) {
        return new GpuPipelines(device, new GpuPrograms());
    }

    /** {@code desc} の描く口（閉じない）。 */
    public GpuPipeline of(PipelineDesc desc) {
        GpuPipeline p = open.get(desc);
        if (p == null) open.put(desc, p = programs.open(device, desc));
        return p;
    }

    /** 閉じずに手放す（{@link GpuPrograms#forget}）。 */
    public void forget() {
        for (GpuPipeline p : open.values()) programs.forget(device, p);
        open.clear();
    }

    @Override
    public void close() {
        OwnedResources gone = new OwnedResources();
        for (GpuPipeline p : open.values()) gone.own(() -> programs.close(device, p));
        open.clear();
        gone.close();
    }
}
