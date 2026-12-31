package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.TestSheets;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-240B: 宣言を解析のときに型付きの指定値（{@link SpecifiedValue}）にし、ショートハンドを解析のときに展開する。判定は CSS の定義
 * （CSS Syntax 3 §5.4.4 の解析のときの棄却・CSS Cascade 5 の宣言の順・CSS Variables 1 §3.1 の置き換えを待つショートハンド）で行い、
 * 旧経路の出力とは比べない。
 */
class TypedDeclarationsTest {

    private static StyleSheet sheet(String uaCss, String authorCss) {
        return TestSheets.over(CascadeOrigin.USER_AGENT, uaCss, authorCss);
    }

    private static StyleTable cascade(StyleSheet sheet, HtmlNode node) {
        return StyleResolver.resolveDeclarations(node, Map.of(), sheet, null);
    }

    private static ComputedStyle computed(StyleSheet sheet, HtmlNode node) {
        return StyleResolver.finalizeComputedStyle(cascade(sheet, node), sheet, Map.of(), Style.DEFAULT, 16f, 16f, Float.NaN,
                800, 600, io.github.bulixengine.core.l2_document.css.element_state.ContainerBox.NONE_SIZE);
    }

    // ---- 解析のときの棄却 ----

    @Test
    void invalidValuesInARuleAreDroppedAndTheEarlierDeclarationStays() {
        StyleSheet sheet = sheet("", "div { color: red; color: not-a-color; float: left; float: sideways;"
                + " margin: 1px; margin: 1px 2px 3px 4px 5px; }");
        StyleTable raw = cascade(sheet, HtmlElement.create("div"));
        assertEquals("red", raw.get(CssProperty.COLOR));
        assertEquals("left", raw.get(CssProperty.FLOAT));
        assertEquals("1px", raw.get(CssProperty.MARGIN_LEFT));
        // 規則の宣言の表にも、捨てた値は入らない
        StyleRule rule = sheet.rules().get(sheet.rules().size() - 1);
        assertEquals("red", rule.properties.get(CssProperty.COLOR));
        assertEquals("left", rule.properties.get(CssProperty.FLOAT));
    }

    @Test
    void invalidValuesInTheStyleAttributeAreDroppedAndTheEarlierDeclarationStays() {
        HtmlNode node = HtmlElement.create("div");
        NodeBuild.putAttribute(node, "style", "color: red; color: not-a-color; float: right; float: sideways; padding: 3px; padding: a b c d e");
        StyleTable raw = cascade(sheet("", ""), node);
        assertEquals("red", raw.get(CssProperty.COLOR));
        assertEquals("right", raw.get(CssProperty.FLOAT));
        assertEquals("3px", raw.get(CssProperty.PADDING_TOP));
    }

    @Test
    void wideKeywordsAndVarAreAcceptedUntilSubstitution() {
        assertTrue(DeclarationCheck.accepts("color", "inherit"));
        assertTrue(DeclarationCheck.accepts("float", "var(--side)"));
        assertTrue(DeclarationCheck.accepts("margin", "var(--m) 1px"));
        assertFalse(DeclarationCheck.accepts("color", "12px"));
        assertFalse(DeclarationCheck.accepts("float", "sideways"));
        assertTrue(DeclarationCheck.accepts("made-up-prop", "anything"), "未登録の名前は値を調べない");
        // var() を置き換えた結果が不正なら、算出のときに無効（unset。float は継承しないので初期値）
        HtmlNode node = HtmlElement.create("div");
        NodeBuild.putAttribute(node, "style", "--side: sideways; float: left; float: var(--side)");
        assertEquals("none", computed(sheet("", ""), node).get(CssProperty.FLOAT));
    }

    // ---- 宣言の順（ショートハンドの族をまたいでも後に書いた宣言が勝つ） ----

    @Test
    void laterDeclarationWinsAcrossShorthandFamilies() {
        HtmlNode node = HtmlElement.create("div");
        ComputedStyle a = computed(sheet("", "div { border-top: 1px solid red; border-color: blue; }"), node);
        assertEquals(ColorParser.parseColor("blue"), ColorParser.parseColor(a.get("border-top-color")));
        ComputedStyle b = computed(sheet("", "div { border-color: blue; border-top: 1px solid red; }"), node);
        assertEquals(ColorParser.parseColor("red"), ColorParser.parseColor(b.get("border-top-color")));
        assertEquals(ColorParser.parseColor("blue"), ColorParser.parseColor(b.get("border-left-color")));
        ComputedStyle c = computed(sheet("", "div { margin-left: 9px; margin: 2px; }"), node);
        assertEquals("2px", c.get("margin-left"), "後に書いたショートハンドが前のロングハンドを上書きする");
    }

