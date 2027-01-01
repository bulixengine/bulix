package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 霧の濃さを決める距離の測り方（{@link io.github.bulixengine.api.scene3d.Scene#setFog(int, double, double, FogShape) Scene#setFog(int, double, double, FogShape)}）。 */
@ApiStatus.AvailableSince("2.0")
public enum FogShape {
    /** 視点からの直線の距離（初めの値）。 */
    SPHERE,
    /** 水平の距離と高さの差の、大きい方（見える広さが高さで変わらない。世界を塊で読み込み、水平の遠さで消える所を隠すとき）。 */
    CYLINDER
}
