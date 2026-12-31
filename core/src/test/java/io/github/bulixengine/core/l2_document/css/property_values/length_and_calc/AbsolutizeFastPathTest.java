package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Milestone 2: 算出時の単位換算・currentcolor 置換の前判定（字句解析を避ける近道）が、近道なしの結果を取りこぼさない。 */
class AbsolutizeFastPathTest {

    private static boolean hasDimensionToken(String v) {
        for (CssSyntax.ComponentValue c : CssSyntax.parseComponentValues(v)) {
            if (containsDimension(c)) return true;
        }
        return false;
    }

    private static boolean containsDimension(CssSyntax.ComponentValue c) {
        if (c instanceof CssSyntax.Preserved p) return p.token().type() == CssSyntax.Type.DIMENSION;
        java.util.List<CssSyntax.ComponentValue> inner = c instanceof CssSyntax.Function f ? f.args() : ((CssSyntax.Block) c).body();
        for (CssSyntax.ComponentValue x : inner) if (containsDimension(x)) return true;
        return false;
    }

    @Test
    void noDimensionTokenWhenFastPathSaysNo() {
        String alphabet = "0123456789.%-+_ ,/()#abcdeEpxmv\"'\\ あ";
        Random rnd = new Random(20261115);
        int negatives = 0;
        for (int k = 0; k < 30000; k++) {
            int n = 1 + rnd.nextInt(10);
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < n; j++) b.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
            String v = b.toString();
            if (!UnitText.mayContainDimension(v)) {
                negatives++;
                assertFalse(hasDimensionToken(v), "近道が「寸法なし」と言ったのに寸法トークンがある: " + v);
            }
        }
        assertTrue(negatives > 1000, "近道が効く入力が十分にある");
    }

    @Test
    void knownValues() {
        for (String v : new String[]{"block", "red", "#fff", "0", "12", "50%", "1 2 3", "none", "rgb(1,2,3)"}) {
            assertFalse(UnitText.mayContainDimension(v), v);
        }
        for (String v : new String[]{"12px", "1.5em", "calc(1px + 2em)", "10vw 5px", "1e3px", "translate(5deg)", "0.5s"}) {
            assertTrue(UnitText.mayContainDimension(v), v);
        }
        var m = new UnitBasis(800, 600, 10f, 16f, 12f, 16f, Float.NaN, Float.NaN, null, false, false);
        assertEquals("block", UnitText.absolutizeUnits(ParsedValue.parse("block"), m).text());
        assertEquals("20px", UnitText.absolutizeUnits(ParsedValue.parse("2em"), m).text());
    }

    /**
     * BX-240B: 解析のときに宣言ごとに呼ぶ「算出で px へ置き換える単位があるか」の字句を作らない走査が、字句解析による基準と同じ答えを返す
     * （単位・識別子・数値・文字列・url()・#名前・注釈・関数の断片をつないだ乱数の値）。
     */
    @Test
    void replacedUnitScanAgreesWithTheTokenizer() {
        String[] parts = {"1", "0", "-2", "+.5", "1.5", "1e3", "2E-1", "12", "px", "em", "rem", "vw", "dvh", "cqw", "cqi", "ch", "ex",
                "pt", "in", "cm", "q", "Q", "deg", "s", "ms", "fr", "%", "x", "e", "e5", "-", "--x", "_a", "a1", "abc", " ", ",", "/",
                "(", ")", "calc(", "var(--a", "url(", "url(a1em.png)", "url( \"b2em\" )", "#1e2em", "#fff", "\"3em\"", "'4cm'",
                "/* 5em */", ".", "+", "*", "!"};
        Random rnd = new Random(20261202);
        int positives = 0;
        for (int k = 0; k < 60000; k++) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0, n = 1 + rnd.nextInt(7); i < n; i++) sb.append(parts[rnd.nextInt(parts.length)]);
            String v = sb.toString();
            boolean expected = UnitText.hasAbsolutizableUnitByTokens(v);
            assertEquals(expected, UnitText.hasAbsolutizableUnit(v), v);
            if (expected) positives++;
        }
        assertTrue(positives > 1000, "置き換える単位を持つ値が少ない: " + positives);
    }
}
