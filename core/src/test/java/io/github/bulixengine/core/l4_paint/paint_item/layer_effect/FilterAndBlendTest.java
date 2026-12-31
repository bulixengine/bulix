package io.github.bulixengine.core.l4_paint.paint_item.layer_effect;

import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.FilterList;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code filter} の解析と色の行列、{@code mix-blend-mode} の式（Filter Effects 1 / Compositing 1 の定義と、
 * ブラウザが返す既知の値）。シェーダーと参照描画はこの式と同じものを使う。
 */
public class FilterAndBlendTest {

    private static final int COLOR = 0xFF112233;

    @Test
    public void parsesEveryFunction() {
        List<FilterOp> ops = FilterOp.resolve(FilterList.parse("blur(4px) opacity(50%) drop-shadow(2px 3px 4px red)"), COLOR);
        assertEquals(3, ops.size());
        assertEquals(FilterOp.Kind.BLUR, ops.get(0).kind());
        assertEquals(4f, ops.get(0).amount(), 0.001f);
        assertEquals(FilterOp.Kind.OPACITY, ops.get(1).kind());
        assertEquals(0.5f, ops.get(1).amount(), 0.001f);
        FilterOp shadow = ops.get(2);
        assertEquals(FilterOp.Kind.DROP_SHADOW, shadow.kind());
        assertEquals(2f, shadow.dx(), 0.001f);
        assertEquals(3f, shadow.dy(), 0.001f);
        assertEquals(4f, shadow.amount(), 0.001f);
        assertEquals(0xFFFF0000, shadow.color());
    }

    @Test
    public void dropShadowColorMayComeFirstAndDefaultsToCurrentColor() {
        FilterOp first = FilterOp.resolve(FilterList.parse("drop-shadow(red 1px 2px)"), COLOR).getFirst();
        assertEquals(0xFFFF0000, first.color());
        assertEquals(1f, first.dx(), 0.001f);
        FilterOp none = FilterOp.resolve(FilterList.parse("drop-shadow(1px 2px)"), COLOR).getFirst();
        assertEquals(0xFF112233, none.color());
        assertEquals(0f, none.amount(), 0.001f);
    }

    @Test
    public void noneAndInvalidValuesGiveNoFilters() {
        assertTrue(FilterOp.resolve(FilterList.parse("none"), COLOR).isEmpty());
        assertTrue(FilterOp.resolve(FilterList.parse(""), COLOR).isEmpty());
        assertTrue(FilterOp.resolve(FilterList.parse(null), COLOR).isEmpty());
        assertTrue(FilterOp.resolve(FilterList.parse("blur(2px) wibble(1)"), COLOR).isEmpty(), "1 つでも読めない関数があれば値全体が無効");
        assertTrue(FilterOp.resolve(FilterList.parse("blur(-1px)"), COLOR).isEmpty());
        assertTrue(FilterOp.resolve(FilterList.parse("brightness(-1)"), COLOR).isEmpty());
        assertTrue(FilterOp.resolve(FilterList.parse("hue-rotate(10)"), COLOR).isEmpty(), "角度の単位は必須（0 だけ省ける）");
        assertTrue(FilterOp.resolve(FilterList.parse("url(#f)"), COLOR).isEmpty());
    }

    @Test
    public void adjacentColorFunctionsFoldIntoOneMatrixInOrder() {
        // 先に brightness(0.5)、次に invert(1): C' = 1 - 0.5 C
        List<FilterOp> ops = FilterOp.resolve(FilterList.parse("brightness(0.5) invert(1)"), COLOR);
        assertEquals(1, ops.size());
        float[] out = applyColor(ops.getFirst().matrix(), new float[]{1f, 0.5f, 0f});
        assertArrayEquals(new float[]{0.5f, 0.75f, 1f}, out, 0.001f);
        // 逆順は C' = 0.5 (1 - C)
        float[] reversed = applyColor(FilterOp.resolve(FilterList.parse("invert(1) brightness(0.5)"), COLOR).getFirst().matrix(), new float[]{1f, 0.5f, 0f});
        assertArrayEquals(new float[]{0f, 0.25f, 0.5f}, reversed, 0.001f);
        // 間に blur があれば畳まない
        assertEquals(3, FilterOp.resolve(FilterList.parse("brightness(2) blur(1px) invert(1)"), COLOR).size());
    }

