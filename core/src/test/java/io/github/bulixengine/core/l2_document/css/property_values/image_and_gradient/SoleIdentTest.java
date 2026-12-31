package io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformOrigin;
import org.junit.jupiter.api.Test;

/**
 * 1 語のキーワードの読み方は {@link CssSyntax#soleIdent} の 1 か所（BX-357 A5。以前は背景の層の位置・大きさ・敷き方・箱、変形の原点、
 * マスクの合成が同じ私有の読み方を 1 つずつ持っていた）。大文字は小文字にし、関数・2 語・空の語・識別子でない字句は語として扱わない。
 * 読み手ごとの既定値（敷き方は {@code repeat}、大きさは {@code auto}、箱は {@code border-box}、合成は {@code add}）は読み手に残る。
 */
class SoleIdentTest {

    private static String ident(String css) {
        return CssSyntax.soleIdent(CssSyntax.trim(CssSyntax.parseComponentValues(css)));
    }

    @Test
    void onlyOneIdentifierIsAKeyword() {
        assertEquals("cover", ident("COVER"));
        assertEquals("content-box", ident(" Content-Box "));
        assertNull(ident("cover contain"), "2 語は語でない");
        assertNull(ident("cover(1)"), "関数は語でない");
        assertNull(ident("10px"), "寸法は語でない");
        assertNull(ident(""), "空は語でない");
        assertNull(CssSyntax.soleToken(CssSyntax.parseComponentValues("a b")), "2 つ以上の値は 1 つの字句でない");
    }

    @Test
    void readersKeepTheirOwnDefaults() {
        assertEquals(LayerRepeats.Style.SPACE, LayerRepeats.at(LayerRepeats.parse("SPACE"), 0).x());
        assertEquals(LayerRepeats.BOTH, LayerRepeats.at(LayerRepeats.parse("space(1)"), 0), "関数の敷き方は既定の repeat");
        assertEquals(new LayerRepeats.Repeat(LayerRepeats.Style.NO_REPEAT, LayerRepeats.Style.ROUND),
                LayerRepeats.at(LayerRepeats.parse("No-Repeat ROUND"), 0));

        assertEquals(LayerSizes.Fit.CONTAIN, LayerSizes.at(LayerSizes.parse("Contain"), 0).fit());
        assertEquals(LayerSizes.Fit.LENGTH, LayerSizes.at(LayerSizes.parse("Cover 10px"), 0).fit(), "2 語目があれば cover は長さの組の auto");
        assertTrue(LayerSizes.at(LayerSizes.parse("cover contain"), 0).auto(), "2 語のキーワードは長さでなく auto");
        LayerSizes skipped = LayerSizes.parse(", COVER");
        assertEquals(LayerSizes.Fit.COVER, LayerSizes.at(skipped, 0).fit(), "空の層は層として数えない");
        assertEquals(LayerSizes.Fit.COVER, LayerSizes.at(skipped, 1).fit(), "残った 1 層を繰り返す");
        assertTrue(LayerSizes.at(LayerSizes.parse(" "), 0).auto(), "空の値は既定の auto の 1 層");

        assertEquals(LayerBoxes.Box.PADDING_BOX, LayerBoxes.at(LayerBoxes.parse("PADDING-BOX"), 0, LayerBoxes.Box.TEXT));
        assertEquals(LayerBoxes.Box.BORDER_BOX, LayerBoxes.at(LayerBoxes.parse("content-box(1)"), 0, LayerBoxes.Box.TEXT),
                "関数の箱は既定の border-box");

        assertEquals(MaskComposites.SUBTRACT, MaskComposites.op(MaskComposites.parse("Subtract"), 0, 2));
        assertEquals(MaskComposites.ADD, MaskComposites.op(MaskComposites.parse("subtract intersect"), 0, 2), "2 語の合成は既定の add");

        assertArrayEquals(new float[]{0.5f, 0f}, TransformOrigin.parse("TOP").fractions(100, 100), 1e-6f,
                "大文字の top も縦の位置");
        assertArrayEquals(new float[]{0f, 1f}, TransformOrigin.parse("Bottom LEFT").fractions(100, 100), 1e-6f);
    }
}
