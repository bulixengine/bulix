package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SVG の中の値の読みが CSS と同じ 1 か所を通る: 割合の不透明度・字の大きさの語と割合と {@code em}・相対の太さ。以前は SVG の描き手が自分で読み、
 * {@code opacity="50%"} は読めずに 1、{@code font-size="large"} は 16px、入れ子の {@code 2em} はいつも 32px、{@code font-size="50%"} は 0 になった。
 */
class SvgSharedValuesTest {

    private static Pixmap draw(String body) {
        return SvgImage.parse("<svg width='120' height='60'>" + body + "</svg>").rasterize(120, 60, 0xFF000000, SystemFonts.system(), null);
    }

    private static int alpha(String attributes) {
        return draw("<rect width='20' height='20' " + attributes + "/>").getStraight(5, 5) >>> 24;
    }

    private static void same(String expected, String actual) {
        Pixmap e = draw(expected);
        assertTrue(Arrays.stream(e.pixels()).anyMatch(p -> p != 0), "見本に絵がある: " + expected);
        assertArrayEquals(e.pixels(), draw(actual).pixels(), actual);
    }

    @Test
    void opacitiesAcceptPercentages() {
        for (String name : new String[]{"opacity", "fill-opacity"}) {
            assertEquals(alpha(name + "='0.4'"), alpha(name + "='40%'"), name);
            assertEquals(alpha(name + "='0.4'"), alpha("style='" + name + ":40%'"), name + "（style 属性）");
        }
        same("<path d='M0 10H50' stroke='#000' stroke-width='8' stroke-opacity='0.4'/>",
                "<path d='M0 10H50' stroke='#000' stroke-width='8' stroke-opacity='40%'/>");
        String gradient = "<linearGradient id='g'><stop offset='%s' stop-color='#f00' stop-opacity='%s'/><stop offset='1' stop-color='#00f'/></linearGradient>"
                + "<rect width='40' height='20' fill='url(#g)'/>";
        same(gradient.formatted("0.25", "0.4"), gradient.formatted("25%", "40%"));
    }

    private static void assumeText() {
        Assumptions.assumeTrue(SystemFonts.system().resolve("sans-serif") instanceof OutlineFontFace, "輪郭の書体が無い環境");
    }

    /** 不透明な画素のある行の数。 */
    private static int inkHeight(String body) {
        Pixmap p = draw(body);
        int rows = 0;
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 120; x++) {
                if ((p.getStraight(x, y) >>> 24) > 128) {
                    rows++;
                    break;
                }
            }
        }
        return rows;
    }

    @Test
    void fontSizesUseTheParentAndTheKeywordTable() {
        assumeText();
        String text = "<g font-size='%s'><text y='40' font-size='%s'>Hx</text></g>";
        same(text.formatted("20", "40"), text.formatted("20", "2em"));
        same(text.formatted("20", "30"), text.formatted("20", "150%"));
        same(text.formatted("20", "18"), text.formatted("20", "large"));
        same(text.formatted("20", "24"), text.formatted("20", "larger"));
        same(text.formatted("20", "22"), text.formatted("20", "calc(1em + 2px)"));
        same(text.formatted("20", "20"), text.formatted("20", "-3px"));
        same("<g font-size='20'><g font-size='40'><text y='40'>Hx</text></g></g>", "<g font-size='20'><g font-size='2em'><text y='40'>Hx</text></g></g>");
    }

    @Test
    void fontWeightsAreNumbersOfTheSameTable() {
        assumeText();
        String text = "<g font-weight='%s'><text y='40' font-size='30' font-weight='%s'>Hx</text></g>";
        same(text.formatted("400", "700"), text.formatted("400", "bolder"));
        same(text.formatted("400", "700"), text.formatted("400", "bold"));
        same(text.formatted("400", "650"), text.formatted("400", "calc(600 + 50)"));
        same(text.formatted("700", "400"), text.formatted("700", "lighter"));
        // 100 の倍数でない太さを canvas の自前の読み手が大きさと読み違え、書体の指定ごと捨てていた（10px になった）
        assertEquals(inkHeight(text.formatted("400", "400")), inkHeight(text.formatted("400", "450")), 1);
    }
}