    /** 回帰: UA の {@code border-color}（ショートハンド）が、作者の {@code border-bottom} の色に勝っていた（展開の順で決めていた）。 */
    @Test
    void authorShorthandBeatsUserAgentShorthandOfAnotherFamily() {
        StyleSheet sheet = sheet("td { border-color: gray; }", "td { border-bottom: 1px solid #334155; }");
        ComputedStyle s = computed(sheet, HtmlElement.create("td"));
        assertEquals(ColorParser.parseColor("#334155"), ColorParser.parseColor(s.get("border-bottom-color")));
        assertEquals(ColorParser.parseColor("gray"), ColorParser.parseColor(s.get("border-top-color")));
    }

    // ---- 置き換えを待つショートハンド ----

    @Test
    void shorthandWithVarExpandsAfterSubstitutionAndKeepsLaterLonghands() {
        HtmlNode node = HtmlElement.create("div");
        NodeBuild.putAttribute(node, "style", "--b: 2px solid green; border: var(--b); border-top-color: red");
        ComputedStyle s = computed(sheet("", ""), node);
        assertEquals(ColorParser.parseColor("red"), ColorParser.parseColor(s.get("border-top-color")));
        assertEquals(ColorParser.parseColor("green"), ColorParser.parseColor(s.get("border-left-color")));
        assertEquals("2px", s.get("border-left-width"));

        HtmlNode later = HtmlElement.create("div");
        NodeBuild.putAttribute(later, "style", "--b: 2px solid green; border-top-color: red; border: var(--b)");
        ComputedStyle t = computed(sheet("", ""), later);
        assertEquals(ColorParser.parseColor("green"), ColorParser.parseColor(t.get("border-top-color")),
                "前のロングハンドは後のショートハンドが消す");
    }

    // ---- 解析した値を要素で共有し、算出は書き換える値だけを作り直す ----

    @Test
    void elementsMatchingARuleShareItsParsedValues() {
        StyleSheet sheet = sheet("", ".a { width: 10px; color: red; margin: 1px 2px; }");
        HtmlNode n1 = HtmlElement.create("div");
        NodeBuild.putAttribute(n1, "class", "a");
        HtmlNode n2 = HtmlElement.create("span");
        NodeBuild.putAttribute(n2, "class", "a");
        StyleTable t1 = cascade(sheet, n1), t2 = cascade(sheet, n2);
        for (String p : List.of("width", "color", "margin-left", "margin-top")) {
            int id = PropertyIds.of(p);
            assertNotNull(t1.value(id), p);
            assertSame(t1.value(id), t2.value(id), p + " は規則の解析で 1 回だけ作る");
        }
    }

    /** 要素ごとの style 属性は、同じ宣言なら文書の記憶（{@code DeclarationMemo}）から同じ値と展開を引く（要素の数だけ値を持たない）。 */
    @Test
    void styleAttributesWithTheSameDeclarationShareParsedValuesWithinADocument() {
        StyleSheet sheet = sheet("", "");
        HtmlNode a = HtmlElement.create("li"), b = HtmlElement.create("li");
        NodeBuild.putAttribute(a, "style", "padding: 4px 6px; margin-bottom: 1px; color: #123");
        NodeBuild.putAttribute(b, "style", "font-size: 90%; padding: 4px 6px; color: #123");
        StyleTable ta = cascade(sheet, a), tb = cascade(sheet, b);
        for (String p : List.of("padding-top", "padding-left", "color")) {
            int id = PropertyIds.of(p);
            assertSame(ta.value(id), tb.value(id), p);
        }
        // 別の文書は記憶を共有しない（プロセスで共有する表を持たない）
        HtmlNode c = HtmlElement.create("li");
        NodeBuild.putAttribute(c, "style", "padding: 4px 6px");
        assertNotSame(ta.value(CssPropertyIndex.PADDING_TOP), cascade(sheet("", ""), c).value(CssPropertyIndex.PADDING_TOP));
    }

