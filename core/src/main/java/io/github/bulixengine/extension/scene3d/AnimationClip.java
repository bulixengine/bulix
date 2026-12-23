package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * ひとまとまりの動き（歩く・振り向くなど）。glTF のモデルの動きは {@link Object3D#getAnimations}、自分で作る動きは
 * {@link Scene#createAnimationClip} で得て、{@link AnimationMixer#clipAction} で再生する。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AnimationClip {

    /** 名前（glTF で名前が無ければ空文字）。 */
    String getName();

    /** 長さ（秒）。 */
    double getDuration();
}
