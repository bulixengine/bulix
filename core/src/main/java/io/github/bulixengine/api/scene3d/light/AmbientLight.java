package io.github.bulixengine.api.scene3d.light;

import org.jetbrains.annotations.ApiStatus;

/** 全ての向きから同じ強さで照らすライト（位置と向きは効かない）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AmbientLight extends Light {
}
