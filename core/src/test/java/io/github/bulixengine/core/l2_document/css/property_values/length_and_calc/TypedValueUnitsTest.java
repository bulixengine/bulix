package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.primitives.css_units.PackedCssValue;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformOrigin;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.BorderSpacing;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.LineWidth;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.TabSize;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ④（§1.5 ⑦⑧）: 描画とレイアウトが文字列から読み直していた値を、スタイルを組むときに 1 回だけ読む算出値の型へ移した。単位は
 * {@code CssUnits} の表、式は {@code CssMath} で読む（写しの単位の表は {@code em}・{@code rem}・{@code px} だけで、{@code vw}・{@code pt}・
 * {@code calc()} を落としていた）。
 */
class TypedValueUnitsTest {
    private static final float EPS = 1e-4f;

    /** 算出の段が px にした字句（型付きの値は、px と割合とその式だけを読む。BX-399A）。 */
    private static String px(String value, float vw, float vh, float font, float rootFont) {
        return LengthUnits.computed(value, UnitBasis.of(vw, vh, font, rootFont));
    }

    @Test
    void lineWidthReadsKeywordsAndEveryLengthUnit() {
        assertEquals(1f, LineWidth.parse("thin").px());
        assertEquals(3f, LineWidth.parse(" MEDIUM ").px());
        assertEquals(5f, LineWidth.parse("thick").px());
        assertEquals(2f, LineWidth.parse("2px").px());
        assertEquals(20f, LineWidth.parse(px("2em", 0, 0, 10, 20)).px());
        assertEquals(40f, LineWidth.parse(px("2rem", 0, 0, 10, 20)).px());
        // 以前の写しの表が 0 にした単位と式
        assertEquals(4f, LineWidth.parse(px("1vw", 400, 300, 16, 16)).px(), EPS, "ビューポートの単位");
        assertEquals(4f, LineWidth.parse("3pt").px(), EPS, "絶対の長さ（3pt = 4px）");
        assertEquals(3f, LineWidth.parse("calc(1px + 2px)").px(), EPS, "数式");
        // 負・読めない値
        assertEquals(0f, LineWidth.parse("-3px").px());
        assertNull(LineWidth.parse("abc"));
        assertNull(LineWidth.parse(null));
        assertEquals("2px", LineWidth.parse(" 2px ").cssText(), "算出値の書き方は宣言のまま");
        assertEquals(LineWidth.parse("1px"), LineWidth.parse(" 1px"), "差分は書き方で比べる");
    }

    @Test
    void transformOriginReadsKeywordsPercentagesAndLengths() {
        assertArrayEquals(new float[]{0.5f, 0f}, TransformOrigin.parse("top").fractions(100, 50), EPS);
        assertArrayEquals(new float[]{0f, 0.5f}, TransformOrigin.parse("left").fractions(100, 50), EPS);
        assertArrayEquals(new float[]{0f, 1f}, TransformOrigin.parse("bottom left").fractions(100, 50), EPS);
        assertArrayEquals(new float[]{1f, 0.5f}, TransformOrigin.parse("center right").fractions(100, 50), EPS);
        assertArrayEquals(new float[]{0.2f, 0.5f}, TransformOrigin.parse("20px 25px 4px").fractions(100, 50), EPS,
                "z は読まない");
        assertArrayEquals(new float[]{0.32f, 0.64f}, TransformOrigin.parse(px("2em 2rem", 0, 0, 16, 16)).fractions(100, 50), EPS);
        // 以前の写しの表は中心にした
        assertArrayEquals(new float[]{0.8f, 0f}, TransformOrigin.parse("calc(100% - 20px) 0").fractions(100, 50), EPS,
                "割合を含む式");
        assertArrayEquals(new float[]{0.4f, 0.96f}, TransformOrigin.parse(px("10vw 0.5in", 400, 300, 16, 16)).fractions(100, 50), EPS,
                "ビューポートの単位と絶対の長さ");
        assertArrayEquals(new float[]{0f, 0f}, TransformOrigin.parse("10px 10px").fractions(0, 0), EPS, "寸法 0 の長さは 0");
        assertArrayEquals(new float[]{0.5f, 0.5f}, TransformOrigin.parse("wat").fractions(100, 50), EPS, "読めない語は中心");
        assertEquals("left top", TransformOrigin.parse("left top").cssText());
    }

    @Test
    void borderSpacingSplitsOnlyOnTopLevelWhitespace() {
        BorderSpacing one = BorderSpacing.parse("3px");
        assertEquals(3f, one.horizontalPx());
        assertEquals(3f, one.verticalPx());
        BorderSpacing calc = BorderSpacing.parse("calc(2px + 3px) 4px");
        assertEquals(5f, calc.horizontalPx(), EPS, "式の中の空白で切らない");
        assertEquals(4f, calc.verticalPx(), EPS);
        assertEquals(10f, BorderSpacing.parse(px("1vw 2vh", 1000, 500, 16, 16)).verticalPx(), EPS);
        assertNull(BorderSpacing.parse("1px 2px 3px"));
        assertNull(BorderSpacing.parse("red"));
    }

    @Test
    void tabSizeIsANumberOfSpacesOrALength() {
        assertEquals(40f, TabSize.parse("4").px(10), EPS);
        assertEquals(50f, TabSize.parse("50px").px(10), EPS);
        assertEquals(40f, TabSize.parse("calc(2 * 2)").px(10), EPS, "数を返す式は空白の幅の倍数");
        assertEquals(30f, TabSize.parse("calc(10px * 3)").px(10), EPS);
        assertEquals(20f, TabSize.parse(px("5vw", 400, 300, 16, 16)).px(10), EPS);
        assertNull(TabSize.parse("-1"));
        assertNull(TabSize.parse("auto"));
    }

    /** 数と単位の境は {@code CssUnits} の 1 か所で決める。詰めた長さの単位は px と割合だけ。 */
    @Test
    void unitNamesComeFromTheUnitTable() {
        assertEquals(CssUnits.Unit.VMIN, CssUnits.of("VMIN"));
        assertNull(CssUnits.of("furlong"));
        assertEquals(4, CssUnits.unitStart("12.5px"));
        assertEquals(3, CssUnits.unitStart("1e3"));
        for (String v : new String[]{"2px", "2%"}) {
            long packed = CssLength.parse(v, new CssExprs.Builder());
            assertEquals(v.endsWith("%") ? PackedCssValue.U_PERCENT : PackedCssValue.U_PX, PackedCssValue.unit(packed), v + " は詰めた長さ");
            assertEquals(v, CssLength.toCssString(packed, null));
        }
    }
}
