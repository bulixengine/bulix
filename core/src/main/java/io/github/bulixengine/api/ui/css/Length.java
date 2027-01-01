package io.github.bulixengine.api.ui.css;

import org.jetbrains.annotations.ApiStatus;

/**
 * 長さ（{@code px}・{@code %}・{@code em}・{@code rem}・{@code vw}・{@code vh}）と {@code auto}。{@link Css#px} などで作る。
 * 割合や負の値を受けないプロパティ（宣言の表 {@code PropertySpecs} の文法から決まる）へ渡すと、関数が {@link IllegalArgumentException} を投げる。
 */
@ApiStatus.AvailableSince("2.0")
public final class Length implements Value<Length> {

    public static final Length ZERO = new Length("0", 0, "");
    public static final Length AUTO = new Length("auto", 0, null);

    private final String css;
    private final double number;
    /** 単位（{@code px}・{@code %} など。0 は空、{@code auto} は null）。 */
    private final String unit;

    private Length(String css, double number, String unit) {
        this.css = css;
        this.number = number;
        this.unit = unit;
    }

    private static Length of(double v, String unit) {
        return new Length(num(v) + unit, v, unit);
    }

    public static Length px(double v) {
        return of(v, "px");
    }

    public static Length pct(double v) {
        return of(v, "%");
    }

    public static Length em(double v) {
        return of(v, "em");
    }

    public static Length rem(double v) {
        return of(v, "rem");
    }

    public static Length vw(double v) {
        return of(v, "vw");
    }

    public static Length vh(double v) {
        return of(v, "vh");
    }

    static String num(double v) {
        if (!Double.isFinite(v)) throw new IllegalArgumentException("長さが有限でない: " + v);
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v);
    }

    /** 割合（{@code %}）か。 */
    boolean isPercentage() {
        return "%".equals(unit);
    }

    /** 負の長さか（{@code auto} は負でない）。 */
    boolean isNegative() {
        return unit != null && number < 0;
    }

    @Override
    public String css() {
        return css;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Length l && l.css.equals(css);
    }

    @Override
    public int hashCode() {
        return css.hashCode();
    }

    @Override
    public String toString() {
        return css;
    }
}
