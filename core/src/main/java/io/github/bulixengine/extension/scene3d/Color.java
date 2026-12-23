package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 色（sRGB の赤・緑・青。0〜1）。書き換えられる入れ物で、演算は自分を書き換えて自分を返す。 */
@ApiStatus.AvailableSince("2.0")
public final class Color {
    private double r = 1, g = 1, b = 1;

    /** 白。 */
    public Color() {
    }

    /** @param rgb {@code 0xRRGGBB} */
    public Color(int rgb) {
        setHex(rgb);
    }

    public Color(double r, double g, double b) {
        set(r, g, b);
    }

    public double r() { return r; }

    public double g() { return g; }

    public double b() { return b; }

    /** 0〜1 の外の値は端へ寄せる。 */
    public Color set(double r, double g, double b) {
        this.r = clamp(r);
        this.g = clamp(g);
        this.b = clamp(b);
        return this;
    }

    public Color set(Color c) { return set(c.r, c.g, c.b); }

    public Color copy() { return new Color(r, g, b); }

    /** @param rgb {@code 0xRRGGBB} */
    public Color setHex(int rgb) { return set((rgb >> 16 & 0xFF) / 255.0, (rgb >> 8 & 0xFF) / 255.0, (rgb & 0xFF) / 255.0); }

    /** {@code 0xRRGGBB}（8 bit へ丸める）。 */
    public int getHex() { return (int) Math.round(r * 255) << 16 | (int) Math.round(g * 255) << 8 | (int) Math.round(b * 255); }

    /** 色相・彩度・明度（どれも 0〜1。色相は一周が 1 で、外の値は巻き戻す）で決める。 */
    public Color setHsl(double h, double s, double l) {
        double hue = h - Math.floor(h), sat = clamp(s), light = clamp(l);
        double c = (1 - Math.abs(2 * light - 1)) * sat, m = light - c / 2;
        return set(m + c * wave(hue, 0), m + c * wave(hue, 2.0 / 3), m + c * wave(hue, 1.0 / 3));
    }

    /** 色相の台形（{@code shift} だけずらす。頂上は 1、底は 0）。 */
    private static double wave(double hue, double shift) {
        double x = (hue + shift) * 6 % 6;
        return clamp(Math.abs(x - 3) - 1);
    }

    /** {@code c} へ {@code t}（0 = 自分、1 = {@code c}）だけ寄せる。 */
    public Color lerp(Color c, double t) { return set(r + (c.r - r) * t, g + (c.g - g) * t, b + (c.b - b) * t); }

    private static double clamp(double v) { return v > 0 ? Math.min(v, 1) : 0; }

    /** 同じ値の色か（書き換えられるので、表の鍵には使わない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof Color c && Double.compare(r, c.r) == 0 && Double.compare(g, c.g) == 0 && Double.compare(b, c.b) == 0;
    }

    @Override
    public int hashCode() { return 31 * (31 * Double.hashCode(r) + Double.hashCode(g)) + Double.hashCode(b); }

    @Override
    public String toString() { return String.format("#%06x", getHex()); }
}
