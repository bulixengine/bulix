package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

@ApiStatus.AvailableSince("2.0")
public record BufferDesc(long size, BufferUsage usage) {
    public BufferDesc {
        if (size <= 0) throw new IllegalArgumentException("size: " + size);
    }
}
