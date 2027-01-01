package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/** レコード列のバッファを、シェーダーの{@code samplerBuffer} が引く形（同じバッファの別の読み方を別のサンプラーに）。 */
@ApiStatus.AvailableSince("2.0")
public enum ViewFormat { FLOAT32, INT32, HALF16, RGBA_FLOAT32, RGBA_INT32 }
