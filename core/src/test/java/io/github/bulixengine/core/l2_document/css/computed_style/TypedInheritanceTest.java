package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-240A: カスケードの表は要素が宣言した値だけを持ち、継承する値は算出スタイルを組むときに親の型付きの群から写す。
 *
 * <p>判定は CSS の継承の定義そのもの（旧経路との突き合わせではない）: 宣言しない継承プロパティの算出値は親の算出値、宣言しない
 * 継承しないプロパティは初期値、宣言した値（絶対値だけを使う）は親が無いときに同じ宣言を解いた値。あわせて、継承する値を読む
 * 算出の段（論理プロパティの写像・{@code currentcolor}・{@code lh}・ビューポートの単位）が、表に無い親の値を読むことを確かめる。</p>
 */
class TypedInheritanceTest {

    /** 継承する宣言の候補（プロパティごとに値の候補。値は親に依らない絶対値。calc は式の表を写す経路を通る）。 */
    private static final Map<String, String[]> INHERITED = new LinkedHashMap<>();
    /** 継承しない宣言の候補。 */
    private static final Map<String, String[]> NON_INHERITED = new LinkedHashMap<>();

    static {
        INHERITED.put("color", new String[]{"#123456", "rgb(1, 2, 3)"});
        INHERITED.put("font-weight", new String[]{"700", "300"});
        INHERITED.put("font-style", new String[]{"italic"});
        INHERITED.put("white-space", new String[]{"pre", "nowrap"});
        INHERITED.put("text-align", new String[]{"center", "right"});
        INHERITED.put("letter-spacing", new String[]{"3px", "calc(1px + 2px)"});
        INHERITED.put("word-spacing", new String[]{"4px"});
        INHERITED.put("text-indent", new String[]{"10px", "calc(5px + 1px)"});
        INHERITED.put("line-height", new String[]{"2", "30px", "normal"});
        INHERITED.put("font-family", new String[]{"serif", "\"My Font\""});
        INHERITED.put("visibility", new String[]{"hidden"});
        INHERITED.put("direction", new String[]{"rtl"});
        INHERITED.put("text-transform", new String[]{"uppercase"});
        INHERITED.put("list-style-type", new String[]{"square"});
        INHERITED.put("cursor", new String[]{"pointer"});
        INHERITED.put("text-shadow", new String[]{"1px 1px #000000"});
        INHERITED.put("border-spacing", new String[]{"2px 3px"});
        NON_INHERITED.put("width", new String[]{"50px"});
        NON_INHERITED.put("margin-top", new String[]{"7px"});
        NON_INHERITED.put("display", new String[]{"block", "flex"});
        NON_INHERITED.put("padding-left", new String[]{"3px"});
        NON_INHERITED.put("background-color", new String[]{"#abcdef"});
        NON_INHERITED.put("opacity", new String[]{"0.5"});
    }

    private static ComputedStyle resolve(String tag, String css, ComputedStyle parent) {
        StyleSheet sheet = CssParser.parse(css, 800);
        Style p = parent == null ? Style.DEFAULT : parent.typed();
        StyleTable raw = StyleResolver.resolveDeclarations(HtmlElement.create(tag), p, sheet, null);
        return StyleResolver.finalizeComputedStyleOwned(raw, sheet, Map.of(), p, p.inherited.fontSize, 16f, Float.NaN,
                800, 600, ContainerBox.NONE_SIZE);
    }

    private static Map<String, String> pick(Random rnd, Map<String, String[]> pool) {
        Map<String, String> out = new LinkedHashMap<>();
        for (var e : pool.entrySet()) {
            if (rnd.nextInt(3) == 0) out.put(e.getKey(), e.getValue()[rnd.nextInt(e.getValue().length)]);
        }
        return out;
    }

    private static String rule(String selector, Map<String, String> decls) {
        StringBuilder b = new StringBuilder(selector).append(" {");
        decls.forEach((k, v) -> b.append(' ').append(k).append(": ").append(v).append(';'));
        return b.append(" }").toString();
    }

    @Test
    void undeclaredValuesComeFromTheParentOrTheInitialValue() {
        Random rnd = new Random(20261201);
        int shared = 0, rebuilt = 0;
        for (int round = 0; round < 400; round++) {
            Map<String, String> parentDecls = pick(rnd, INHERITED);
            parentDecls.putAll(pick(rnd, NON_INHERITED));
            Map<String, String> childInherited = rnd.nextInt(3) == 0 ? new LinkedHashMap<>() : pick(rnd, INHERITED);
            Map<String, String> childDecls = new LinkedHashMap<>(childInherited);
            childDecls.putAll(pick(rnd, NON_INHERITED));
            ComputedStyle parent = resolve("section", rule("section", parentDecls), null);
            String childCss = rule("p", childDecls);
            ComputedStyle child = resolve("p", childCss, parent);
            ComputedStyle alone = resolve("p", childCss, null);
            String where = "round " + round + " parent=" + parentDecls + " child=" + childDecls;

            for (String name : INHERITED.keySet()) {
                String expected = childDecls.containsKey(name) ? alone.get(name) : parent.get(name);
                assertEquals(expected, child.get(name), name + " " + where);
            }
            for (String name : NON_INHERITED.keySet()) {
                String expected = childDecls.containsKey(name) ? alone.get(name) : Style.DEFAULT.cssProperty(name);
                assertEquals(expected, child.get(name), name + " " + where);
            }
            if (childInherited.isEmpty()) {
                assertSame(parent.typed().inherited, child.typed().inherited, "継承する値を宣言しない子は親の群を共有する " + where);
                assertSame(parent.typed().inheritedPaint, child.typed().inheritedPaint, where);
                shared++;
            } else {
                rebuilt++;
            }
        }
        assertTrue(shared > 80 && rebuilt > 200, "両方の場合が十分にある: " + shared + "/" + rebuilt);
    }

