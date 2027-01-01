package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import org.junit.jupiter.api.Test;

/** {@link CssLength} の px 解決（CSS Values 4 の単位と数式）と、キーワード・式の分類。 */
class CssLengthTest {
    private static final float PCT = 240f;
    private static final UnitBasis UNITS = UnitBasis.of(800f, 600f, 18f, 16f);

    @Test
    void resolvesUnitsAndMathToPixels() {
        // % は基準 240、em は 18、rem は 16、ビューポートは 800×600。ch・ex は書体の寸法が無いので 0.5em（CSS Values 4 §6.1.1）
        Object[][] cases = {
                {"0", 0f}, {"12px", 12f}, {"-3.5px", -3.5f}, {"  7px  ", 7f}, {"50%", 120f}, {"2em", 36f}, {"1.5rem", 24f},
                {"10vw", 80f}, {"20vh", 120f}, {"5vmin", 30f}, {"5vmax", 40f}, {"3ch", 27f}, {"1ex", 9f},
                {"1in", 96f}, {"2cm", 2 * 96f / 2.54f}, {"12pt", 16f},
                {"calc(100% - 20px)", 220f}, {"calc(2em + 10px)", 46f}, {"min(50%, 100px)", 100f}, {"clamp(10px, 5vw, 200px)", 40f},
                // 長さでない語・読めない値は 0（使い手はキーワードを isAuto などで先に見分ける）
                {"auto", 0f}, {"AUTO", 0f}, {"none", 0f}, {"normal", 0f}, {"min-content", 0f}, {"max-content", 0f},
                {"fit-content", 0f}, {"garbage", 0f}, {"", 0f},
        };
        for (Object[] c : cases) {
            String s = (String) c[0];
            CssExprs.Builder b = new CssExprs.Builder();
            long v = CssLength.parse(LengthUnits.computed(s, UNITS), b); // px・%・式のほかは、算出の段で px になっている
            assertEquals((float) c[1], CssLength.resolve(v, b.build(), PCT), 1e-4f, "'" + s + "'");
        }
    }

    @Test
    void classifiesKeywordsLengthsAndExpressions() {
        CssExprs.Builder b = new CssExprs.Builder();
        assertTrue(CssLength.isAuto(CssLength.parse("auto", b)));
        assertTrue(CssLength.isAuto(CssLength.parse(" AUTO ", b)));
        assertTrue(CssLength.isKeyword(CssLength.parse("none", b), CssLength.KW_NONE));
        assertTrue(CssLength.isKeyword(CssLength.parse("min-content", b), CssLength.KW_MIN_CONTENT));
        assertTrue(CssLength.isKeyword(CssLength.parse("garbage", b), CssLength.KW_OTHER));
        assertTrue(CssLength.isPercent(CssLength.parse("50%", b)));
        long px = CssLength.parse("12px", b);
        assertEquals(12f, CssLength.pixels(px));
        assertEquals(px, CssLength.px(12f));
        assertFalse(CssLength.isAuto(px));
        assertTrue(CssLength.isCalc(CssLength.parse("calc(1px + 2px)", b)));
        assertEquals(1, b.build().size());
    }

    @Test
    void exprTablesCompareByValueAndEmptyIsShared() {
        CssExprs.Builder none = new CssExprs.Builder();
        CssLength.parse("10px", none);
        assertSame(CssExprs.EMPTY, none.build());

        CssExprs.Builder a = new CssExprs.Builder(), c = new CssExprs.Builder(), d = new CssExprs.Builder();
        CssLength.parse("calc(1px + 2px)", a);
        CssLength.parse("calc(1px + 2px)", c);
        CssLength.parse("calc(1px + 3px)", d);
        assertEquals(a.build(), c.build());
        assertEquals(a.build().hashCode(), c.build().hashCode());
        assertNotEquals(a.build(), d.build());
        assertNotEquals(a.build(), CssExprs.EMPTY);
    }

    @Test
    void stylesHoldNoCompiledLengthTablesAndKernelStyleStaysPure() throws Exception {
        // 数式の評価器は LengthResolver だけ（消した CalcProgram の番人は RemovedTypesGuardTest#removedTypesStayGone）
        java.nio.file.Path main = java.nio.file.Path.of("core/src/main/java/io/github/bulixengine/core");
        assertFalse(java.nio.file.Files.readString(RatchetSupport.source("StyleFacts")).contains("CompiledLength[]"));
        assertFalse(java.nio.file.Files.readString(RatchetSupport.source("ComputedStyle")).contains("CompiledLength[]"));
        assertFalse(java.nio.file.Files.readString(RatchetSupport.source("PackedCssValue")).contains("core.l2_document.css"),
                "kernel.style は css を知らない（パッケージ循環を作らない）");
    }
}
