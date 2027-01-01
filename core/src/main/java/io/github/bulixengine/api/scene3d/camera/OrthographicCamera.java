package io.github.bulixengine.api.scene3d.camera;

import io.github.bulixengine.api.scene3d.Camera;
import org.jetbrains.annotations.ApiStatus;

/** 正投影のカメラ（遠くの物も同じ大きさに写す）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface OrthographicCamera extends Camera {

    /** 縦に写すワールドの長さ（横は要素の縦横比で決まる）。 */
    double getHeight();

    void setHeight(double height);
}
