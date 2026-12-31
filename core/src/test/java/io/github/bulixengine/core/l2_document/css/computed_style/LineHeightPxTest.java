package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import org.junit.jupiter.api.Test;

/** {@code line-height} の算出: 宣言を px か数にし（{@code ValueComputer#computedLineHeight}）、数だけを使う要素の字の大きさに掛ける。 */
class LineHeightPxTest {
    private static float px(String declared, float font) {
        String computed = ValueComputer.computedLineHeight(SpecifiedValue.of(CssPropertyIndex.LINE_HEIGHT, declared), UnitBasis.of(800, 600, font, 16f));
        return ValueComputer.lineHeightPx(StyleReader.lineHeightBits(computed != null ? computed : declared), font); // null は書き換えない値
    }

    @Test
    void everyKindOfDeclarationBecomesPixels() {
        assertEquals(1.5f * 20f, px("1.5", 20f), 1e-4);
        assertEquals(30f, px("30px", 20f), 1e-4);
        assertEquals(30f, px("150%", 20f), 1e-4);
        assertEquals(2f * 16f, px("2rem", 20f), 1e-4);
        assertEquals(24f, px("3vw", 20f), 1e-4, "ビューポートの単位（BX-399A。以前は normal になった）");
        assertEquals(26f, px("calc(1em + 1vh)", 20f), 1e-4, "数式（BX-399A。以前は normal になった）");
        assertEquals(40f, px("calc(1 + 1)", 20f), 1e-4, "数の式は数");
        assertEquals(LengthUnits.normalLineHeight(20f), px("normal", 20f), 1e-4);
        assertEquals(LengthUnits.normalLineHeight(20f), px("bogus value", 20f), 1e-4, "読めない値は normal");
        assertEquals(LengthUnits.normalLineHeight(20f), px("1 2", 20f), 1e-4, "単一の字句でない値は normal");
    }

    @Test
    void numbersFollowTheFontSizeOfTheUsingElement() {
        assertEquals(15f, px("1.5", 10f), 1e-4);
        assertEquals(30f, px("1.5", 20f), 1e-4);
    }
}
