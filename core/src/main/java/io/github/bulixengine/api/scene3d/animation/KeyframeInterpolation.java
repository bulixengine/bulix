package io.github.bulixengine.api.scene3d.animation;

import org.jetbrains.annotations.ApiStatus;

/** キーとキーの間の値の決め方（{@link KeyframeTrack}）。 */
@ApiStatus.AvailableSince("2.0")
public enum KeyframeInterpolation {
    /** 次のキーまで、前のキーの値のまま。 */
    DISCRETE,
    /** 直線（向きは最短の弧）。 */
    LINEAR,
    /** 3 次の曲線（glTF の {@code CUBICSPLINE}）。キー 1 つに、入る傾き・値・出る傾きの 3 つの値を並べる。 */
    CUBIC_SPLINE
}
