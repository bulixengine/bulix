package io.github.bulixengine.core.l2_document.css.property_values.color;

import java.util.Locale;

/** 色空間。極座標の空間（hsl / hwb / lch / oklch）は成分 0〜2 のどれかが色相（度）。 */
enum ColorSpace {
    SRGB("srgb"), SRGB_LINEAR("srgb-linear"), DISPLAY_P3("display-p3"), DISPLAY_P3_LINEAR("display-p3-linear"), A98_RGB("a98-rgb"),
    PROPHOTO_RGB("prophoto-rgb"), REC2020("rec2020"), XYZ_D50("xyz-d50"), XYZ_D65("xyz-d65"),
    LAB("lab"), LCH("lch"), OKLAB("oklab"), OKLCH("oklch"), HSL("hsl"), HWB("hwb");

    final String id;

    ColorSpace(String id) {
        this.id = id;
    }

    static ColorSpace of(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("xyz")) return XYZ_D65;
        for (ColorSpace s : values()) {
            if (s.id.equals(n)) return s;
        }
        return null;
    }

    /** 色相の成分の番号。極座標でなければ -1。 */
    int hueIndex() {
        return switch (this) {
            case HSL, HWB -> 0;
            case LCH, OKLCH -> 2;
            default -> -1;
        };
    }

    /** sRGB の色域に収まるはずの空間（範囲外の値は切り詰める）。 */
    boolean isSrgbBounded() {
        return this == SRGB || this == SRGB_LINEAR || this == HSL || this == HWB;
    }
}
