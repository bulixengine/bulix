package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 平行な光（自分の -Z へ進む。位置は効かない）。向きは {@link #setDirection} か {@link #lookAt} で決める。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DirectionalLight extends Light {

    /** 光の進む向き（親から見た向き）。 */
    void setDirection(double x, double y, double z);

    /** 影を落とすか。 */
    boolean isCastShadow();

    /**
     * 影を落とすか（初めは偽）。影は 1 灯分で、明るさに効く指向性のライト（最初の 1 灯）だけが落とす。影を写す範囲と向きは、場面とカメラから
     * 決まる。GPU で描くときだけ出る（CPU の描画では影は無い）。
     */
    void setCastShadow(boolean cast);

    double getShadowDistance();

    /** 影を描く、カメラからの距離（初めは 100）。短いほど影の縁が細かくなる。場面がこれより小さければ場面の大きさに合わせる。 */
    void setShadowDistance(double distance);
}
