package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 算出値の書き方（BX-317B）: 色は色空間を保って書き（{@link CssColor}。CSS Color 4 §15）、絶対単位だけの {@code calc()} は簡約し
 * （{@link CalcSimplifier}。CSS Values 4 §10.12）、sRGB の不透明度は 8 bit から戻る最短の桁で書く。期待値は WPT の parsing と同じ規則。
 */
class ComputedValueSerializationTest {

    private static String computed(String property, String value) {
        String page = "<div id=t style=\"" + property + ": " + value + "\"></div>";
        try (View s = BulixEngine.html(page).size(200, 100).build()) {
            s.frame(0, true);
            return s.window().getComputedStyle(s.window().getDocument().getElementById("t")).getPropertyValue(property);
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

    /**
     * 再現（BX-325 ①）: 解析で読んだ値を読み直さずに通すと、注釈だけで区切った成分（{@code rgb(10/**&#47;175/**&#47;10)}）の間に空白の字句が
     * 無く、空白で語を分ける読み手が 1 語と読んだ（WPT {@code background-color-rgb-001}）。
     */
    @Test
    void commentsBetweenComponentsSeparateThem() {
        assertEquals("rgb(10, 175, 10)", computed("background-color", "rgb(10/* a */175/* b */10/100%)"));
        assertEquals("rgb(10, 75, 125)", computed("background-color", "rgb(10/* a */75/* b */125)"));
        assertEquals("1px", computed("border-top-width", "1px/* a */solid; border-top: 1px/**/solid"), "ショートハンドの語も分ける");
    }

    @Test
    void calcWithAbsoluteUnitsIsSimplified() {
        assertEquals("6px", computed("column-gap", "calc(1in - 90px)"));
        assertEquals("0px", computed("column-gap", "calc(10px - 20px)"), "負を取らないプロパティは 0 で止める");
        assertEquals("calc(5% + 10px)", computed("min-width", "calc(10px + 5%)"), "割合と長さが混じれば割合が先");
        assertEquals("calc(0% + 10px)", computed("min-width", "calc(10px + 5% - 5%)"), "係数が 0 でも両方の項を書く");
    }
}
