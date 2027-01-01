package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/**
 * 記録列の読み口。{@code sampler} は GLSL の変数名、{@code bufferIndex} は {@code GpuBindings#records} の何番目のバッファか、
 * {@code unit} はそのサンプラーのテクスチャユニット（GL）。
 */
@ApiStatus.AvailableSince("2.0")
public record RecordView(String sampler, int bufferIndex, ViewFormat format, int unit) {
}
