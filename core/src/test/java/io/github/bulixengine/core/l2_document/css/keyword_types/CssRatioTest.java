package io.github.bulixengine.core.l2_document.css.keyword_types;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** {@code aspect-ratio} の型付きの算出値（{@link CssRatio}。BX-317B）。期待値は WPT の css-sizing/aspect-ratio/parsing と同じ。 */
class CssRatioTest {

    @Test
    void computedValuesFollowTheSerializationOfRatio() {
        String[][] cases = {
            {"auto", "auto"}, {"1", "1 / 1"}, {"1.3", "1.3 / 1"}, {"16/9", "16 / 9"}, {"16.3 / 9.5", "16.3 / 9.5"},
            {"0 / 9", "0 / 9"}, {"16 / 0", "16 / 0"}, {"auto 1", "auto 1 / 1"}, {"0 auto", "auto 0 / 1"}, {"16 /9", "16 / 9"},
        };
        for (String[] c : cases) assertEquals(c[1], CssRatio.parse(c[0]).cssText(), c[0]);
        assertEquals(16f / 9f, CssRatio.parse("auto 16 / 9").value(), 1e-6);
        assertTrue(Float.isNaN(CssRatio.parse("16 / 0").value()), "退化した比は比を持たない");
        assertTrue(Float.isNaN(CssRatio.AUTO.value()));
        assertNull(CssRatio.parse("-1 / 2"));
        assertNull(CssRatio.parse("a / b"));
    }

    @Test
    void layoutUsesTheTypedRatio() {
        String page = "<div id=r style=\"width: 160px; aspect-ratio: 16 / 9\"></div>";
        try (View s = BulixEngine.html(page).size(300, 200).build()) {
            s.frame(0, true);
            assertEquals(90.0, s.window().getDocument().getElementById("r").getBoundingClientRect().getHeight(), 0.01);
            assertEquals("16 / 9", s.window().getComputedStyle(s.window().getDocument().getElementById("r")).getPropertyValue("aspect-ratio"));
        }
    }
}
