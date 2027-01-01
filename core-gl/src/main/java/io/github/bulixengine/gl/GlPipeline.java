package io.github.bulixengine.gl;

import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;

/**
 * {@link GlDevice} の描く口: シェーダーのプログラムと、描くときの設定（{@link GlPassState} が GL へ設定する）。プログラムは、シェーダーと頂点の並びが
 * 同じ口で分け合う（重ね方だけが違う口を増やしても、コンパイルは 1 回）。
 */
final class GlPipeline implements GpuPipeline {
    private final GlDevice device;
    final PipelineDesc desc;
    final GlProgram program;
    private boolean closed;

    GlPipeline(GlDevice device, PipelineDesc desc, GlProgram program) {
        this.device = device;
        this.desc = desc;
        this.program = program;
    }

    @Override public PipelineDesc desc() { return desc; }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        device.closed(program);
    }
}
