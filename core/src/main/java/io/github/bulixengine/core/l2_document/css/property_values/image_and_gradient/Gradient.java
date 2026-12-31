package io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient;

import java.util.List;

/** グラデーションの共通の持ち物。 */
public sealed interface Gradient permits CssGradient.LinearGradient, CssGradient.RadialGradient, CssGradient.ConicGradient {
    List<CssGradient.ColorStop> stops();

    /** {@code repeating-*} か。 */
    boolean repeating();

    /** 補間空間。null は乗算済みアルファの sRGB（書かれておらず、色が全部古い書き方のとき）。 */
    CssGradient.Interpolation space();

    /** 補間空間の書き方。sRGB の既定なら null。 */
    default String colorSpace() {
        return space() == null ? null : space().text();
    }
}
