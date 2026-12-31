package io.github.bulixengine.core.l2_document.css.keyword_types;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code display} の型付きの算出値（{@link CssDisplay}。BX-317B）: 複数語の構文を読み、算出値は短い書き方で書き、箱の種類は字句の
 * 1 語ではなく外側・内側の表示型から決まる。
 */
class CssDisplayTest {

    @Test
    void multiKeywordValuesSerializeInTheShortestForm() {
        String[][] cases = {
            {"block flow", "block"}, {"flow", "block"}, {"grid block", "grid"}, {"grid inline", "inline-grid"},
            {"inline flow-root", "inline-block"}, {"block list-item flow", "list-item"}, {"flow-root list-item block", "flow-root list-item"},
            {"inline list-item flow-root", "inline flow-root list-item"}, {"flow-root run-in", "run-in flow-root"},
            {"list-item run-in", "run-in list-item"}, {"ruby inline", "ruby"}, {"block ruby", "block ruby"},
            {"TABLE-HEADER-GROUP", "table-header-group"}, {"none", "none"}, {"contents", "contents"}, {"-webkit-box", "-webkit-box"},
        };
        for (String[] c : cases) {
            CssDisplay d = CssDisplay.parse(c[0]);
            assertNotNull(d, c[0]);
            assertEquals(c[1], d.cssText(), c[0]);
            assertEquals(d, CssDisplay.parse(d.cssText()), c[0] + " の書き出しを読み直すと同じ値");
        }
        for (String bad : new String[]{"bogus", "block inline", "list-item flex", "flow flow", "list-item list-item"}) {
            assertNull(CssDisplay.parse(bad), bad);
        }
    }

    @Test
    void computedStyleWritesTheShortestFormAndLayoutReadsBothKeywords() {
        // 以前は箱の種類を字句の 1 語で決め、display: block flex をブロックとして並べていた（子が縦に積まれた）
        String page = """
                <div id=a style="display: block flex; width: 200px"><i id=a1 style="width: 50px; height: 10px"></i><i id=a2 style="width: 50px; height: 10px"></i></div>
                <div id=b style="display: flex; width: 200px"><i id=b1 style="width: 50px; height: 10px"></i><i id=b2 style="width: 50px; height: 10px"></i></div>
                """;
        try (View s = BulixEngine.html(page).size(300, 200).build()) {
            s.frame(0, true);
            assertEquals("flex", s.window().getComputedStyle(s.window().getDocument().getElementById("a")).getPropertyValue("display"));
            var a2 = s.window().getDocument().getElementById("a2").getBoundingClientRect();
            var b2 = s.window().getDocument().getElementById("b2").getBoundingClientRect();
            var a1 = s.window().getDocument().getElementById("a1").getBoundingClientRect();
            assertEquals(a1.getTop(), a2.getTop(), 0.01, "flex の子は横に並ぶ");
            assertEquals(b2.getLeft() - s.window().getDocument().getElementById("b").getBoundingClientRect().getLeft(),
                    a2.getLeft() - s.window().getDocument().getElementById("a").getBoundingClientRect().getLeft(), 0.01);
        }
    }
}
