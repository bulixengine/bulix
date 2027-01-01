package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ④: 固定位置の包含ブロックを作る値は {@code StyleFacts#containsFixed} の 1 か所で決める。再現: 個別の変形（{@code translate}・
 * {@code rotate}・{@code scale}）・{@code perspective}・{@code backdrop-filter} の箱の中の {@code position: fixed} を窓に置いていた（CSS Transforms 2 §6・Filter Effects 2 §3・Containment 3 §2）。
 */
class FixedContainingBlockTest {

    @Test
    void everyValueThatEstablishesAFixedContainingBlockIsAFact() {
        String[][] yes = {{"transform", "translateX(1px)"}, {"translate", "10px"}, {"rotate", "10deg"}, {"scale", "2"}, {"perspective", "100px"},
                {"filter", "blur(1px)"}, {"backdrop-filter", "blur(2px)"}, {"contain", "paint"},
                {"will-change", "transform"}};
        for (String[] kv : yes) {
            assertTrue(ComputedStyle.of(Map.of(kv[0], kv[1]), 16f, 16f).facts().containsFixed, kv[0] + ": " + kv[1]);
        }
        for (String p : new String[]{"transform", "translate", "rotate", "scale", "perspective", "filter", "backdrop-filter"}) {
            assertFalse(ComputedStyle.of(Map.of(p, "none"), 16f, 16f).facts().containsFixed, p + ": none");
        }
        // container-type は layout containment を伴わない（CSS Contain 3 §4.1。WPT no-layout-containment-fixedpos）
        assertFalse(ComputedStyle.of(Map.of("container-type", "inline-size"), 16f, 16f).facts().containsFixed);
    }

    @Test
    void fixedDescendantOfATranslatedBoxIsPlacedInThatBox() {
        try (View s = BulixEngine.html("<html><body style='margin:0'><div style='margin-left:50px;translate:0 30px;width:100px;height:100px'>"
                + "<div id=f style='position:fixed;left:5px;top:7px;width:10px;height:10px'></div></div></body></html>")
                .size(300, 300).manualTime().build()) {
            s.frame(0, true);
            var r = s.window().getDocument().getElementById("f").getBoundingClientRect();
            assertEquals(55.0, r.getX(), 0.01, "包含ブロックは translate の箱（窓ではない）");
            assertEquals(37.0, r.getY(), 0.01);
        }
    }
}
