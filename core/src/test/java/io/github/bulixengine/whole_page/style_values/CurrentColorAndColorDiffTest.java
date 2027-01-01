package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-328 ②: {@code currentcolor} は算出値でも語のまま（CSS Color 4 §4.3）で、使うときに要素の {@code color} で解く。色の欄の差分
 * （{@code StyleDiff}）は {@code equals} と同じく色空間の値 {@code colorSpaces} の違いも拾う。
 */
class CurrentColorAndColorDiffTest {

    private static String computed(View s, String id, String property) {
        return s.window().getComputedStyle(s.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    private static View open(String css, String body) {
        View s = BulixEngine.html("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>")
                .size(200, 120).manualTime().build();
        s.frame(0, true);
        return s;
    }

    /** 再現: 以前は親の算出で {@code currentcolor} を親の色の字句に置き換え、継承した子が親の色で描いていた。 */
    @Test
    void inheritedValuesKeepCurrentColorAndResolveWithTheChildsColor() {
        try (View s = open("#p{color:rgb(255, 0, 0);text-shadow:1px 2px currentcolor;-webkit-text-stroke-color:currentcolor}"
                + "#c{color:rgb(0, 0, 255)}", "<div id=p>a<span id=c>b</span></div>")) {
            assertTrue(computed(s, "p", "text-shadow").contains("rgb(255, 0, 0)"), computed(s, "p", "text-shadow"));
            assertTrue(computed(s, "c", "text-shadow").contains("rgb(0, 0, 255)"), "子の色で解く: " + computed(s, "c", "text-shadow"));
            assertEquals("rgb(0, 0, 255)", computed(s, "c", "-webkit-text-stroke-color"));
        }
    }

    /** 再現: {@code inherit} は親の算出値（語の {@code currentcolor}）を受けるので、子の色で解く。以前は親の色だった。 */
    @Test
    void explicitInheritOfCurrentColorResolvesWithTheChildsColor() {
        try (View s = open("#p{color:rgb(255, 0, 0);border-top:4px solid currentcolor;box-shadow:0 0 currentcolor}"
                + "#c{color:rgb(0, 0, 255);border-top:4px solid;border-top-color:inherit;box-shadow:inherit}",
                "<div id=p><div id=c>b</div></div>")) {
            assertEquals("rgb(255, 0, 0)", computed(s, "p", "border-top-color"));
            assertEquals("rgb(0, 0, 255)", computed(s, "c", "border-top-color"));
            assertTrue(computed(s, "c", "box-shadow").contains("rgb(0, 0, 255)"), computed(s, "c", "box-shadow"));
        }
    }

    @Test
    void theComputedValueIsTheKeywordAndGetComputedStyleResolvesIt() {
        Style st = Style.ofMap(Map.of("color", "rgb(0, 128, 0)", "background-color", "currentcolor", "border-top-color", "currentColor",
                "outline-color", "auto", "column-rule-color", "rgb(1, 2, 3)"));
        assertEquals("currentcolor", st.cssProperty("background-color"), "算出値は語のまま");
        assertEquals("currentcolor", st.cssProperty("border-top-color"));
        assertEquals("auto", st.cssProperty("outline-color"));
        assertEquals("rgb(0, 128, 0)", st.cssomProperty("background-color"), "解いた値は要素の色");
        assertEquals("rgb(0, 128, 0)", st.cssomProperty("border-top-color"));
        assertEquals("auto", st.cssomProperty("outline-color"));
        assertEquals("rgb(1, 2, 3)", st.cssomProperty("column-rule-color"));
        assertEquals(0xFF008000, st.backgroundColor(), "描く色も要素の色");
        assertEquals(0xFF123456, st.borderColor(0, 0xFF123456), "枠線は呼び手の今の文字の色");
        assertEquals(0xFF123456, st.outlineColor(0xFF123456), "outline-color: auto は文字の色で描く");
        assertEquals(0xFF010203, st.columnRuleColor(0xFF123456));
    }

    @Test
    void colorFunctionsAroundCurrentColorAreResolvedWhenComputed() {
        try (View s = open("#p{color:rgb(255, 0, 0);background-color:color-mix(in srgb, currentcolor 50%, rgb(0, 0, 255))}"
                + "#c{color:rgb(0, 255, 0)}", "<div id=p>a</div>")) {
            assertEquals("color(srgb 0.5 0 0.5)", computed(s, "p", "background-color"));
        }
    }

    /** 再現: 宣言の無い {@code border-*-color}（初期値 {@code currentcolor}）からの遷移が補間されずに終点へ飛んでいた。 */
    @Test
    void transitionsFromCurrentColorInterpolateWithTheElementsColor() {
        try (View s = open("#t{width:20px;height:20px;color:rgb(255, 0, 0);border-style:solid;border-width:4px;"
                + "transition:border-color 1000ms linear}", "<div id=t></div>")) {
            s.window().getDocument().getElementById("t").setAttribute("style", "border-color: rgb(0, 0, 255)");
            s.frame(100, false);
            s.frame(600, false);
            String mid = computed(s, "t", "border-top-color");
            assertNotEquals("rgb(0, 0, 255)", mid, "途中のフレームは終点でない");
            String[] c = mid.substring(4, mid.length() - 1).split(", ");
            assertTrue(Integer.parseInt(c[0]) > 100 && Integer.parseInt(c[0]) < 155 && Integer.parseInt(c[2]) > 100
                    && Integer.parseInt(c[2]) < 155, "赤から青の半ば: " + mid);
            s.frame(1200, false);
            assertEquals("rgb(0, 0, 255)", computed(s, "t", "border-top-color"));
        }
    }

    @Test
    void gradientsAndDropShadowsDrawCurrentColorWithTheElementsColor() {
        try (View s = open("#g{width:20px;height:20px;color:rgb(0, 0, 255);background-image:linear-gradient(currentcolor, currentcolor)}"
                + "#p{color:rgb(0, 0, 255)} #q{position:absolute;left:40px;top:0;width:20px;height:20px;background:#fff;"
                + "filter:drop-shadow(30px 0 currentcolor)}", "<div id=g></div><div id=p><div id=q></div></div>")) {
            int[] px = s.pixels();
            assertEquals(0x0000FF, px[10 * 200 + 10] & 0xFFFFFF, "グラデーションの色止め");
            assertEquals(0x0000FF, px[10 * 200 + 80] & 0xFFFFFF, "drop-shadow() の影（親から継承した色）");
        }
    }

    /** 再現: 色空間の値だけが違う（sRGB へ写すと同じ ARGB）2 つの群は {@code equals} で違うのに、差分が何も知らせなかった。 */
    @Test
    void theDiffReportsColorSpaceOnlyChangesLikeEquals() {
        Style a = Style.ofMap(Map.of("background-color", "color(display-p3 1 0 0)", "color", "lab(50 20 20)"));
        Style b = Style.ofMap(Map.of("background-color", "color(display-p3 1 0 0.0001)", "color", "lab(50 20 20.0001)"));
        assertEquals(a.visual.backgroundColor, b.visual.backgroundColor, "ARGB は同じ");
        assertNotEquals(a.visual, b.visual);
        List<String> changed = new ArrayList<>();
        ComputedStyle.diff(new ComputedStyle(a), new ComputedStyle(b), (name, paintOnly, inherited) -> changed.add(name));
        assertTrue(changed.contains("background-color"), changed.toString());
        assertTrue(changed.contains("color"), changed.toString());
    }
}