    @Test
    void inheritedCalcLengthsResolveInTheChild() {
        ComputedStyle parent = resolve("section", "section { letter-spacing: calc(1px + 2px); text-indent: calc(4px * 2); }", null);
        ComputedStyle child = resolve("p", "p { font-weight: 700; }", parent); // 継承群を組み直す（式の表を写す）
        assertNotSame(parent.typed().inherited, child.typed().inherited);
        InheritedStyle in = child.typed().inherited;
        assertEquals(3f, CssLength.resolve(in.letterSpacing, in.exprs, 0), 1e-4f);
        assertEquals(8f, CssLength.resolve(in.textIndent, in.exprs, 0), 1e-4f);
        assertEquals(3f, in.fontStyleSpec.letterSpacingPx(), 1e-4f, "書体の指定も写した字間で組む");
    }

    @Test
    void logicalPropertiesReadTheInheritedWritingModeAndDirection() {
        ComputedStyle vertical = resolve("section", "section { writing-mode: vertical-rl; }", null);
        ComputedStyle child = resolve("p", "p { inline-size: 10px; block-size: 20px; }", vertical);
        assertEquals("10px", child.get("height"), "縦書きの親を継承した子の inline-size は高さ");
        assertEquals("20px", child.get("width"));

        ComputedStyle rtl = resolve("section", "section { direction: rtl; }", null);
        ComputedStyle rtlChild = resolve("p", "p { margin-inline-start: 5px; }", rtl);
        assertEquals("5px", rtlChild.get("margin-right"), "右から左の親を継承した子の行頭は右");
        assertNotEquals("5px", rtlChild.get("margin-left"));
    }

    @Test
    void currentColorAndLineHeightUnitsReadTheParentWhenUndeclared() {
        ComputedStyle parent = resolve("section", "section { color: #ff0000; line-height: 2; }", null);
        ComputedStyle child = resolve("p", "p { box-shadow: 1px 1px currentcolor; font-size: 20px; padding-top: 1lh; }", parent);
        // 算出値の currentcolor は語のまま（CSS Color 4 §4.3。BX-328）。解いた値は継承した要素の色
        assertEquals("1px 1px currentcolor", child.get("box-shadow"));
        assertTrue(StyleProperties.getCssom(child.typed(), "box-shadow").contains("rgb(255, 0, 0)"),
                StyleProperties.getCssom(child.typed(), "box-shadow"));
        assertEquals("40px", child.get("padding-top"), "lh は継承した line-height（数値 2）× 自分の font-size");
    }

    @Test
    void viewportDependenceStaysWithTheDeclaringElement() {
        ComputedStyle plain = resolve("section", "section { color: red; }", null);
        assertFalse(resolve("p", "p { width: 5px; }", plain).usesViewportUnits());

        ComputedStyle spacing = resolve("section", "section { letter-spacing: 2vw; }", null);
        assertTrue(spacing.usesViewportUnits());
        ComputedStyle spaced = resolve("p", "p { width: 5px; }", spacing);
        assertFalse(spaced.usesViewportUnits(), "継いだ字間は px（変わったら、親の変化として継ぎ直す。BX-399A）");
        assertEquals(16f, spaced.typed().inherited.fontStyleSpec.letterSpacingPx(), 1e-4f);

        ComputedStyle custom = resolve("section", "section { --gap: 3vh; }", null);
        ComputedStyle child = resolve("p", "p { width: 5px; }", custom);
        assertFalse(child.usesViewportUnits(), "--* を継いだだけなら、大きさの変更で解き直さない（BX-369）");
        assertTrue(resolve("p", "p { width: var(--gap); }", custom).usesViewportUnits(), "使った宣言は、置き換えた後の値で数える");
        assertSame(custom.typed().custom, child.typed().custom, "書き換えない --* は親の表をそのまま共有する");
    }

    @Test
    void cascadeTableHoldsOnlyTheElementsOwnDeclarations() {
        ComputedStyle parent = resolve("section", "section { color: #123456; font-weight: 700; --x: 1px; }", null);
        StyleSheet sheet = CssParser.parse("p { width: 5px; }", 800);
        StyleTable raw = StyleResolver.resolveDeclarations(HtmlElement.create("p"), parent.typed(), sheet, null);
        List<String> keys = new ArrayList<>(raw.toMap().keySet());
        assertEquals(List.of("width", "--x"), keys, "継承するロングハンドは表に無い（--* だけ var() の参照先として共有する）");
    }
}
