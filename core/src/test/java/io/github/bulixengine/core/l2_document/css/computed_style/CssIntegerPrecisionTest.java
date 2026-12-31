package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.animation.ValueInterpolator;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * CSS の整数（{@code <integer>}）の精度（BX-313A・決定 DE。計画書 §1.1 の 重さ「高」の不具合）。以前は生成器が {@code INTEGER} を {@code NUMBER} にまとめ、
 * {@code z-index}・{@code order}・{@code column-count}・{@code orphans}・{@code widows} を {@code float} で持っていた。2^24 を超えると隣の整数が
 * 同じ値になり、後に書いた {@code z-index: N} の箱が {@code N+1} の箱の上に描かれた（16,777,216 と 2,147,483,000 で赤）。{@code auto} は
 * int の範囲の外の印（{@link Style#NO_INTEGER}）で持ち、有効な整数を予約しない。
 */
class CssIntegerPrecisionTest {

    private static Style style(String prop, String value) {
        return ComputedStyle.of(Map.of(prop, value), 16f, 16f).typed();
    }

    @Test
    void integersAroundTheFloatLimitAndTheIntRangeAreExact() {
        for (int v : new int[] {16_777_217, 16_777_216, 2_147_483_000, 2_147_483_001, 2_147_483_646, Integer.MAX_VALUE,
                Integer.MIN_VALUE, -16_777_217, 0}) {
            Style st = style("z-index", Integer.toString(v));
            assertEquals(v, st.visual.zIndex, "z-index " + v);
            assertEquals(Integer.toString(v), StyleProperties.getCssom(st, "z-index"), "z-index の算出値の直列化 " + v);
            assertEquals(v, style("order", Integer.toString(v)).flexGrid.order, "order " + v);
        }
        assertEquals(16_777_217L, style("column-count", "16777217").rare.columnCount);
        assertEquals(16_777_217L, style("orphans", "16777217").inherited.orphans);
        assertEquals(16_777_217L, style("widows", "16777217").inherited.widows);
    }

    @Test
    void autoIsItsOwnStateAndDoesNotReserveAnInteger() {
        Style auto = style("z-index", "auto");
        assertEquals(Style.NO_INTEGER, auto.visual.zIndex);
        assertTrue(!Style.hasInteger(auto.visual.zIndex) && !auto.facts.zIndexSet);
        for (int v : new int[] {Integer.MIN_VALUE, Integer.MAX_VALUE, 0, -1}) {
            Style st = style("z-index", Integer.toString(v));
            assertTrue(Style.hasInteger(st.visual.zIndex) && st.facts.zIndexSet, "整数 " + v + " は auto と区別する");
            assertNotEquals(auto, st);
        }
        assertEquals(Style.NO_INTEGER, style("column-count", "auto").rare.columnCount);
        assertEquals(7, Style.integer(Style.NO_INTEGER, 7));
        assertEquals(Integer.MIN_VALUE, Style.integer(Integer.MIN_VALUE, 7));
    }

    /** 数式は解いて最も近い整数へ（半分は正の無限大の向き。CSS Values 4 §10.9）、int の範囲の外は端へ丸める。 */
    @Test
    void calcRoundsToTheNearestIntegerAndClampsToTheIntRange() {
        assertEquals(16_777_217, style("z-index", "calc(16777216 + 1)").visual.zIndex);
        assertEquals(2_147_483_647, style("z-index", "calc(2147483646 + 1)").visual.zIndex);
        assertEquals(3, style("z-index", "calc(2.5)").visual.zIndex);
        assertEquals(-2, style("z-index", "calc(-2.5)").visual.zIndex);
        assertEquals(Integer.MAX_VALUE, style("z-index", "calc(2147483647 * 4)").visual.zIndex);
        assertEquals(Integer.MIN_VALUE, style("z-index", "calc(-2147483647 * 4)").visual.zIndex);
        assertEquals(Integer.MAX_VALUE, style("z-index", "99999999999").visual.zIndex);
        assertEquals(1, style("column-count", "calc(0.2)").rare.columnCount, "文法の範囲 [1, ∞] へ丸める");
    }

    /** 隣の整数の値は比較・差分で別の値になる（以前は float で同じ値になり、変化が下流へ届かなかった）。 */
    @Test
    void adjacentIntegersCompareAndDiffAsDifferent() {
        Style a = style("z-index", "2147483646"), b = style("z-index", "2147483647");
        assertNotEquals(a.visual, b.visual);
        List<String> changed = new ArrayList<>();
        StyleDiff.diff(a, b, (name, paintOnly, inherited) -> changed.add(name));
        assertEquals(List.of("z-index"), changed);
        assertNotEquals(style("order", "16777216").flexGrid, style("order", "16777217").flexGrid);
    }

    /** 補間の端点と途中の値は整数のまま（半分は正の無限大の向きへ丸める）。 */
    @Test
    void interpolationKeepsTheEndpointsExact() {
        assertEquals("2147483000", ValueInterpolator.interpolate("z-index", "2147483000", "2147483647", 0));
        assertEquals("2147483647", ValueInterpolator.interpolate("z-index", "2147483000", "2147483647", 1));
        assertEquals("2147483324", ValueInterpolator.interpolate("z-index", "2147483000", "2147483647", 0.5));
        assertEquals("16777217", ValueInterpolator.interpolate("order", "16777216", "16777218", 0.5));
    }

    /** 先に青い {@code absolute} を z-index = N+1、後に赤を N で置くと、N によらず青が前面（§1.1 の 重さ「高」の不具合）。 */
    @Test
    void theHigherZIndexPaintsAboveForEveryN() {
        for (long n : new long[] {10, 16_777_216L, 2_147_483_000L, 2_147_483_646L}) {
            String html = "<style>html,body{margin:0}div{position:absolute;left:0;top:0;width:40px;height:40px}</style>"
                    + "<div style='background:#00f;z-index:" + (n + 1) + "'></div><div style='background:#f00;z-index:" + n + "'></div>";
            assertEquals(0xFF0000FF, centerOf(html), "N = " + n);
        }
    }

    /** flex の {@code order} も 2^24 を超えて正しく並ぶ（後に書いた order の小さい青が左）。 */
    @Test
    void flexOrderAboveTheFloatLimitSortsExactly() {
        String html = "<style>html,body{margin:0}#r{display:flex}#r>div{width:20px;height:40px}</style><div id=r>"
                + "<div style='background:#f00;order:16777217'></div><div style='background:#00f;order:16777216'></div></div>";
        assertEquals(0xFF0000FF, pixelOf(html, 5, 20), "左は order の小さい青");
        assertEquals(0xFFFF0000, pixelOf(html, 25, 20), "右は赤");
    }

    private static int centerOf(String html) {
        return pixelOf(html, 20, 20);
    }

    private static int pixelOf(String html, int x, int y) {
        int w = 80, h = 60;
        StandaloneHost view = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
            view.frame(1000, cpu, true);
            return cpu.pixmap().pixels()[y * w + x];
        } finally {
            view.close();
        }
    }
}
