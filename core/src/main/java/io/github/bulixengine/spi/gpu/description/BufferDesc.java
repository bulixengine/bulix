package io.github.bulixengine.spi.gpu.description;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.AvailableSince("2.0")
public record BufferDesc(long size, BufferUsage usage) {
    public BufferDesc {
        if (size <= 0) throw new IllegalArgumentException("size: " + size);
    }

    /** {@link io.github.bulixengine.spi.gpu.GpuDevice#createBuffer(BufferDesc, ByteBuffer) GpuDevice#createBuffer(BufferDesc, ByteBuffer)} の {@code memory} を確かめて返す（direct・容量が {@link #size}・ネイティブの並び）。 */
    public ByteBuffer checked(ByteBuffer memory) {
        if (!memory.isDirect() || memory.capacity() != size || memory.order() != ByteOrder.nativeOrder()) {
            throw new IllegalArgumentException("the memory must be a direct native-order buffer of " + size + " bytes: " + memory);
        }
        return memory;
    }
}
