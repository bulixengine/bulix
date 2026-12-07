package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 算出値の書き方（M7-2b）: 色は色空間を保って書き（{@link CssColor}。CSS Color 4 §15）、絶対単位だけの {@code calc()} は簡約し
 * （{@link CalcSimplifier}。CSS Values 4 §10.12）、sRGB の不透明度は 8 bit から戻る最短の桁で書く。期待値は WPT の parsing と同じ規則。
 */
class ComputedValueSerializationTest {

    private static String computed(String property, String value) {
        String page = "<div id=t style=\"" + property + ": " + value + "\"></div>";
        try (WebViewSurface s = EnderEngine.html(page).size(200, 100).build()) {
            s.frame(0, true);
            return s.dom().getComputedStyle(s.dom().getElementById("t")).getPropertyValue(property);
        }
    }

    @Test
    void colorsKeepTheirColorSpace() {
        assertEquals("color(display-p3 1 0 0)", computed("color", "color(display-p3 1 0 0)"));
        assertEquals("color(display-p3-linear 0.5 0 1 / 0.25)", computed("color", "color(display-p3-linear 50% 0 1 / 25%)"));
        assertEquals("oklch(0.5 0.1 120 / 0.5)", computed("color", "oklch(0.5 0.1 120 / 50%)"));
        assertEquals("lab(50 none 20)", computed("color", "lab(50 none 20)"), "none は none のまま");
        assertEquals("color(srgb 1 0 0)", computed("color", "rgb(from red r g b)"), "相対色の rgb() は color(srgb …)");
        assertEquals("rgb(255, 0, 0)", computed("color", "red"), "旧来の sRGB は rgb()");
    }

    @Test
    void legacyAlphaUsesTheShortestRoundTrip() {
        assertEquals("rgba(0, 0, 0, 0.5)", computed("color", "rgba(0, 0, 0, 0.5)"));
        assertEquals("rgba(0, 0, 0, 0.2)", computed("color", "rgba(0, 0, 0, 0.2)"));
        assertEquals("rgba(0, 0, 0, 0.004)", computed("color", "rgba(0, 0, 0, 0.004)"), "2 桁で戻らない値は 3 桁");
    }

    @Test
    void calcWithAbsoluteUnitsIsSimplified() {
        assertEquals("6px", computed("column-gap", "calc(1in - 90px)"));
        assertEquals("0px", computed("column-gap", "calc(10px - 20px)"), "負を取らないプロパティは 0 で止める");
        assertEquals("calc(5% + 10px)", computed("min-width", "calc(10px + 5%)"), "割合と長さが混じれば割合が先");
        assertEquals("calc(0% + 10px)", computed("min-width", "calc(10px + 5% - 5%)"), "係数が 0 でも両方の項を書く");
    }
}
