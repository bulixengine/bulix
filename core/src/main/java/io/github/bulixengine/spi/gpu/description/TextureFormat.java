package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/**
 * {@code RGBA8}・{@code RGBA8_SRGB}（中身は同じで、シェーダが読むと線形になる。補間も線形で、描画先にはできない）・{@code R8}・{@code RGBA16F}・
 * {@code DEPTH24}。内容を読み書きする命令（upload・readback）は RGBA8・RGBA8_SRGB・R8 だけ。
 * コピー・MSAA の解決は RGBA16F も通す（3D の HDR）。
 */
@ApiStatus.AvailableSince("2.0")
public enum TextureFormat {
    RGBA8(4), RGBA8_SRGB(4), R8(1), RGBA16F(8), DEPTH24(4);

    public final int bytesPerPixel;

    TextureFormat(int bytesPerPixel) {
        this.bytesPerPixel = bytesPerPixel;
    }
}
