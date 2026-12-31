package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ①: 単位の表は {@link CssUnits}、数式の木は {@link CssMath} の 1 つずつ。再現: 単位の表が 7 か所に写してあり、写しごとに違った
 * （補間が {@code grad} を {@code rad} と読み、メディアクエリが単位の無い長さを px と読み、{@code vi}・{@code vb}・{@code cqi}・{@code cqb} を
 * 書字方向に依らず横・縦と読み、コンテナクエリが縦書きのコンテナの {@code inline-size} を幅と読んだ）。数式の読み手は 4 系統あり、入れ子の
 * 深さに上限が無かった。
 */
class UnitsAndMathTest {

    private static View open(String css, String body) {
        View s = BulixEngine.html("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>")
                .size(400, 300).manualTime().build();
        s.frame(0, true);
        return s;
    }

    private static String computed(View s, String id, String property) {
        return s.window().getComputedStyle(s.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    private static double width(View s, String id) {
        return s.window().getDocument().getElementById(id).getBoundingClientRect().getWidth();
    }

    @Test
    void unitTableKnowsEveryCategoryAndConvertsToTheCanonicalUnit() {
        assertEquals(CssUnits.Category.LENGTH, CssUnits.categoryOf("CQMIN"));
        assertEquals(CssUnits.Category.ANGLE, CssUnits.categoryOf("grad"));
        assertEquals(CssUnits.Category.TIME, CssUnits.categoryOf("ms"));
        assertEquals(CssUnits.Category.FREQUENCY, CssUnits.categoryOf("khz"));
        assertEquals(CssUnits.Category.RESOLUTION, CssUnits.categoryOf("x"));
        assertEquals(CssUnits.Category.FLEX, CssUnits.categoryOf("fr"));
        assertNull(CssUnits.of("furlong"));
        assertEquals(96.0 / 2.54, CssUnits.of("cm").factor, 1e-9);
        assertEquals(90.0, CssUnits.degrees(100, "grad"), 1e-9);
        assertEquals(180.0, CssUnits.degrees(Math.PI, "rad"), 1e-9);
        assertEquals(1.5, CssUnits.seconds(1500, "ms"), 1e-9);
        assertEquals(1.0, CssUnits.dppx(96, "dpi"), 1e-9);
        assertEquals(CssUnits.Axis.HEIGHT, CssUnits.physical(CssUnits.Axis.INLINE, true));
        assertEquals(CssUnits.Axis.WIDTH, CssUnits.physical(CssUnits.Axis.BLOCK, true));
    }

    /** 割合の字句は {@code %} の前の数（BX-323B ②。単位の名前の照合を CssUnits の 1 か所に置く）。数でない・Java だけの字句は NaN。 */
    @Test
    void percentReadsTheNumberBeforeTheSign() {
        assertEquals(50.0, CssUnits.percent("50%"), 1e-9);
        assertEquals(-12.5, CssUnits.percent("-12.5%"), 1e-9);
        assertEquals(0.5, CssUnits.percent(".5%"), 1e-9);
        assertTrue(Double.isNaN(CssUnits.percent("50")));
        assertTrue(Double.isNaN(CssUnits.percent("%")));
        assertTrue(Double.isNaN(CssUnits.percent("1d%")));
        assertTrue(Double.isNaN(CssUnits.percent("Infinity%")));
        assertTrue(Double.isNaN(CssUnits.percent("5px%")));
    }

    @Test
    void oneMathReaderTypesAndEvaluatesEveryFunction() {
        CssMath.Node n = CssMath.parse("calc(1px + 2px * 3)");
        assertNotNull(n);
        LengthResolver.Quantity q = CssMath.evaluate(n, CssMath.Env.PERCENT_AS_IS);
        assertEquals(7.0, q.value(), 1e-9);
        assertEquals(90.0, CssMath.evaluate(CssMath.parse("calc(100grad)"), CssMath.Env.PERCENT_AS_IS).value(), 1e-9);
        assertNull(CssMath.parse("calc(1px + )"), "壊れた式は木にならない");
        assertNull(CssMath.parse("clamp(1px, 2px)"), "引数の数が合わない");
    }

    @Test
    void deeplyNestedMathAndBlocksAreRejectedWithoutBlowingTheStack() {
        StringBuilder sb = new StringBuilder("1px");
        for (int i = 0; i < 5000; i++) sb.insert(0, "calc(").append(')');
        assertNull(CssMath.parse(sb.toString()), "深さの上限を越える式は無効");
        assertFalse(DeclarationCheck.accepts("width", sb.toString()));
        StringBuilder blocks = new StringBuilder();
        for (int i = 0; i < 20000; i++) blocks.append('(');
        // 字句の入れ子にも上限がある（以前は再帰で StackOverflowError）
        StyleSheet sheet = CssParser.parse("a{width:" + blocks + "}b{width:1px}", 400);
        assertNotNull(sheet);
    }

    @Test
    void hueRotateInterpolatesGradiansAsGradians() {
        // 100grad = 90deg。以前は rad と読み 100 rad（約 5730deg）を補間した
        assertEquals("hue-rotate(45deg)", CompoundInterpolator.interpolate("filter", "hue-rotate(0deg)", "hue-rotate(100grad)", 0.5));
    }

    @Test
    void mediaQueriesRejectUnitlessNonZeroLengths() {
        try (View s = open("#a{width:5px}@media (min-width: 100){#a{width:10px}}@media (min-width: 0){#b{width:20px}}",
                "<div id=a></div><div id=b></div>")) {
            assertEquals(5.0, width(s, "a"), 0.01, "単位の無い 100 は長さでない（以前は 100px と読んだ）");
            assertEquals(20.0, width(s, "b"), 0.01, "0 だけは単位を省ける");
        }
    }

    @Test
    void viAndVbFollowTheElementsWritingMode() {
        try (View s = open("", "<div id=h style='width:10vi;height:10vb'></div>"
                + "<div id=v style='writing-mode:vertical-rl;width:10vb;height:10vi'></div>")) {
            assertEquals("40px", computed(s, "h", "width"));
            assertEquals("30px", computed(s, "h", "height"));
            // 縦書きでは vi が縦（300 の 10%）、vb が横（400 の 10%）
            assertEquals("40px", computed(s, "v", "width"));
            assertEquals("30px", computed(s, "v", "height"));
        }
    }

    @Test
    void fontSizeInViUsesTheWritingModeToo() {
        try (View s = open("", "<div id=v style='writing-mode:vertical-rl;font-size:10vi'></div>")) {
            assertEquals("30px", computed(s, "v", "font-size"));
        }
    }

    @Test
    void containerQueriesAndUnitsUseTheContainersInlineAxisInVerticalWritingModes() {
        try (View s = open("#box{writing-mode:vertical-rl;container-type:size;width:100px;height:200px}"
                        + "#c,#d{width:5px;height:5px}@container (inline-size > 150px){#c{width:7px}}@container (width > 150px){#d{width:9px}}"
                        + "#u{writing-mode:horizontal-tb;width:50cqi;height:5px}#w{writing-mode:horizontal-tb;width:50cqw;height:5px}",
                "<div id=box><div id=c></div><div id=d></div><div id=u></div><div id=w></div></div>")) {
            assertEquals(7.0, width(s, "c"), 0.01, "縦書きのコンテナの inline-size は高さ（200px）");
            assertEquals(5.0, width(s, "d"), 0.01, "width は物理の幅（100px。以前は行の長さの 200px を幅と読んだ）");
            assertEquals(100.0, width(s, "u"), 0.01, "cqi はコンテナの行の向きの長さ");
            assertEquals(50.0, width(s, "w"), 0.01, "cqw は物理の幅（以前は行の長さの 200px の 50%）");
        }
    }
}
