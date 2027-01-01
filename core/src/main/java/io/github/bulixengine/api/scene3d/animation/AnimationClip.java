package io.github.bulixengine.api.scene3d.animation;

import org.jetbrains.annotations.ApiStatus;

/**
 * ひとまとまりの動き（歩く・振り向くなど）。glTF のモデルの動きは {@link io.github.bulixengine.api.scene3d.Object3D#getAnimations Object3D#getAnimations}、自分で作る動きは
 * {@link io.github.bulixengine.api.scene3d.Scene#createAnimationClip Scene#createAnimationClip} で得て、{@link io.github.bulixengine.api.scene3d.AnimationMixer#clipAction AnimationMixer#clipAction} で再生する。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AnimationClip {

    /** 名前（glTF で名前が無ければ空文字）。 */
    String getName();

    /** 長さ（秒）。 */
    double getDuration();
}
