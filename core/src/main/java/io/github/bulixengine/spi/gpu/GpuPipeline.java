package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import org.jetbrains.annotations.ApiStatus;

/** シェーダー・ブレンド・深度・描画先の形式を前もって固定したもの。作ったあとは変えない。 */
@ApiStatus.AvailableSince("2.0")
public interface GpuPipeline extends AutoCloseable {
    PipelineDesc desc();

    /** {@code desc} の描く口が、{@code of} とシェーダーの組み立てを分け合えるか確かめる（{@link GpuDevice#sharePipeline} の実装が呼ぶ）。 */
    static void checkSharable(PipelineDesc desc, GpuPipeline of) {
        if (!desc.shader().equals(of.desc().shader()) || !desc.vertexLayout().equals(of.desc().vertexLayout())) {
            throw new IllegalArgumentException("シェーダーか頂点の並びが違う: " + desc.shader().id() + " / " + of.desc().shader().id());
        }
    }

    @Override
    void close();
}