    @Test
    void computingKeepsValuesThatDoNotChangeAndRewritesOnlyThoseThatDo() {
        StyleTable t = new StyleTable();
        t.put("width", "10px");
        t.put("height", "2em");
        t.put("color", "red");
        t.put("border-top-color", "currentcolor");
        t.put("background-color", "color-mix(in srgb, currentcolor 50%, white)");
        SpecifiedValue width = t.value(CssPropertyIndex.WIDTH), color = t.value(CssPropertyIndex.COLOR);
        SpecifiedValue border = t.value(CssPropertyIndex.BORDER_TOP_COLOR);
        assertFalse(width.absolutize);
        assertTrue(t.value(CssPropertyIndex.HEIGHT).absolutize);
        ValueComputer.compute(t, new ValueComputer.Context(Style.DEFAULT, 20f, 16f, 800, 600));
        assertSame(width, t.value(CssPropertyIndex.WIDTH));
        assertSame(color, t.value(CssPropertyIndex.COLOR));
        assertEquals("40px", t.get("height"));
        assertSame(border, t.value(CssPropertyIndex.BORDER_TOP_COLOR), "素の currentcolor は語のまま（BX-328）");
        assertEquals("color-mix(in srgb, red 50%, white)", t.get("background-color"), "色の関数の中は要素の色で解く");
    }

    // ---- 型付きの読み口は字句を解いた答えと同じ ----

    private static final String[] VALUES = {"10px", "0", "-3.5px", "50%", "2em", "1.5rem", "10vw", "auto", "none", "calc(1px + 2%)",
            "red", "#0f0", "rgb(1, 2, 3)", "rgba(0,0,0,.5)", "transparent", "currentcolor", "invert", "inherit", "initial",
            "solid", "dashed", "hidden", "left", "right", "center", "flex-start", "space-between", "safe center", "nowrap",
            "uppercase", "italic", "bold", "700", "1.4", "normal", "  12px  ", "thin", "medium", "garbage", ""};

    /** 型付きの形を持たない値（未登録の名前として作った値。読み口は字句から解く）。 */
    private static SpecifiedValue untyped(String text) {
        return SpecifiedValue.of(PropertyIds.NONE, text);
    }

    private static StyleReader.Source source(SpecifiedValue[] values) {
        return new StyleReader.Source() {
            @Override public SpecifiedValue value(int id) { return values[id]; }
            @Override public float fontSizePx() { return 16f; }
            @Override public float rootFontSizePx() { return 16f; }
        };
    }

    @Test
    void typedReadsBuildTheSameGroupsAsParsingTheText() {
        List<Integer> ids = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            int id = PropertyIds.of(p.name());
            if (id >= 0 && SpecifiedValue.kindOf(id) != SpecifiedValue.K_NONE) ids.add(id);
        }
        assertTrue(ids.size() > 80, "型付きの形を持つプロパティが少ない: " + ids.size());
        Random rnd = new Random(20261201);
        int count = PropertyIds.count();
        for (int round = 0; round < 3000; round++) {
            SpecifiedValue[] typed = new SpecifiedValue[count], plain = new SpecifiedValue[count];
            for (int k = 0, n = 1 + rnd.nextInt(12); k < n; k++) {
                int id = ids.get(rnd.nextInt(ids.size()));
                String v = VALUES[rnd.nextInt(VALUES.length)];
                typed[id] = SpecifiedValue.of(id, v);
                plain[id] = untyped(v);
            }
            StyleReader.Source a = source(typed), b = source(plain);
            String why = "round " + round;
            assertEquals(InheritedStyle.of(b), InheritedStyle.of(a), why);
            assertEquals(InheritedPaintStyle.of(b, null), InheritedPaintStyle.of(a, null), why);
            assertEquals(BoxGeomStyle.of(b), BoxGeomStyle.of(a), why);
            assertEquals(VisualStyle.of(b), VisualStyle.of(a), why);
            assertEquals(FlexGridStyle.of(b), FlexGridStyle.of(a), why);
            assertEquals(TableStyle.of(b), TableStyle.of(a), why);
            assertEquals(RareStyle.of(b), RareStyle.of(a), why);
        }
    }
}
