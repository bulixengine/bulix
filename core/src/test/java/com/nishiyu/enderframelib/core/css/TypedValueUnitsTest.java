package com.nishiyu.enderframelib.core.css;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import com.nishiyu.enderframelib.core.css.model.TextWrap;
import com.nishiyu.enderframelib.core.kernel.style.CssUnits;
import com.nishiyu.enderframelib.core.kernel.style.PackedCssValue;
import org.junit.jupiter.api.Test;

/**
 * M8-8 ④（§1.5 ⑦⑧）: 描画とレイアウトが文字列から読み直していた値を、スタイルを組むときに 1 回だけ読む算出値の型へ移した。単位は
 * {@code CssUnits} の表、式は {@code CssMath} で読む（写しの単位の表は {@code em}・{@code rem}・{@code px} だけで、{@code vw}・{@code pt}・
 * {@code calc()} を落としていた）。
 */
class TypedValueUnitsTest {
    private static final float EPS = 1e-4f;

    @Test
    void lineWidthReadsKeywordsAndEveryLengthUnit() {
        assertEquals(1f, LineWidth.parse("thin").px(0, 0, 16, 16));
        assertEquals(3f, LineWidth.parse(" MEDIUM ").px(0, 0, 16, 16));
        assertEquals(5f, LineWidth.parse("thick").px(0, 0, 16, 16));
        assertEquals(2f, LineWidth.parse("2px").px(0, 0, 10, 20));
        assertEquals(20f, LineWidth.parse("2em").px(0, 0, 10, 20));
        assertEquals(40f, LineWidth.parse("2rem").px(0, 0, 10, 20));
        // 以前の写しの表が 0 にした単位と式
        assertEquals(4f, LineWidth.parse("1vw").px(400, 300, 16, 16), EPS, "ビューポートの単位");
        assertEquals(4f, LineWidth.parse("3pt").px(0, 0, 16, 16), EPS, "絶対の長さ（3pt = 4px）");
        assertEquals(3f, LineWidth.parse("calc(1px + 2px)").px(0, 0, 16, 16), EPS, "数式");
        // 負・読めない値
        assertEquals(0f, LineWidth.parse("-3px").px(0, 0, 16, 16));
        assertNull(LineWidth.parse("abc"));
        assertNull(LineWidth.parse(null));
        assertEquals("2em", LineWidth.parse(" 2em ").cssText(), "算出値の書き方は宣言のまま");
        assertEquals(LineWidth.parse("1px"), LineWidth.parse(" 1px"), "差分は書き方で比べる");
    }

    @Test
    void transformOriginReadsKeywordsPercentagesAndLengths() {
        assertArrayEquals(new float[]{0.5f, 0f}, TransformOrigin.parse("top").fractions(100, 50, 0, 0, 16, 16), EPS);
        assertArrayEquals(new float[]{0f, 0.5f}, TransformOrigin.parse("left").fractions(100, 50, 0, 0, 16, 16), EPS);
        assertArrayEquals(new float[]{0f, 1f}, TransformOrigin.parse("bottom left").fractions(100, 50, 0, 0, 16, 16), EPS);
        assertArrayEquals(new float[]{1f, 0.5f}, TransformOrigin.parse("center right").fractions(100, 50, 0, 0, 16, 16), EPS);
        assertArrayEquals(new float[]{0.2f, 0.5f}, TransformOrigin.parse("20px 25px 4px").fractions(100, 50, 0, 0, 16, 16), EPS,
                "z は読まない");
        assertArrayEquals(new float[]{0.32f, 0.64f}, TransformOrigin.parse("2em 2rem").fractions(100, 50, 0, 0, 16, 16), EPS);
        // 以前の写しの表は中心にした
        assertArrayEquals(new float[]{0.8f, 0f}, TransformOrigin.parse("calc(100% - 20px) 0").fractions(100, 50, 0, 0, 16, 16), EPS,
                "割合を含む式");
        assertArrayEquals(new float[]{0.4f, 0.96f}, TransformOrigin.parse("10vw 0.5in").fractions(100, 50, 400, 300, 16, 16), EPS,
                "ビューポートの単位と絶対の長さ");
        assertArrayEquals(new float[]{0f, 0f}, TransformOrigin.parse("10px 10px").fractions(0, 0, 0, 0, 16, 16), EPS, "寸法 0 の長さは 0");
        assertArrayEquals(new float[]{0.5f, 0.5f}, TransformOrigin.parse("wat").fractions(100, 50, 0, 0, 16, 16), EPS, "読めない語は中心");
        assertEquals("left top", TransformOrigin.parse("left top").cssText());
    }