    @Test
    public void colorMatricesMatchTheSpecification() {
        float[] white = {1f, 1f, 1f};
        float[] red = {1f, 0f, 0f};
        assertArrayEquals(white, applyColor(m("grayscale(1)"), white), 0.001f);
        // 完全なグレースケールの赤は輝度 0.2126
        assertArrayEquals(new float[]{0.2126f, 0.2126f, 0.2126f}, applyColor(m("grayscale(1)"), red), 0.001f);
        // 半分は元の色との平均
        assertArrayEquals(new float[]{0.6063f, 0.1063f, 0.1063f}, applyColor(m("grayscale(0.5)"), red), 0.001f);
        assertArrayEquals(new float[]{0f, 1f, 1f}, applyColor(m("invert(1)"), red), 0.001f);
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f}, applyColor(m("invert(0.5)"), red), 0.001f);
        // sepia(1) の赤
        assertArrayEquals(new float[]{0.393f, 0.349f, 0.272f}, applyColor(m("sepia(1)"), red), 0.001f);
        // brightness と contrast
        assertArrayEquals(new float[]{0.5f, 0.25f, 0f}, applyColor(m("brightness(0.5)"), new float[]{1f, 0.5f, 0f}), 0.001f);
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f}, applyColor(m("contrast(0)"), red), 0.001f);
        assertArrayEquals(new float[]{1f, 0f, 0f}, applyColor(m("contrast(5)"), red), 0.001f);
        // saturate(0) は輝度のグレー、hue-rotate(0) は恒等、hue-rotate(360deg) も恒等
        assertArrayEquals(new float[]{0.213f, 0.213f, 0.213f}, applyColor(m("saturate(0)"), red), 0.001f);
        assertTrue(isIdentity(m("hue-rotate(0deg)")));
        assertTrue(isIdentity(m("hue-rotate(360deg)")));
        // 赤を 120deg 回すと緑寄り
        float[] rotated = applyColor(m("hue-rotate(120deg)"), red);
        assertTrue(rotated[1] > rotated[0] && rotated[1] > rotated[2], "赤を 120° 回しても緑が最大にならない");
    }

    private static float[] m(String filter) {
        return FilterOp.resolve(FilterList.parse(filter), COLOR).getFirst().matrix();
    }

    // ---- 混合 ----

    private static final float[] CB = {0.8f, 0.4f, 0.2f};
    private static final float[] CS = {0.5f, 0.5f, 0.25f};

    @Test
    public void separableBlendModesMatchTheirDefinitions() {
        assertArrayEquals(new float[]{0.4f, 0.2f, 0.05f}, BlendFormula.blend(BlendMode.MULTIPLY, CB, CS), 0.0001f);
        assertArrayEquals(new float[]{0.9f, 0.7f, 0.4f}, BlendFormula.blend(BlendMode.SCREEN, CB, CS), 0.0001f);
        assertArrayEquals(new float[]{0.5f, 0.4f, 0.2f}, BlendFormula.blend(BlendMode.DARKEN, CB, CS), 0.0001f);
        assertArrayEquals(new float[]{0.8f, 0.5f, 0.25f}, BlendFormula.blend(BlendMode.LIGHTEN, CB, CS), 0.0001f);
        assertArrayEquals(new float[]{0.3f, 0.1f, 0.05f}, BlendFormula.blend(BlendMode.DIFFERENCE, CB, CS), 0.0001f);
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.35f}, BlendFormula.blend(BlendMode.EXCLUSION, CB, CS), 0.0001f);
        // overlay は背景が基準の hard-light、背景 0.8 / 前景 0.5: screen(0.5, 2*0.8-1=0.6)... = hardLight(cs, cb)
        assertEquals(hardLight(0.5f, 0.8f), BlendFormula.blend(BlendMode.OVERLAY, CB, CS)[0], 0.0001f);
        assertEquals(hardLight(0.8f, 0.5f), BlendFormula.blend(BlendMode.HARD_LIGHT, CB, CS)[0], 0.0001f);
        // color-dodge: cb / (1 - cs)
        assertEquals(0.8f / 0.5f > 1 ? 1f : 0.8f / 0.5f, BlendFormula.blend(BlendMode.COLOR_DODGE, CB, CS)[0], 0.0001f);
        assertEquals(0.4f / 0.5f, BlendFormula.blend(BlendMode.COLOR_DODGE, CB, CS)[1], 0.0001f);
        // color-burn: 1 - (1 - cb) / cs
        assertEquals(1f - 0.2f / 0.5f, BlendFormula.blend(BlendMode.COLOR_BURN, CB, CS)[0], 0.0001f);
        // soft-light: cs <= 0.5 側
        assertEquals(0.8f - (1f - 1f) * 0.8f * 0.2f, BlendFormula.blend(BlendMode.SOFT_LIGHT, CB, CS)[0], 0.0001f);
        assertEquals(0.2f - (1f - 0.5f) * 0.2f * 0.8f, BlendFormula.blend(BlendMode.SOFT_LIGHT, CB, CS)[2], 0.0001f);
    }

    private static float hardLight(float cb, float cs) {
        return cs <= 0.5f ? cb * 2f * cs : cb + (2f * cs - 1f) - cb * (2f * cs - 1f);
    }

    @Test
    public void nonSeparableModesKeepTheRightComponents() {
        float[] backdrop = {0.2f, 0.5f, 0.8f};
        float[] source = {0.9f, 0.1f, 0.1f};
        // luminosity: 背景の色相・彩度で、前景の輝度
        float[] lumi = BlendFormula.blend(BlendMode.LUMINOSITY, backdrop, source);
        assertEquals(BlendFormula.lum(source), BlendFormula.lum(lumi), 0.001f);
        // color: 前景の色相・彩度で、背景の輝度
        float[] color = BlendFormula.blend(BlendMode.COLOR, backdrop, source);
        assertEquals(BlendFormula.lum(backdrop), BlendFormula.lum(color), 0.001f);
        // hue: 彩度と輝度は背景のまま
        float[] hue = BlendFormula.blend(BlendMode.HUE, backdrop, source);
        assertEquals(BlendFormula.sat(backdrop), BlendFormula.sat(hue), 0.01f);
        assertEquals(BlendFormula.lum(backdrop), BlendFormula.lum(hue), 0.001f);
        // saturation: 輝度は背景のまま
        float[] saturation = BlendFormula.blend(BlendMode.SATURATION, backdrop, source);
        assertEquals(BlendFormula.lum(backdrop), BlendFormula.lum(saturation), 0.001f);
        for (float[] c : List.of(lumi, color, hue, saturation)) {
            for (float v : c) assertTrue(v >= -0.0001f && v <= 1.0001f, "範囲外: " + v);
        }
    }

    @Test
    public void compositeFollowsTheAlphaFormula() {
        // 不透明な背景に不透明な前景（multiply）: そのまま B
        float[] opaque = BlendFormula.composite(BlendMode.MULTIPLY, CB, 1f, CS, 1f);
        assertArrayEquals(new float[]{0.4f, 0.2f, 0.05f, 1f}, opaque, 0.0001f);
        // 前景が透明なら背景のまま
        float[] clear = BlendFormula.composite(BlendMode.MULTIPLY, CB, 1f, CS, 0f);
        assertArrayEquals(new float[]{0.8f, 0.4f, 0.2f, 1f}, clear, 0.0001f);
        // 背景が透明なら混合せず前景（プリマルチプライド）
        float[] onClear = BlendFormula.composite(BlendMode.MULTIPLY, CB, 0f, CS, 0.5f);
        assertArrayEquals(new float[]{0.25f, 0.25f, 0.125f, 0.5f}, onClear, 0.0001f);
        // 半透明の前景: 背景と B の間
        float[] half = BlendFormula.composite(BlendMode.MULTIPLY, CB, 1f, CS, 0.5f);
        assertEquals(0.5f * 0.4f + 0.5f * 0.8f, half[0], 0.0001f);
        assertEquals(1f, half[3], 0.0001f);
        // normal は通常のアルファ合成
        float[] normal = BlendFormula.composite(BlendMode.NORMAL, CB, 1f, CS, 0.25f);
        assertEquals(0.25f * 0.5f + 0.75f * 0.8f, normal[0], 0.0001f);
    }

    @Test
    public void keywordsMapToTheSameNamedBlendMode() {
        // 算出値の列挙から引く（BX-323B ②: 以前は列挙の名前を小文字の文字列にして読み直していた）
        var keywords = io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.MixBlendMode.values();
        for (BlendMode mode : BlendMode.values()) {
            assertEquals(mode, BlendMode.of(io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.MixBlendMode.valueOf(mode.name())));
        }
        assertEquals(BlendMode.values().length + 1, keywords.length, "plus-darker だけが合成の種類に無い");
        assertEquals(BlendMode.NORMAL, BlendMode.of(io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.MixBlendMode.PLUS_DARKER));
        assertEquals(BlendMode.NORMAL, BlendMode.of(null));
        assertFalse(BlendMode.NORMAL.ordinal() != 0, "シェーダーは番号 0 を normal としている");
    }

    /** 色の行列を、アルファで割った（ストレートな）sRGB の色 {@code rgb[3]} に掛ける（0〜1 に切る）。描画器のシェーダーと同じ式で行列を確かめる。 */
    private static float[] applyColor(float[] m, float[] rgb) {
        float[] out = new float[3];
        for (int row = 0; row < 3; row++) {
            float v = m[row * 4] * rgb[0] + m[row * 4 + 1] * rgb[1] + m[row * 4 + 2] * rgb[2] + m[row * 4 + 3];
            out[row] = Math.max(0f, Math.min(1f, v));
        }
        return out;
    }

    private static boolean isIdentity(float[] m) {
        float[] id = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
        for (int i = 0; i < 12; i++) if (Math.abs(m[i] - id[i]) > 1e-6f) return false;
        return true;
    }
}
