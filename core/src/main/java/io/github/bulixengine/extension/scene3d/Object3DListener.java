package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 3D の物のイベントの受け手（{@link SceneNode#addEventListener}）。 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface Object3DListener {
    void handleEvent(Object3DEvent event);
}
