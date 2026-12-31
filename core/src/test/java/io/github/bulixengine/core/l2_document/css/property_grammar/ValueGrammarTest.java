package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.stylesheet.AtRuleProcessor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 値の文法（CSS Values 4 §2 の値定義の記法。{@link ValueGrammar}）と数式の型（§10.9。{@code CssMath}）、それを使う
 * 解析のときの棄却（{@link DeclarationCheck#accepts}）と {@code @supports}（BX-317A）。
 */
class ValueGrammarTest {

    private static void ok(String grammar, String... values) {
        ValueGrammar g = ValueGrammar.of(grammar);
        for (String v : values) assertTrue(g.matches(v), grammar + " は " + v + " を受け取る");
    }

    private static void ng(String grammar, String... values) {
        ValueGrammar g = ValueGrammar.of(grammar);
        for (String v : values) assertFalse(g.matches(v), grammar + " は " + v + " を受け取らない");
    }

    @Test
    void combinatorsFollowTheValueDefinitionSyntax() {
        ok("a | b", "a", "B");
        ng("a | b", "c", "a b", "");
        ok("a b", "a b");
        ng("a b", "b a", "a");
        ok("a && b", "a b", "b a");
        ng("a && b", "a", "a a");
        ok("a || b", "a", "b", "b a");
        ng("a || b", "a a", "");
        ok("<length>{1,3}", "1px", "1px 2px 3px");
        ng("<length>{1,3}", "1px 2px 3px 4px");
        ok("<length>#", "1px", "1px, 2px");
        ng("<length>#", "1px 2px", "1px,", ", 1px");
        ok("[ a b ]? c", "c", "a b c");
        ng("[ a b ]? c", "a c");
        ok("[ a? b? ]!", "a", "b");
        ng("[ a? b? ]! c", "c");
        ok("f( <integer> , <integer> )", "f(1, 2)", "F(1,2)");
        ng("f( <integer> , <integer> )", "f(1 2)", "g(1, 2)");
        assertThrows(IllegalArgumentException.class, () -> ValueGrammar.of("a | [ b"));
    }

    @Test
    void typesCheckRangesUnitsAndKeywords() {
        ok("<length>", "0", "1px", "-2.5em", "3Q");
        ng("<length>", "10", "1%", "1deg", "px");
        ok("<length [0,∞]>", "0", "5px");
        ng("<length [0,∞]>", "-1px");
        ok("<integer [1,∞]>", "1", "40");
        ng("<integer [1,∞]>", "0", "1.5", "1e0");
        ok("<number [0,1]>", "0.5");
        ng("<number [0,1]>", "1.5");
        ok("<custom-ident except span>", "foo");
        ng("<custom-ident except span>", "span", "SPAN", "inherit", "default", "revert-rule", "1a");
        ok("<color>", "red", "#0f0", "rgb(0 0 0 / 50%)", "currentcolor", "transparent", "rgb(from currentcolor r g b)");
        ng("<color>", "notacolor", "#12345", "rgb(1,2)", "\\20 red", "red\\20");
        ok("<line-names>", "[]", "[a b]");
        ng("<line-names>", "[span]", "[auto]", "[1]");
    }

    @Test
    void mathFunctionsAreTypeChecked() {
        ok("<length>", "calc(1px + 2em)", "min(1px, 2vw)", "clamp(1px, 2px, 3px)", "calc(2 * 3px)", "calc(1px * 2 / 4)",
                "round(up, 3.5px, 1px)", "calc(-infinity * 1px)", "hypot(3px, 4px)");
        ng("<length>", "calc(1px+2px)", "calc(1px + 2)", "calc(1px * 2px)", "calc(1px / 0px)", "min(1px, 2deg)",
                "calc(10)", "calc(1px + 5%)");
        ok("<length-percentage>", "calc(1px + 5%)", "max(10%, 1px)");
        ok("<number>", "calc(1 + 2)", "sin(30deg)", "sign(-2px)", "calc(1px / 1px)");
        ng("<number>", "calc(1px)");
        ok("<angle>", "calc(90deg - 1rad)", "atan2(1px, 2px)", "acos(0.5)");
        ok("<integer>", "calc(1 + 2)");
        ok("<length [0,∞]>", "calc(-1px)"); // 範囲は数式に当てない（算出のときに丸める。§10.12）
    }

    @Test
    void declarationsOutsideThePropertyGrammarAreDropped() {
        String[][] accepted = {
            {"width", "0"}, {"width", "calc(10px + 5%)"}, {"width", "fit-content(10px)"}, {"margin", "1px auto"},
            {"grid-template-columns", "[a] repeat(2, minmax(0, 1fr)) [b]"}, {"grid-template-columns", "repeat(auto-fill, 100px)"},
            {"grid-row", "span 2 / 3"}, {"grid-area", "a / b / c / d"},
            {"background-image", "linear-gradient(to left top, red, 10%, blue 20% 30%)"},
            {"background-image", "radial-gradient(circle 10px at center, red, blue)"},
            {"background-image", "conic-gradient(from 90deg in oklch longer hue, red, blue)"},
            {"flex", "1 1 0"}, {"align-items", "first baseline"}, {"justify-content", "safe center"},
            {"font-family", "\"Noto Sans\", serif"}, {"font-variant", "small-caps oldstyle-nums"},
            {"box-shadow", "1px 2px 3px red, inset 0 0 1px"}, {"outline-color", "auto"}, {"width", "VAR(--w)"},
            {"width", "env(safe-area-inset-left)"}, {"color", "inherit"},
            {"background", "linear-gradient(red, blue) border-box, linear-gradient(green, yellow) text"},
        };
        for (String[] d : accepted) assertTrue(DeclarationCheck.accepts(d[0], d[1]), d[0] + ": " + d[1]);
        String[][] dropped = {
            {"width", "10"}, {"width", "-1px"}, {"width", "calc(1px+2px)"}, {"margin", "1px 2px 3px 4px 5px"},
            {"grid-template-columns", "repeat(0, 1fr)"}, {"grid-template-columns", "1fr [span]"}, {"grid-row", "span 0"},
            {"grid-area", "a / b / c / d / e"}, {"background-image", "linear-gradient(to left left, red, blue)"},
            {"background-image", "linear-gradient(red 1deg, blue)"}, {"flex", "1 10px 2"}, {"align-items", "space-between"},
            {"font-family", "serif sans-serif"}, {"font-variant", "small-caps all-small-caps"}, {"box-shadow", "1px 2px -3px red"},
            {"outline-color", "invert"}, {"z-index", "1.5"}, {"opacity", "red"}, {"display", "block block"},
            {"color", "notacolor"}, {"color", "\\0020yellow"}, {"background", "\\0020red"},
        };
        for (String[] d : dropped) assertFalse(DeclarationCheck.accepts(d[0], d[1]), d[0] + ": " + d[1]);
    }

    @Test
    void supportsAsksTheSameQuestionAsTheParser() {
        assertTrue(AtRuleProcessor.evaluateSupports("(width: 10px)"));
        assertFalse(AtRuleProcessor.evaluateSupports("(width: 10)"), "単位の無い数は長さでない");
        assertFalse(AtRuleProcessor.evaluateSupports("(grid-row: span 0)"));
        assertTrue(AtRuleProcessor.evaluateSupports("(color: red !important)"), "宣言として !important を書ける");
        assertFalse(AtRuleProcessor.evaluateSupports("(width: 10 ! important)"));
        assertFalse(AtRuleProcessor.evaluateSupports("(not-a-property: 1px)"));
        assertTrue(AtRuleProcessor.evaluateSupports("(--anything: { a b })"));
        assertTrue(AtRuleProcessor.evaluateSupports("(display: grid) and (not (width: 10))"));
    }

    @Test
    void everyDeclaredGrammarParsesAndResolvesItsReferences() {
        // 登録表の文法は最初の照合で読む（ValueGrammar#lazy。BX-327）ので、書き誤りと知らない参照（<'prop'>・型の名前）はここで止める。
        // 以前は登録表の静的初期化が起動のたびに 301 件を読んで確かめていた
        int checked = 0;
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.grammar() == null) continue;
            assertNotNull(p.grammar().root(), p.name());
            PropertyRegistry.checkReferences(p.name(), p.grammar());
            checked++;
        }
        assertEquals(PropertyRegistry.all().size(), checked, "全てのプロパティが文法を持つ");
        ValueTypes.checkProductions();
        assertThrows(IllegalStateException.class,
                () -> PropertyRegistry.checkReferences("x", ValueGrammar.of("<no-such-type> | <'no-such-property'>")));
        assertThrows(IllegalArgumentException.class, () -> ValueGrammar.lazy("a | [ b").matches("a"), "書き誤りは最初の照合で止まる");
        // 全ての文法が組めて、初期値を受け取る
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.grammar() == null || p.initial() == null || p.isShorthand()) continue;
            assertTrue(DeclarationCheck.accepts(p.name(), p.initial()), p.name() + " の初期値 " + p.initial() + " が文法に合う");
        }
    }
}
