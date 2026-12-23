package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 自分の位置から全ての向きへ照らすライト。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface PointLight extends Light {

    /** 光が届かなくなる距離。 */
    double getRange();

    void setRange(double range);
}
