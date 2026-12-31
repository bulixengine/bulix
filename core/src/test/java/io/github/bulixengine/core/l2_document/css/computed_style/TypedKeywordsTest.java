package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.FontVariant;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ④: キーワードだけを値に取るロングハンドは算出の値を列挙で持ち（以前は 22 件を {@code String} で持ち、読み手が文字列を比べ直して
 * いた）、群の {@code hashCode} は {@code equals} と同じ欄を混ぜる。
 */
class TypedKeywordsTest {

    private static String computed(String property, String value) {
        try (View s = BulixEngine.html("<html><body><div id=x style='" + property + ":" + value + "'></div></body></html>")
                .size(100, 100).manualTime().build()) {
            s.frame(0, true);
            return s.window().getComputedStyle(s.window().getDocument().getElementById("x")).getPropertyValue(property);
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

    /**
     * {@code white-space} と {@code text-wrap} は {@code text-wrap-mode} を分け合い、後に書いたほうが勝つ（CSS Text 4 §3・§6。値は Chrome で測った。
     * BX-345 ⑲。以前は 2 つを別の値で持ち、{@code text-wrap: nowrap} が折り返しを止めなかった）。
     */
    @Test
    void whiteSpaceAndTextWrapShareTheWrapMode() {
        String[][] rows = {
                // 宣言, white-space, white-space-collapse, text-wrap, text-wrap-mode, text-wrap-style
                {"white-space: pre; text-wrap: balance", "pre-wrap", "preserve", "balance", "wrap", "balance"},
                {"text-wrap: balance; white-space: nowrap", "nowrap", "collapse", "nowrap balance", "nowrap", "balance"},
                {"text-wrap: nowrap", "nowrap", "collapse", "nowrap", "nowrap", "auto"},
                {"white-space: break-spaces; text-wrap-mode: nowrap", "break-spaces nowrap", "break-spaces", "nowrap", "nowrap", "auto"},
                {"white-space-collapse: preserve-breaks", "pre-line", "preserve-breaks", "wrap", "wrap", "auto"},
                {"text-wrap: pretty nowrap; white-space: normal", "normal", "collapse", "pretty", "wrap", "pretty"}};
        for (String[] r : rows) {
            try (View s = BulixEngine.html("<body><p id=p style='" + r[0] + "'>a</p>").size(200, 200).manualTime().build()) {
                s.frame(0, true);
                var cs = s.window().getComputedStyle(s.window().getDocument().getElementById("p"));
                String[] names = {"white-space", "white-space-collapse", "text-wrap", "text-wrap-mode", "text-wrap-style"};
                for (int i = 0; i < names.length; i++) assertEquals(r[i + 1], cs.getPropertyValue(names[i]), r[0] + " の " + names[i]);
            }
        }
    }

    @Test
    void layoutReadsTheTypedValues() {
        assertEquals(WritingModes.VERTICAL_RL, WritingModes.flowOf("tb-rl"), "古い書き方も縦書き（以前は横書きと読んでいた）");
        assertEquals(PropertyKeywords.GridAutoFlow.COLUMN__DENSE, CssKeywords.parse(PropertyKeywords.GridAutoFlow.class, "dense  column"));
        assertTrue(PropertyKeywords.GridAutoFlow.COLUMN__DENSE.column() && PropertyKeywords.GridAutoFlow.COLUMN__DENSE.dense());
        assertEquals(io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace.PRESERVE_BREAKS_NOWRAP,
                StyleFacts.whiteSpace(PropertyKeywords.WhiteSpaceCollapse.PRESERVE_BREAKS, false));
        assertEquals("annotation(a) ruby", FontVariant.parse("ruby annotation(a)").cssText());
    }

    /** 再現: 表のセルの height を確定の高さとして中身を溢れさせていた（{@code <td height=10>} のヒントで表に出た。WPT content-081）。 */
    @Test
    void tableCellHeightIsAMinimum() {
        try (View s = BulixEngine.html("<html><body><table><tr><td id=c height=10 style='font-size:20px;line-height:30px'>10</td>"
                        + "</tr></table></body></html>").size(200, 200).manualTime().build()) {
            s.frame(0, true);
            assertTrue(s.window().getDocument().getElementById("c").getBoundingClientRect().getHeight() >= 30, "中身の高さまで伸びる");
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
