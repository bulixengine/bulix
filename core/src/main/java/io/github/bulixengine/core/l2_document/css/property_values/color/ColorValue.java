package io.github.bulixengine.core.l2_document.css.property_values.color;

/**
 * 色 1 つ。{@code c} は成分 3 つ（NaN は {@code none}＝欠けた成分）、{@code alpha} は 0〜1（NaN は欠け）。
 * 成分の尺度は空間ごとに CSS の書き方に合わせる: sRGB 系と XYZ は 0〜1、hsl / hwb は色相が度で残りが 0〜100、
 * lab / lch は L が 0〜100、oklab / oklch は L が 0〜1。
 */
public record ColorValue(ColorSpace space, double c0, double c1, double c2, double alpha) {

    public static ColorValue fromArgb(int argb) {
        return new ColorValue(ColorSpace.SRGB, ((argb >> 16) & 0xFF) / 255.0, ((argb >> 8) & 0xFF) / 255.0,
                (argb & 0xFF) / 255.0, (argb >>> 24) / 255.0);
    }

    double component(int i) {
        return i == 0 ? c0 : i == 1 ? c1 : c2;
    }

    double[] components() {
        return new double[]{c0, c1, c2};
    }

    /** 欠けた成分を 0 にした色。変換の前に使う。 */
    ColorValue withoutMissing() {
        return new ColorValue(space, zero(c0), zero(c1), zero(c2), Double.isNaN(alpha) ? 0 : alpha);
    }

    public int toArgb() {
        double[] rgb = ColorSpaces.toDeviceSrgb(this);
        double a = Double.isNaN(alpha) ? 0 : Math.clamp(alpha, 0.0, 1.0);
        return (clampByte(a * 255.0) << 24) | (clampByte(rgb[0] * 255.0) << 16)
                | (clampByte(rgb[1] * 255.0) << 8) | clampByte(rgb[2] * 255.0);
    }

static double zero(double v) {
    return Double.isNaN(v) ? 0 : v;
}

static int clampByte(double v) {
    return (int) Math.clamp(Math.round(v), 0, 255);
}
}
