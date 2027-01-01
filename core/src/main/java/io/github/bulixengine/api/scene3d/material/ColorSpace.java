package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 場面の色を計算するときの値（{@link io.github.bulixengine.api.scene3d.Scene#setWorkingColorSpace Scene#setWorkingColorSpace}）。 */
@ApiStatus.AvailableSince("2.0")
public enum ColorSpace {
    /** 線形の光の量（初めの値）。明るさの足し算・掛け算が、実際の光と同じになる。 */
    LINEAR_SRGB,
    /** 表示の値（sRGB）のまま。色を線形に直さずに計算するゲームや、2D の CSS の重ね方と同じ色になる。 */
    SRGB
}
