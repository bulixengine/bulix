package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import io.github.bulixengine.api.scene3d.animation.AnimationLoop;
import org.jetbrains.annotations.ApiStatus;

/**
 * 動き 1 つの再生の状態（{@link AnimationMixer#clipAction}）。初めは止まっていて、{@link #play} した後に {@link AnimationMixer#update} が進める。
 * 終わりまで再生した動きと {@link #fadeOut} で消えた動きは効かなくなるので、もう 1 度使うときは {@code reset().play()} とする。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AnimationAction {

    AnimationClip getClip();

    AnimationAction play();

    /** やめて初めへ戻す。ほかの動きが使っていない性質は、動かす前の値へすぐ戻る。 */
    AnimationAction stop();

    /** 時刻・繰り返し・重みの移り変わりを初めへ戻す（再生しているかは変えない）。 */
    AnimationAction reset();

    /** 今、進んでいるか（終わった・止めた・{@link #setPaused} した動きは偽）。 */
    boolean isRunning();

    boolean isPaused();

    /** 今の姿勢のまま止める。 */
    AnimationAction setPaused(boolean paused);

    /** 動きの中の今の時刻（秒）。 */
    double getTime();

    AnimationAction setTime(double seconds);

    double getTimeScale();

    /** この動きの速さ（初めは 1。負で逆向き）。 */
    AnimationAction setTimeScale(double timeScale);

    double getWeight();

    /** 混ぜる重み（0 以上。初めは 1）。 */
    AnimationAction setWeight(double weight);

    /** 移り変わりも含めた今の重み（効いていなければ 0）。 */
    double getEffectiveWeight();

    /**
     * 繰り返し方（初めは {@link AnimationLoop#REPEAT} で限りなく）。
     *
     * @param repetitions 回数（{@link Double#POSITIVE_INFINITY} なら限りなく。{@link AnimationLoop#ONCE} では使わない）
     */
    AnimationAction setLoop(AnimationLoop loop, double repetitions);

    boolean isClampWhenFinished();

    /** 終わったとき、最後の姿勢に留まるか（初めは偽で、動かす前の姿勢へ戻る）。 */
    AnimationAction setClampWhenFinished(boolean clamp);

    /** 重みを {@code seconds} 秒で 0 から上げる。 */
    AnimationAction fadeIn(double seconds);

    /** 重みを {@code seconds} 秒で 0 へ下げる。 */
    AnimationAction fadeOut(double seconds);

    /** この動きから {@code next} へ {@code seconds} 秒で移り変わる（{@code next} は {@link #play} しておく）。 */
    AnimationAction crossFadeTo(AnimationAction next, double seconds);
}