    @Test
    void borderSpacingSplitsOnlyOnTopLevelWhitespace() {
        BorderSpacing one = BorderSpacing.parse("3px");
        assertEquals(3f, one.horizontalPx(0, 0, 16, 16));
        assertEquals(3f, one.verticalPx(0, 0, 16, 16));
        BorderSpacing calc = BorderSpacing.parse("calc(2px + 3px) 4px");
        assertEquals(5f, calc.horizontalPx(0, 0, 16, 16), EPS, "式の中の空白で切らない");
        assertEquals(4f, calc.verticalPx(0, 0, 16, 16), EPS);
        assertEquals(10f, BorderSpacing.parse("1vw 2vh").verticalPx(1000, 500, 16, 16), EPS);
        assertNull(BorderSpacing.parse("1px 2px 3px"));
        assertNull(BorderSpacing.parse("red"));
    }

    @Test
    void tabSizeIsANumberOfSpacesOrALength() {
        assertEquals(40f, TabSize.parse("4").px(10, 0, 0, 16, 16), EPS);
        assertEquals(50f, TabSize.parse("50px").px(10, 0, 0, 16, 16), EPS);
        assertEquals(40f, TabSize.parse("calc(2 * 2)").px(10, 0, 0, 16, 16), EPS, "数を返す式は空白の幅の倍数");
        assertEquals(30f, TabSize.parse("calc(10px * 3)").px(10, 0, 0, 16, 16), EPS);
        assertEquals(20f, TabSize.parse("5vw").px(10, 400, 300, 16, 16), EPS);
        assertNull(TabSize.parse("-1"));
        assertNull(TabSize.parse("auto"));
    }

    @Test
    void textWrapReadsBothComponents() {
        TextWrap balance = TextWrap.parse("wrap balance");
        assertTrue(balance.balanced());
        assertFalse(balance.nowrap());
        TextWrap nowrap = TextWrap.parse("NOWRAP");
        assertTrue(nowrap.nowrap());
        assertEquals(PropertyKeywords.TextWrapStyle.AUTO, nowrap.style());
        assertTrue(TextWrap.parse("balance").balanced());
        assertEquals(PropertyKeywords.TextWrapStyle.PRETTY, TextWrap.parse("pretty nowrap").style());
        assertNull(TextWrap.parse("wrap nowrap"));
        assertNull(TextWrap.parse("balance pretty"));
        assertNull(TextWrap.parse("sideways"));
        assertNotEquals(TextWrap.parse("balance"), TextWrap.parse("pretty"));
    }

    /** 数と単位の境と、詰めた長さの単位の名前は {@code CssUnits} の 1 か所で決める（{@code CssLength} の写しの表を消した）。 */
    @Test
    void unitNamesComeFromTheUnitTable() {
        assertEquals(CssUnits.Unit.PX, CssUnits.unitOf("12.5px"));
        assertEquals(CssUnits.Unit.MS, CssUnits.unitOf("-3e2ms"));
        assertEquals(CssUnits.Unit.VMIN, CssUnits.unitOf("1VMIN"));
        assertNull(CssUnits.unitOf("12"));
        assertNull(CssUnits.unitOf("12%"));
        assertNull(CssUnits.unitOf("12furlong"));
        assertEquals(4, CssUnits.unitStart("12.5px"));
        assertEquals(3, CssUnits.unitStart("1e3"));
        for (int code = PackedCssValue.U_PX; code <= PackedCssValue.U_VMAX; code++) {
            String unit = PackedCssValue.unitText(code);
            if (code == PackedCssValue.U_PERCENT) {
                assertEquals("%", unit);
                continue;
            }
            assertEquals(code, PackedCssValue.unitCode(CssUnits.of(unit)), unit);
            long packed = CssLength.parse("2" + unit, new CssExprs.Builder());
            assertEquals(code, PackedCssValue.unit(packed), "2" + unit + " は詰めた長さ");
            assertEquals("2" + unit, CssLength.toCssString(packed, null));
        }
        assertEquals(PackedCssValue.U_NONE, PackedCssValue.unitCode(CssUnits.Unit.CM), "詰めて持たない単位は式の側");
    }
}
