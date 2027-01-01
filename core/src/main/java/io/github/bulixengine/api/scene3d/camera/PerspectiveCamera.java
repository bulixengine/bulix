package io.github.bulixengine.api.scene3d.camera;

import io.github.bulixengine.api.scene3d.Camera;
import org.jetbrains.annotations.ApiStatus;

/** 透視投影のカメラ。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface PerspectiveCamera extends Camera {

    /** 縦の画角（度）。 */
    double getFov();

    void setFov(double degrees);
}
