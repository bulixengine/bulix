package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 自分の位置から -Z へ円錐に照らすライト。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface SpotLight extends Light {

    /** 光が届かなくなる距離。 */
    double getRange();

    void setRange(double range);

    /** 光の進む向き（親から見た向き）。 */
    void setDirection(double x, double y, double z);

    /** 円錐の半角（ラジアン）。 */
    double getAngle();

    void setAngle(double radians);

    /** 縁のぼけ（0 = くっきり、1 = 中心から弱まる）。 */
    double getPenumbra();

    void setPenumbra(double penumbra);
}
