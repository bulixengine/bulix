package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

/** シェーダー・ブレンド・深度・描画先の形式を前もって固定したもの。作ったあとは変えない。 */
@ApiStatus.AvailableSince("2.0")
public interface GpuPipeline extends AutoCloseable {
    PipelineDesc desc();

    @Override
    void close();
}
