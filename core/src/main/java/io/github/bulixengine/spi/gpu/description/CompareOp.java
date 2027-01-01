package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/** 描く画素の奥行きと、既にある奥行きの比べ方（真なら描く。奥行きは手前ほど小さい）。並びは GL・Vulkan の値の順。 */
@ApiStatus.AvailableSince("2.0")
public enum CompareOp { NEVER, LESS, EQUAL, LESS_EQUAL, GREATER, NOT_EQUAL, GREATER_EQUAL, ALWAYS }
