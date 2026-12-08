package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.FontVariant;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M8-4 ④: キーワードだけを値に取るロングハンドは算出の値を列挙で持ち（以前は 22 件を {@code String} で持ち、読み手が文字列を比べ直して
 * いた）、群の {@code hashCode} は {@code equals} と同じ欄を混ぜる。
 */
class TypedKeywordsTest {

    private static String computed(String property, String value) {
        try (WebViewSurface s = EnderEngine.html("<html><body><div id=x style='" + property + ":" + value + "'></div></body></html>")
                .size(100, 100).manualTime().build()) {
            s.frame(0, true);
            return s.dom().getComputedStyle(s.dom().getElementById("x")).getPropertyValue(property);
        }
    }

    @Test
    void keywordGroupsHoldNoStrings() {
        for (Class<?> g : new Class<?>[]{InheritedStyle.class, BoxGeomStyle.class, VisualStyle.class, FlexGridStyle.class, TableStyle.class,
                RareStyle.class, InheritedPaintStyle.class}) {
            for (var f : g.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                String prop = f.getName().replaceAll("([A-Z])", "-$1").toLowerCase(java.util.Locale.ROOT);
                PropertyRegistry.Property p = PropertyRegistry.get(prop);
                assertTrue(p == null || p.type() != PropertyRegistry.ValueType.KEYWORD, "キーワードのプロパティを文字列で持つ: " + g.getSimpleName() + "." + f.getName());
            }
        }
    }

    /** 古い書き方・順不同の 2 語は算出の値の書き方へ寄せる（CSS Writing Modes 4 §3.1・CSS Text 4 §3・CSS Images 4 §5.5 ほか）。 */
    @Test
    void legacyAndReorderedKeywordsComputeToTheirCanonicalForm() {
        assertEquals("vertical-rl", computed("writing-mode", "tb-rl"));
        assertEquals("horizontal-tb", computed("writing-mode", "lr-tb"));
        assertEquals("sideways", computed("text-orientation", "sideways-right"));
        assertEquals("inter-character", computed("text-justify", "distribute"));
        assertEquals("pre", computed("white-space", "preserve nowrap"));
        assertEquals("pre-line", computed("white-space", "wrap preserve-breaks"));
        assertEquals("preserve-breaks nowrap", computed("white-space", "nowrap preserve-breaks"));
        assertEquals("cover scale-down", computed("object-fit", "scale-down cover"));
        assertEquals("scale-down", computed("object-fit", "contain scale-down"));
        assertEquals("dense", computed("grid-auto-flow", "dense row"));
        assertEquals("column dense", computed("grid-auto-flow", "dense column"));
        assertEquals("legacy right", computed("justify-items", "right legacy"));
        assertEquals("small-caps oldstyle-nums super", computed("font-variant", "super oldstyle-nums small-caps"));
    }

    @Test
    void layoutReadsTheTypedValues() {
        assertEquals(WritingModes.VERTICAL_RL, WritingModes.flowOf("tb-rl"), "古い書き方も縦書き（以前は横書きと読んでいた）");
        assertEquals(PropertyKeywords.GridAutoFlow.COLUMN__DENSE, CssKeywords.parse(PropertyKeywords.GridAutoFlow.class, "dense  column"));
        assertTrue(PropertyKeywords.GridAutoFlow.COLUMN__DENSE.column() && PropertyKeywords.GridAutoFlow.COLUMN__DENSE.dense());
        assertEquals(com.nishiyu.enderframelib.core.text.model.WhiteSpace.PRESERVE_BREAKS_NOWRAP,
                StyleFacts.whiteSpace(PropertyKeywords.WhiteSpace.PRESERVE_BREAKS__NOWRAP));
        assertEquals("annotation(a) ruby", FontVariant.parse("ruby annotation(a)").cssText());
    }

    /** 再現: 表のセルの height を確定の高さとして中身を溢れさせていた（{@code <td height=10>} のヒントで表に出た。WPT content-081）。 */
    @Test
    void tableCellHeightIsAMinimum() {
        try (WebViewSurface s = EnderEngine.html("<html><body><table><tr><td id=c height=10 style='font-size:20px;line-height:30px'>10</td>"
                        + "</tr></table></body></html>").size(200, 200).manualTime().build()) {
            s.frame(0, true);
            assertTrue(s.dom().getElementById("c").getBoundingClientRect().height() >= 30, "中身の高さまで伸びる");
        }
    }

    /** 群の hashCode は equals が比べる欄を全て混ぜる（以前は exprs・lineHeightKind・*Safe・rootFontSizePx を落とし、衝突していた）。 */
    @Test
    void groupHashCodesMixEveryFieldEqualsCompares() {
        assertDistinct(ComputedStyle.of(Map.of("justify-content", "center"), 16f, 16f).typed().flexGrid,
                ComputedStyle.of(Map.of("justify-content", "safe center"), 16f, 16f).typed().flexGrid);
        assertDistinct(ComputedStyle.of(Map.of("line-height", "2"), 16f, 16f).typed().inherited,
                ComputedStyle.of(Map.of("line-height", "200%"), 16f, 16f).typed().inherited);
        assertDistinct(ComputedStyle.of(Map.of(), 16f, 16f).typed().inherited, ComputedStyle.of(Map.of(), 16f, 20f).typed().inherited);
        assertDistinct(ComputedStyle.of(Map.of("width", "calc(10px + 5%)"), 16f, 16f).typed().box,
                ComputedStyle.of(Map.of("width", "calc(10px + 6%)"), 16f, 16f).typed().box);
        Object a = ComputedStyle.of(Map.of("width", "calc(10px + 5%)", "justify-content", "safe end"), 16f, 16f).typed().box;
        Object b = ComputedStyle.of(Map.of("width", "calc(10px + 5%)", "justify-content", "safe end"), 16f, 16f).typed().box;
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    private static void assertDistinct(Object a, Object b) {
        assertNotEquals(a, b, Arrays.toString(new Object[]{a.getClass().getSimpleName()}));
        assertNotEquals(a.hashCode(), b.hashCode(), "equals が区別する値の hashCode が衝突した: " + a.getClass().getSimpleName());
    }
}
