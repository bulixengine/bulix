package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの物とその子孫を動かす再生機（{@link Scene#createAnimationMixer}）。自分では進まないので、{@link Scene#setAnimationLoop} の中で前の
 * フレームからの秒数を {@link #update} に渡す。何も動いていないフレームで {@link #update} を呼んでも、描き直しは起きない。
 *
 * <p>同じ性質を動かす動きが重なると、重み（{@link AnimationAction#setWeight}）で混ぜる。重みの合計が 1 に足りない分は、動かす前の姿勢になる。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AnimationMixer {

    /** 動かす木の根。 */
    Object3D getRoot();

    /** 動き {@code clip} の再生の状態（同じ動きにはいつも同じ物）。動かす物は、初めて呼んだときの木から名前で決める。 */
    AnimationAction clipAction(AnimationClip clip);

    /** 全ての動きを {@code deltaSeconds} 秒進めて、物の姿勢に書く。 */
    void update(double deltaSeconds);

    /** これまでに進めた時間（秒）。 */
    double getTime();

    double getTimeScale();

    /** 全体の速さ（初めは 1。0 で止まり、負で戻る）。 */
    void setTimeScale(double timeScale);

    /** 全ての動きを {@link AnimationAction#stop} する。 */
    void stopAllAction();
}
