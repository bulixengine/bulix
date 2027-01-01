package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 画像の画素の間の色の決め方。 */
@ApiStatus.AvailableSince("2.0")
public enum TextureFilter {
    /** 最も近い画素の色をそのまま使う（ドット絵）。 */
    NEAREST,
    /** 周りの 4 画素を混ぜる。 */
    LINEAR
}
