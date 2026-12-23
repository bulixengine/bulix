package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * カメラ（自分の -Z を見る）。{@link Scene#setCamera} で選ぶまで、場面は文書の {@code <camera-3d>} で描く。縦横比はいつも要素の大きさに従う。
 * {@link #lookAt} の点は、回す・寄せる操作（{@link #orbit}・場面の {@link Scene#setOrbitControls}）の中心にもなる（初めは原点）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Camera extends Object3D {

    double getNear();

    double getFar();

    /** 描く奥行きの範囲。 */
    void setClipping(double near, double far);

    /** 中心のまわりで回す（正の {@code yaw} でカメラは右へ、正の {@code pitch} で上へ。仰角は ±89° に抑える）。 */
    void orbit(double yaw, double pitch);

    /** 中心との距離（正投影なら写す高さ）を {@code factor} 倍にする（1 未満で近づく）。 */
    void dolly(double factor);
}
