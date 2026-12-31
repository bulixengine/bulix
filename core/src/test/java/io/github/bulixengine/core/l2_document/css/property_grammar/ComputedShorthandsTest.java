package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-325 ③: 全てのショートハンドの算出値（{@code getComputedStyle(e).getPropertyValue("font")} ほか）をロングハンドの算出値から組む
 * （{@link ComputedShorthands}・{@link ComputedShorthandForms}）。再現: {@code font}・{@code grid}・{@code border}・{@code border-image}・
 * {@code mask}・{@code background}・{@code flex}・{@code border-radius}・{@code position-try}・{@code container}・
 * {@code -webkit-text-stroke} を含む 18 件が空の文字列を返し、順不同の組（{@code outline}・{@code column-rule}）は初期値の成分を省かなかった。
 */
class ComputedShorthandsTest {

    @Test
    void everyShorthandHasAComputedForm() {
        List<String> missing = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (!p.isShorthand() || p.expander() == null) continue;
            if (ComputedShorthands.value(p.name(), sub -> java.util.Objects.requireNonNullElse(PropertyRegistry.get(sub).initial(), "x")) == null) missing.add(p.name());
        }
        assertEquals(List.of(), missing, "算出値を組まないショートハンド");
    }

    @Test
    void shorthandsSerializeTheShortestForm() {
        assertEquals("0 0 auto", computed("flex", "none"));
        assertEquals("2 1 32px", computed("flex", "2 2em"));
        assertEquals("1px 2% 2% / 1px 2% 3px", computed("border-radius", "1px 2% 2% 2% / 1px 2% 3px 2%"));
        assertEquals("80px / 1px 2% 3px 4%", computed("border-radius", "5em / 1px 2% 3px 4%"));
        assertEquals("4px dotted rgb(0, 0, 255)", computed("outline", "blue 4px dotted"));
        assertEquals("0px rgb(255, 0, 255)", computed("column-rule", "0px none rgb(255, 0, 255)"), "初期値の成分は省く");
        assertEquals("most-width --foo, --bar", computed("position-try", "most-width --foo, --bar"));
        assertEquals("--foo", computed("position-try", "normal --foo"), "normal の順は省く");
        assertEquals("a / size", computed("container", "a / size"));
        assertEquals("2px solid rgb(255, 0, 0)", computed("border", "2px solid red"));
        assertEquals("", computed("border", "2px solid red; border-left-width: 1px"), "辺ごとに違えば書けない");
        assertEquals("italic 700 20px / 30px serif", computed("font", "italic bold 20px/30px serif"));
        assertEquals("", computed("font", "12px serif; font-variant: all-small-caps"), "small-caps 以外の字形は書けない");
        assertEquals("10px / 20px", computed("grid-template", "10px / 20px"));
        assertEquals("10px / auto-flow dense 30px", computed("grid", "10px / auto-flow dense 30px"));
        assertEquals("none", computed("border-image", "none"));
        assertEquals("url(\"a.png\") 30 / 2 round", computed("border-image", "url(\"a.png\") 30 / 2 round"));
    }

    @Test
    void layeredShorthandsOmitInitialComponentsPerLayer() {
        assertEquals("none", computed("mask", "none"));
        assertEquals("none", computed("mask", "border-box border-box"));
        assertEquals("no-clip", computed("mask", "border-box no-clip"), "clip だけの語は origin を省く");
        assertEquals("border-box content-box", computed("mask", "border-box content-box"));
        assertEquals("1px 2px / contain space round view-box no-clip intersect, url(\"a.png\") stroke-box luminance",
                computed("mask", "intersect no-clip space round 1px 2px / contain view-box, stroke-box url(\"a.png\") luminance"));
        assertEquals("rgb(255, 0, 0) url(\"a.png\") no-repeat", computed("background", "url(\"a.png\") no-repeat red"), "色は最後の層の先頭");
        assertEquals("none", computed("background", "transparent"));
    }

    private static String computed(String property, String value) {
        String page = "<div id=t style=\"" + property + ": " + value.replace("\"", "&quot;") + "\"></div>";
        try (View s = BulixEngine.html(page).size(200, 100).manualTime().build()) {
            s.frame(0, true);
            return s.window().getComputedStyle(s.window().getDocument().getElementById("t")).getPropertyValue(property);
        }
    }
}
