package io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.style_derivation.CornerRadii;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * BX-323B ②: 角の半径のロングハンドは宣言を読むときに横と縦の長さの型（{@link CornerRadius}）にし、スタイルを解き直すたびに文字列から
 * % とビューポートの単位を探して字句へ分け直さない（以前はリサイズで毎フレーム全ての角丸の箱が読み直し、プロセスで共有する字句の表の
 * 最大の読み手だった）。
 */
class TypedCornerRadiusTest {

    @Test
    void cornerRadiusReadsBothAxesOnceAndKnowsWhetherItDependsOnTheBox() {
        CornerRadius two = CornerRadius.parse("10px 32px");
        assertTrue(two.fixed(), "px は箱の寸法に依らない");
        assertEquals(10f, two.x(500), 0.001f);
        assertEquals(32f, two.y(500), 0.001f);
        CornerRadius one = CornerRadius.parse("20px");
        assertEquals(20f, one.y(500), 0.001f, "1 語の角は横と縦が同じ");
        assertFalse(CornerRadius.parse("50%").fixed());
        assertFalse(CornerRadius.parse("calc(10% + 2px)").fixed(), "式の中の % も箱に依る");
        assertTrue(CornerRadius.parse("calc(1px + 2px)").fixed());
        assertEquals(CornerRadius.parse("4px"), CornerRadius.parse("4px"));
        assertEquals("4px 8px", CornerRadius.parse("4px 8px").cssText());
    }

    @Test
    void stylesResolveTypedCornersAgainstTheBox() {
        ComputedStyle style = resolve("border-top-left-radius", "calc(50% + 5px) 20px");
        assertNull(CornerRadii.unscaled(style), "% を含む角は箱の寸法で解く");
        float[] xy = CornerRadii.shared(style, 100, 60);
        assertEquals(55f, xy[0], 0.01f, "横の % は箱の幅");
        assertEquals(20f, xy[4], 0.01f);
        assertEquals(0f, xy[1], 0.01f);
    }

    @Test
    void fixedCornersShareOneUnscaledArrayAndScaleTogether() {
        ComputedStyle style = resolve("border-radius", "8px 1em / 4px");
        float[] unscaled = CornerRadii.unscaled(style);
        assertNotNull(unscaled);
        assertArrayEquals(new float[]{8, 16, 8, 16, 4, 4, 4, 4}, unscaled, 0.01f, "em は算出の段で字の大きさの px");
        assertSame(unscaled, CornerRadii.shared(style, 100, 100), "収まる箱では縮めない実体を共有する");
        float[] small = CornerRadii.shared(style, 12, 100);
        assertEquals(12f / 24f * 8f, small[0], 0.01f, "隣り合う角の和が辺を越えたら全部に同じ倍率");
        assertEquals(12f / 24f * 4f, small[4], 0.01f);
    }

    private static ComputedStyle resolve(String... keyValues) {
        Map<String, String> raw = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) raw.put(keyValues[i], keyValues[i + 1]);
        return StyleResolver.finalizeComputedStyle(raw, null, null);
    }
}
