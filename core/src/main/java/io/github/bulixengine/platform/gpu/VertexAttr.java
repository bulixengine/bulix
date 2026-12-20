package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

@ApiStatus.AvailableSince("2.0")
public record VertexAttr(int location, String name, int components, int offsetBytes) {
}
