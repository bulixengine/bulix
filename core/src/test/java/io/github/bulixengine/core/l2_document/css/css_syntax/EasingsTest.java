package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code <easing-function>} の読み取り（BX-323B）: 受け取る形と算出値の書き方（WPT {@code css-easing/*-syntax*} の例）、{@code steps()}・
 * {@code linear()} の出力（CSS Easing 2 §2.2・§2.3。WPT {@code css-easing/*-output} の例）。
 */
class EasingsTest {
    private static String computed(String text) {
        assertTrue(DeclarationCheck.accepts("animation-timing-function", ParsedValue.parse(text)), text + " を受け取る");
        return Easings.of(text).text();
    }

    @Test
    void computedTextIsCanonical() {
        String[][] cases = {
                {"linear", "linear"}, {"EASE", "ease"}, {"ease-in-out", "ease-in-out"},
                {"cubic-bezier(0.1, 0.2, 0.8, 0.9)", "cubic-bezier(0.1, 0.2, 0.8, 0.9)"}, {"cubic-bezier(0, -2, 1, 3)", "cubic-bezier(0, -2, 1, 3)"},
                {"cubic-bezier(calc(-2), calc(0.7 / 2), calc(1.5), calc(0))", "cubic-bezier(0, 0.35, 1, 0)"},
                {"steps(4, start)", "steps(4, start)"}, {"steps( 2, end )", "steps(2)"}, {"steps(2, jump-start)", "steps(2, start)"},
                {"steps(2, jump-end)", "steps(2)"}, {"steps(2, jump-both)", "steps(2, jump-both)"}, {"steps(2, jump-none)", "steps(2, jump-none)"},
                {"steps(calc(-10), start)", "steps(1, start)"}, {"steps(calc(5 / 2), start)", "steps(3, start)"},
                {"steps(calc(1), jump-none)", "steps(2, jump-none)"}, {"step-start", "steps(1, start)"}, {"step-end", "steps(1)"},
                {"steps(calc(2 + sign(100em - 1px)), end)", "steps(3)"},
                {"linear(0, 1)", "linear(0 0%, 1 100%)"}, {"linear(-10, -5, 0, 5, 10)", "linear(-10 0%, -5 25%, 0 50%, 5 75%, 10 100%)"},
                {"linear(-10 -10%, -5 -5%, 0, 5, 10)", "linear(-10 -10%, -5 -5%, 0 30%, 5 65%, 10 100%)"},
                {"linear(0 calc(50% - 50%), 0 calc(50% + 50%))", "linear(0 0%, 0 100%)"},
                {"linear(0 0% 50%, 1 50% 100%)", "linear(0 0%, 0 50%, 1 50%, 1 100%)"},
                {"linear(0% 50% 0, 50% 100% 1)", "linear(0 0%, 0 50%, 1 50%, 1 100%)"},
                {"linear(0, 0 40%, 1, 0.5, 1)", "linear(0 0%, 0 40%, 1 60%, 0.5 80%, 1 100%)"},
                {"linear(0, 0.5 25% 75%, 1 100% 100%)", "linear(0 0%, 0.5 25%, 0.5 75%, 1 100%, 1 100%)"},
        };
        for (String[] c : cases) assertEquals(c[1], computed(c[0]), c[0]);
    }

    @Test
    void invalidValuesAreRejected() {
        for (String v : new String[]{"auto", "ease-in ease-out", "cubic-bezier(1, 2, 3)", "cubic-bezier(1, 2, 3, infinite)", "cubic-bezier(1, 2, 3, 4, 5)",
                "cubic-bezier(-0.1, 0.1, 0.5, 0.9)", "cubic-bezier(0.5, 0.1, 1.1, 0.9)", "steps(1, jump-none)", "steps(-100, jump-none)",
                "steps(0, start)", "steps(1.5)", "steps(2, middle)", "linear()", "linear(0)", "linear(100%)", "linear(0% 1 50%)", "linear(0 0% 100%)",
                "linear(0% 100% 0)", "linear(0 calc(50px - 50%), 0 calc(50em + 50em))"}) {
            assertFalse(DeclarationCheck.accepts("animation-timing-function", ParsedValue.parse(v)), v);
        }
    }

    @Test
    void stepsAndLinearOutput() {
        assertOutput("steps(2, start)", "0:.5 .49:.5 .5:1 1:1");
        assertOutput("steps(2, end)", "0:0 .49:0 .5:.5 .99:.5 1:1");
        assertOutput("steps(2, jump-both)", "0:.33333 .49:.33333 .5:.66667 1:1");
        assertOutput("steps(3, jump-none)", "0:0 .32:0 .34:.5 .66:.5 .67:1 1:1");
        assertOutput("steps(1, start)", "0:1 1:1");
        for (int i = 0; i <= 10; i++) assertEquals(i / 10f, Easings.of("steps(10)").apply((i * 100f / 1000f)), 1e-6f, "段の境目ちょうどは次の段");
        assertOutput("linear(0, 0.5 25% 75%, 1)", "0:0 .125:.25 .25:.5 .5:.5 .75:.5 .875:.75 1:1");
        assertOutput("linear(0, 1.3, 1, 0.92, 1)", "0:0 .25:1.3 .5:1 .625:.96 .75:.92 1:1");
        assertOutput("linear(0, 0 50%, 1 50%, 1)", "0:0 .49:0 .5:1 1:1");
        assertOutput("linear(0 20%, 1 80%)", "0:-.33333 .2:0 .5:.5 .8:1 1:1.33333");
        assertOutput("linear(0, 0.5)", "0:0 .5:.25 1:.5");
        assertOutput("linear(1, 0 0% 100%)", "0:0 1:0");
    }

    private static void assertOutput(String easing, String expected) {
        EasingFunction e = Easings.of(easing);
        for (String p : expected.split(" ")) {
            String[] kv = p.split(":");
            assertEquals(Float.parseFloat(kv[1]), e.apply(Float.parseFloat(kv[0])), 1e-4f, easing + " の " + kv[0]);
        }
    }
}
