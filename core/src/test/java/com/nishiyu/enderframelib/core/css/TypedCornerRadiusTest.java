package com.nishiyu.enderframelib.core.css;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M9-3B ②: 角の半径のロングハンドは宣言を読むときに横と縦の長さの型（{@link CornerRadius}）にし、スタイルを解き直すたびに文字列から
 * % とビューポートの単位を探して字句へ分け直さない（以前はリサイズで毎フレーム全ての角丸の箱が読み直し、プロセスで共有する字句の表の
 * 最大の読み手だった）。
 */
class TypedCornerRadiusTest {

    @Test
    void cornerRadiusReadsBothAxesOnceAndKnowsWhetherItDependsOnTheBox() {
        CornerRadius two = CornerRadius.parse("10px 2em");
        assertTrue(two.fixed(), "px と em は箱の寸法に依らない");
        assertEquals(10f, two.x(500, 800, 600, 16, 20), 0.001f);
        assertEquals(32f, two.y(500, 800, 600, 16, 20), 0.001f);
        CornerRadius one = CornerRadius.parse("1rem");
        assertEquals(20f, one.y(500, 800, 600, 16, 20), 0.001f, "1 語の角は横と縦が同じ");
        assertFalse(CornerRadius.parse("50%").fixed());
        assertFalse(CornerRadius.parse("5vw").fixed());
        assertFalse(CornerRadius.parse("calc(10% + 2px)").fixed(), "式の中の % も箱に依る");
        assertTrue(CornerRadius.parse("calc(1px + 2px)").fixed());
        assertEquals(CornerRadius.parse("4px"), CornerRadius.parse("4px"));
        assertEquals("4px 8px", CornerRadius.parse("4px 8px").cssText());
    }

    @Test
    void stylesResolveTypedCornersAgainstTheBoxAndViewport() {
        ComputedStyle style = resolve("border-top-left-radius", "calc(50% + 5px) 10vh");
        assertNull(LengthResolver.unscaledCornerRadii(style), "% を含む角は箱の寸法で解く");
        float[] xy = LengthResolver.cornerRadiiXY(style, 100, 60, 320, 200);
        assertEquals(55f, xy[0], 0.01f, "横の % は箱の幅");
        assertEquals(20f, xy[4], 0.01f, "vh はビューポートの高さ");
        assertEquals(0f, xy[1], 0.01f);
    }

    @Test
    void fixedCornersShareOneUnscaledArrayAndScaleTogether() {
        ComputedStyle style = resolve("border-radius", "8px 1em / 4px");
        float[] unscaled = LengthResolver.unscaledCornerRadii(style);
        assertNotNull(unscaled);
        assertArrayEquals(new float[]{8, 16, 8, 16, 4, 4, 4, 4}, unscaled, 0.01f, "em は算出の段で字の大きさの px");
        assertSame(unscaled, LengthResolver.cornerRadiiXYShared(style, 100, 100, 320, 200), "収まる箱では縮めない実体を共有する");
        float[] small = LengthResolver.cornerRadiiXY(style, 12, 100, 320, 200);
        assertEquals(12f / 24f * 8f, small[0], 0.01f, "隣り合う角の和が辺を越えたら全部に同じ倍率");
        assertEquals(12f / 24f * 4f, small[4], 0.01f);
    }

    private static ComputedStyle resolve(String... keyValues) {
        Map<String, String> raw = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) raw.put(keyValues[i], keyValues[i + 1]);
        return StyleResolver.finalizeComputedStyle(raw, null, null);
    }
}
