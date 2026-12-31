package io.github.bulixengine.core.l2_document.css.property_values.text_and_font;

import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryRule;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ③: カスケードと算出の修復。再現: {@code revert}・{@code revert-layer} が論理と物理の宣言の順を壊し、ブロックの軸の内在サイズの
 * キーワードを縦書きでも {@code height} について初期値へ戻し、{@code font-size} と {@code line-height} の {@code lh} を自分の行の高さで解き、
 * 数の読み手が {@code calc()} と割合を捨て、{@code bolder}・{@code lighter} を親に依らず 700・100 にし、{@code @keyframes}・
 * {@code @position-try} の宣言を確かめずに持った。
 */
class CascadeRepairTest {

    private static View open(String css, String body) {
        View s = BulixEngine.html("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>")
                .size(400, 300).manualTime().build();
        s.frame(0, true);
        return s;
    }

    private static String computed(View s, String id, String property) {
        return s.window().getComputedStyle(s.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    // ---- revert・revert-layer と論理のプロパティ

    @Test
    void revertedPhysicalLonghandWinsOverAnEarlierLogicalOne() {
        // margin-left は UA の値が無いので unset（0）へ戻り、後に書いたので先の margin-inline-start に勝つ
        try (View s = open("#a{margin-inline-start:20px;margin-left:revert}", "<div id=a></div>")) {
            assertEquals("0px", computed(s, "a", "margin-left"));
        }
    }

    @Test
    void revertedLogicalLonghandKeepsThePreviousOriginsPhysicalValue() {
        try (View s = open("#b{border-inline-start-width:revert;border-left-width:revert}",
                "<fieldset id=a></fieldset><fieldset id=b></fieldset>")) {
            // 戻す先（UA）に論理の値は無いが物理の枠線はある。論理の revert が unset を書くと UA の枠線が消えた
            assertEquals(computed(s, "a", "border-left-width"), computed(s, "b", "border-left-width"));
            assertFalse(computed(s, "b", "border-left-width").equals("0px"), "UA の fieldset は枠線を持つ");
        }
    }

    @Test
    void allRevertLayerKeepsTheLowerLayersDeclarationOrder() {
        try (View s = open("@layer base, top;@layer base{#a{margin-inline-start:30px;margin-left:10px}#b{margin-left:10px;"
                + "margin-inline-start:30px}}@layer top{#a,#b{all:revert-layer}}", "<div id=a></div><div id=b></div>")) {
            assertEquals("10px", computed(s, "a", "margin-left"), "下の層では margin-left が後なので勝つ（以前は論理を後に写し 30px）");
            assertEquals("30px", computed(s, "b", "margin-left"));
        }
    }

    // ---- ブロックの軸の内在サイズのキーワード

    @Test
    void blockAxisIntrinsicKeywordsFollowTheWritingMode() {
        String text = "aaa bbb ccc ddd eee";
        try (View s = open("", "<div id=v style='writing-mode:vertical-rl;height:min-content;font-size:16px'>" + text + "</div>"
                + "<div id=w style='writing-mode:vertical-rl;font-size:16px'>" + text + "</div>")) {
            double min = s.window().getDocument().getElementById("v").getBoundingClientRect().getHeight();
            double auto = s.window().getDocument().getElementById("w").getBoundingClientRect().getHeight();
            // 縦書きの height は行の向きの寸法なので min-content が効く（以前は横書きと同じく auto に戻し、fit-content の長さにした）
            assertTrue(min * 3 < auto, "min-content " + min + " は最も長い語、auto " + auto + " は 1 行に収まる長さ");
        }
        try (View s = open("", "<div id=h style='height:min-content;width:50px'>a b c d e</div>")) {
            assertTrue(s.window().getDocument().getElementById("h").getBoundingClientRect().getHeight() > 30, "横書きの height の min-content は auto と同じ");
        }
    }

    // ---- lh の算出の順

    @Test
    void lhInFontSizeAndLineHeightRefersToTheParentsLineHeight() {
        try (View s = open("#p{font-size:20px;line-height:30px}#c{font-size:2lh;line-height:2lh}",
                "<div id=p><div id=c>x</div></div>")) {
            assertEquals("60px", computed(s, "c", "font-size"));
            assertEquals("60px", computed(s, "c", "line-height"));
        }
    }

    // ---- 数の読み手

    @Test
    void numbersAcceptMathAndPercentagesAndAreFittedToTheGrammar() {
        assertEquals(0.5f, ComputedStyle.of(Map.of("opacity", "50%"), 16f, 16f).typed().visual.opacity, 1e-6);
        assertEquals(0.5f, ComputedStyle.of(Map.of("opacity", "calc(25% * 2)"), 16f, 16f).typed().visual.opacity, 1e-6);
        assertEquals(1f, ComputedStyle.of(Map.of("opacity", "3"), 16f, 16f).typed().visual.opacity, 1e-6, "opacity は [0, 1]");
        assertEquals(1f, ComputedStyle.of(Map.of("z-index", "calc(3 - 2)"), 16f, 16f).typed().visual.zIndex, 1e-6);
        assertEquals(3f, ComputedStyle.of(Map.of("order", "calc(2.6)"), 16f, 16f).typed().flexGrid.order, 1e-6, "<integer> は丸める");
        assertEquals(0f, ComputedStyle.of(Map.of("flex-grow", "calc(-1 * 2)"), 16f, 16f).typed().flexGrid.flexGrow, 1e-6,
                "範囲の外の数式は範囲へ丸める");
    }

    @Test
    void fontWeightMathIsEvaluatedAndClamped() {
        assertEquals(450, ComputedStyle.of(Map.of("font-weight", "calc(400 + 50)"), 16f, 16f).facts().fontWeight);
        assertEquals(1000, ComputedStyle.of(Map.of("font-weight", "calc(900 * 2)"), 16f, 16f).facts().fontWeight);
    }

    @Test
    void bolderAndLighterAreRelativeToTheParent() {
        assertEquals(700, FontValues.relativeWeight(400, true));
        assertEquals(900, FontValues.relativeWeight(700, true));
        assertEquals(400, FontValues.relativeWeight(100, true));
        assertEquals(700, FontValues.relativeWeight(900, false));
        assertEquals(400, FontValues.relativeWeight(600, false));
        assertEquals(100, FontValues.relativeWeight(400, false));
        try (View s = open("#p{font-weight:900}#q{font-weight:100}#c,#d{font-weight:lighter}#e{font-weight:bolder}",
                "<div id=p><span id=c>x</span></div><div id=q><span id=d>x</span><span id=e>x</span></div>")) {
            assertEquals("700", computed(s, "c", "font-weight"), "900 の子の lighter は 700（以前は 100）");
            assertEquals("100", computed(s, "d", "font-weight"));
            assertEquals("400", computed(s, "e", "font-weight"), "100 の子の bolder は 400（以前は 700）");
        }
    }

    // ---- ショートハンドの算出値

    @Test
    void shorthandComputedValuesFollowTheirGrammar() {
        try (View s = open("#a{overflow:hidden;gap:10px;flex-flow:column wrap;place-items:center;list-style:square inside}"
                + "#b{overflow-x:hidden;overflow-y:scroll;row-gap:1px;column-gap:2px;align-content:start;justify-content:end}",
                "<div id=a></div><div id=b></div>")) {
            assertEquals("hidden", computed(s, "a", "overflow"));
            assertEquals("10px", computed(s, "a", "gap"));
            assertEquals("column wrap", computed(s, "a", "flex-flow"));
            assertEquals("center", computed(s, "a", "place-items"));
            assertEquals("inside square", computed(s, "a", "list-style"), "文法の順（位置・画像・種類）で、初期値の画像 none は省く（BX-325 ③）");
            assertEquals("hidden scroll", computed(s, "b", "overflow"));
            assertEquals("1px 2px", computed(s, "b", "gap"));
            assertEquals("start end", computed(s, "b", "place-content"));
            assertEquals("1px", computed(s, "b", "grid-row-gap"), "ロングハンド 1 つの別名");
        }
    }

    // ---- @keyframes・@position-try の宣言を確かめる

    @Test
    void keyframeDeclarationsAreValidatedAgainstTheGrammar() {
        StyleSheet sheet = CssParser.parse("@keyframes k{from{width:banana;height:10px;color:red}to{width:20px}}", 400);
        KeyframeBlock from = sheet.keyframes.get("k").blocks().getFirst();
        assertFalse(from.declarations().containsKey("width"), "文法に合わない値は捨てる");
        assertEquals("10px", from.declarations().get("height"));
        assertEquals("red", from.declarations().get("color"));
    }

    @Test
    void positionTryKeepsOnlyValidPositionTryProperties() {
        StyleSheet sheet = CssParser.parse("@position-try --t{top:10px;color:red;width:banana;inset-block:1px 2px;margin:3px;"
                + "place-self:center;position-area:top}", 400);
        PositionTryRule rule = sheet.positionTryRules.get("--t");
        Map<String, String> d = rule.declarations();
        assertEquals("10px", d.get("top"));
        assertFalse(d.containsKey("color"), "位置を試すプロパティでない");
        assertFalse(d.containsKey("width"), "文法に合わない値");
        assertEquals("1px", d.get("inset-block-start"));
        assertEquals("2px", d.get("inset-block-end"));
        assertEquals("3px", d.get("margin-top"));
        assertEquals("center", d.get("align-self"));
        assertEquals("center", d.get("justify-self"));
        assertEquals("top", d.get("position-area"));
        assertTrue(CssParser.CssRuleParser.positionTryProperty("max-inline-size"));
        assertFalse(CssParser.CssRuleParser.positionTryProperty("margin-trim"));
    }
}
