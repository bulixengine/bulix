package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

import java.nio.ByteBuffer;

/** パイプラインと、それが読む資源。{@code records} はレコード列、{@code uniforms} はパスごとの定数ブロック（無ければ null）。 */
@ApiStatus.AvailableSince("2.0")
public record GpuBindings(GpuBuffer[] records, GpuTexture[] textures, ByteBuffer uniforms) {
    public static final GpuBindings NONE = new GpuBindings(new GpuBuffer[0], new GpuTexture[0], null);
}
