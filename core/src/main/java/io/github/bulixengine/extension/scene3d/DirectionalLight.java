package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 平行な光（自分の -Z へ進む。位置は効かない）。向きは {@link #setDirection} か {@link #lookAt} で決める。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DirectionalLight extends Light {

    /** 光の進む向き（親から見た向き）。 */
    void setDirection(double x, double y, double z);
}
