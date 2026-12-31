package io.github.bulixengine.core.l2_document.css.property_grammar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 算出値の数式の記号の簡約（BX-327。CSS Values 4 §10.10・§10.13。{@link CalcSimplifier}）。以前は割合の基準を 0・100・200 に置いた数の
 * 評価で「割合 + 長さ」に分けていたので、区分線形の比べる関数を {@code calc(100% + 0px)} と誤って書いた（旧版で
 * {@link #comparisonsOfMixedUnitsAreNotFlattenedIntoASum} が落ちる）。
 */
class CalcSimplifierTest {

    private static String c(String property, String value) {
        return CalcSimplifier.computed(property, value);
    }

    @Test
    void comparisonsOfMixedUnitsAreNotFlattenedIntoASum() {
        assertEquals("min(100%, 500px)", c("width", "min(100%, 500px)"));
        assertEquals("max(100%, 500px)", c("width", "max(100%, 500px)"));
        assertEquals("clamp(0px, 50%, 500px)", c("width", "clamp(0px, 50%, 500px)"));
        assertEquals("clamp(none, 50%, 500px)", c("width", "clamp(none, 50%, 500px)"));
        assertEquals("min(10px, 5%)", c("width", "min(10px, 20px, 5%)"), "同じ単位の引数だけをまとめる");
        assertEquals("max(5% + 10px, 20px)", c("width", "max(10px + 5%, 20px)"), "引数の和も簡約し、外側の括弧は書かない");
        assertEquals("calc(2px + min(10px, 5%))", c("width", "calc(min(10px, 5%) + 2px)"), "和の項は量が先、関数は後");
        assertEquals("calc(2 * min(10px, 5%))", c("width", "calc(min(10px, 5%) * 2)"));
    }

    @Test
    void sameUnitTermsCombineAndComparisonsOfOneUnitResolve() {
        assertEquals("6px", c("column-gap", "calc(1in - 90px)"));
        assertEquals("500px", c("width", "min(1000px, 500px)"));
        assertEquals("50%", c("width", "clamp(10%, 50%, 80%)"));
        assertEquals("10px", c("width", "clamp(none, 10px, 20px)"));
        assertEquals("calc(5% + 10px)", c("min-width", "calc(10px + 5%)"));
        assertEquals("calc(5% - 10px)", c("margin-left", "calc(5% - 10px)"));
        assertEquals("calc(0% + 10px)", c("min-width", "calc(10px + 5% - 5%)"), "係数が 0 でも両方の項を書く");
        assertEquals("calc(25% - 5px)", c("width", "calc((50% - 10px) / 2)"), "数で割れば各項を割る");
        assertEquals("calc(-5% + 8px)", c("margin-left", "calc(10px - (5% + 2px))"), "引く和は各項の符号を反転する");
        assertEquals("calc(-10% - 5px)", c("margin-left", "calc(-1 * (10% + 5px))"));
        assertEquals("10", c("z-index", "calc(100px / 10px)"), "同じ単位の量の商は数");
        assertEquals("90deg", c("rotate", "calc(0.25turn)"));
        assertEquals("0.5s", c("transition-duration", "calc(250ms * 2)"));
        assertEquals("translateX(30px)", c("transform", "translateX(calc(10px + 20px))"), "関数の中の数式も簡約する");
        assertEquals("3px", c("width", "round(2.6px, 1px)"));
    }

    @Test
    void nonNegativePropertiesClampResolvedValuesOnly() {
        assertEquals("0px", c("column-gap", "calc(10px - 20px)"));
        assertEquals("-10px", c("margin-left", "calc(10px - 20px)"), "負を取るプロパティはそのまま");
        assertEquals("calc(5% - 10px)", c("width", "calc(5% - 10px)"), "値の決まらない式は丸めない");
    }

    @Test
    void unresolvableExpressionsAreLeftAsWritten() {
        assertEquals("calc(1em + 1px)", c("width", "calc(1em + 1px)"), "相対の単位（算出値に残らないはず）は簡約しない");
        assertEquals("round(1.5em, 1px)", c("width", "round(1.5em, 1px)"), "相対の単位を仮の基準で数にしない");
        assertEquals("calc(infinity * 1px)", c("width", "calc(infinity * 1px)"));
        assertEquals("calc(1px * 1px)", c("width", "calc(1px * 1px)"), "型の合わない式");
        assertEquals("red", c("color", "red"));
    }
}
