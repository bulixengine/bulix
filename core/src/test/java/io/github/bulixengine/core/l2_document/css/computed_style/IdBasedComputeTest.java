package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssExprs;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 算出値（{@code ValueComputer.compute}。添字で引く {@link StyleTable} の上で動く）とショートハンドの展開を、仕様の規則から書いた
 * 期待値で見る: CSS 全体のキーワード（CSS Cascade 5 §7.3）、相対単位の絶対化（CSS Values 4 §6）、{@code currentcolor}、
 * 線の太さのキーワードと線の種類 none（CSS Backgrounds 3 §4.3）。
 */
class IdBasedComputeTest {
    private static final Map<String, String> PARENT = Map.of(
            "color", "red", "font-size", "20px", "line-height", "30px", "margin-top", "7px", "text-align", "center");

    /** 親の font-size 20px・rem 16px・ビューポート 800×600 で算出する。 */
    private static Map<String, String> compute(String... kv) {
        Map<String, String> src = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) src.put(kv[i], kv[i + 1]);
        StyleTable table = StyleTable.fromMap(src);
        ValueComputer.compute(table, new ValueComputer.Context(PARENT, 20f, 16f, 800, 600));
        return table.toMap();
    }

    @Test
    void cssWideKeywordsTakeTheParentOrTheInitialValue() {
        assertEquals("center", compute("text-align", "inherit").get("text-align"));
        assertEquals("7px", compute("margin-top", "inherit").get("margin-top"), "継承しないプロパティも inherit なら親の値");
        assertEquals("0", compute("margin-top", "initial").get("margin-top"));
        assertEquals("center", compute("text-align", " UNSET ").get("text-align"), "継承するプロパティの unset は inherit");
        assertEquals("0", compute("margin-top", "unset").get("margin-top"), "継承しないプロパティの unset は initial");
        assertEquals("visible", compute("overflow-x", "revert").get("overflow-x"), "作者の層しか無いので revert は unset");
    }

    @Test
    void relativeUnitsBecomeAbsolutePixels() {
        Map<String, String> c = compute("width", "2em", "height", "10vw", "padding-left", "1.5rem", "margin-top", "calc(1em + 2px)");
        assertEquals("40px", c.get("width"), "em は自分の font-size（宣言が無いので親の 20px）");
        assertEquals("80px", c.get("height"), "ビューポートの単位も算出で px（大きさが変わったら、使った宣言を持つ要素を解き直す。BX-399A）");
        assertEquals("24px", c.get("padding-left"));
        String calc = c.get("margin-top"); // 数式の中の em も絶対化する（字句の簡約は見ない。今は calc(20px + 2px)）
        assertFalse(calc.contains("em"), calc);
        CssExprs.Builder b = new CssExprs.Builder();
        assertEquals(22f, CssLength.resolve(CssLength.parse(calc, b), b.build(), 0f), 1e-4f, calc);
        Map<String, String> own = compute("font-size", "1.5em", "width", "2em");
        assertEquals("30px", own.get("font-size"), "font-size の em は親の font-size");
        assertEquals("60px", own.get("width"), "他のプロパティの em は自分の font-size");
        assertEquals("50%", compute("width", "50%").get("width"), "% は算出値のまま残す");
        assertEquals("27px", compute("font-size", "18px", "line-height", "150%").get("line-height"), "line-height の % は算出で px");
        assertEquals("1.4", compute("line-height", "1.4").get("line-height"), "数の line-height は数のまま継承する");
        assertEquals("--x", compute("--a", "--x").get("--a"));
        assertEquals("2em", compute("--a", "2em").get("--a"), "カスタムプロパティは解かない");
    }

    @Test
    void currentColorOnColorIsTheParentColor() {
        assertEquals("#ff0000", compute("color", "currentcolor").get("color"));
        assertEquals("#ff0000", compute("color", "CurrentColor").get("color"));
    }

    @Test
    void lineWidthsFollowTheirStyle() {
        Map<String, String> c = compute("border-top-style", "solid", "border-right-style", "solid", "border-right-width", "thin",
                "border-bottom-style", "solid", "border-bottom-width", " THICK ", "border-left-style", "none", "border-left-width", "5px",
                "outline-style", "hidden", "outline-width", "4px");
        assertEquals("3px", c.get("border-top-width"), "線があって太さの宣言が無ければ medium");
        assertEquals("1px", c.get("border-right-width"));
        assertEquals("5px", c.get("border-bottom-width"));
        assertEquals("0", c.get("border-left-width"), "線の種類が none なら太さは 0");
        assertEquals("0", c.get("outline-width"));
    }

    /**
     * 横書きの箱の高さの内在サイズの語は算出値に残る（CSS Sizing 3 §3.2 の算出値は指定のまま。WPT css-sizing/parsing/*-height-computed）。
     * 以前は auto・none に書き換えていて、上下の inset の間いっぱいに伸びる auto と、伸びない内在サイズ（{@code fit-content} の絶対配置の
     * 箱）をレイアウトが見分けられなかった（BX-344）。
     */
    @Test
    void intrinsicKeywordsOnHeightsStayInTheComputedValue() {
        Map<String, String> c = compute("height", "min-content", "min-height", "fit-content", "max-height", "max-content");
        assertEquals("min-content", c.get("height"));
        assertEquals("fit-content", c.get("min-height"));
        assertEquals("max-content", c.get("max-height"));
    }

    /**
     * 展開器を持つショートハンドは全て展開の順に載っている（載っていないショートハンドは展開されず、宣言ごと黙って捨てられる。
     * {@code -webkit-appearance: none} が効かなかった。BX-259 ② で {@code -webkit-app-region} を足して見つけた）。
     */
    @Test
    void everyExpandingShorthandIsInTheExpansionOrder() {
        List<String> missing = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.isShorthand() && p.expander() != null && !PropertyRegistry.expansionOrder().contains(p.name())) missing.add(p.name());
        }
        assertEquals(List.of(), missing, "PropertyRegistry.EXPANSION_ORDER へ足す");
        for (String[] alias : new String[][] {{"-webkit-appearance", "appearance", "none"}, {"-webkit-app-region", "app-region", "drag"}}) {
            StyleTable table = new StyleTable();
            table.put(alias[0], alias[2]);
            assertEquals(alias[2], table.toMap().get(alias[1]), alias[0] + " は " + alias[1] + " の別名");
        }
    }

    /** 解析のときの展開（BX-240B）: ショートハンドそのものは表に残さず、省いた成分は初期値、CSS 全体のキーワードは全成分へ。 */
    @Test
    void parseTimeExpansionWritesTheLonghands() {
        StyleTable margin = new StyleTable();
        margin.put("margin", "1px 2px 3px");
        assertEquals(Map.of("margin-top", "1px", "margin-right", "2px", "margin-bottom", "3px", "margin-left", "2px"), margin.toMap());

        StyleTable inherit = new StyleTable();
        inherit.put("padding", "inherit");
        assertEquals(Map.of("padding-top", "inherit", "padding-right", "inherit", "padding-bottom", "inherit", "padding-left", "inherit"),
                inherit.toMap());

        StyleTable invalid = new StyleTable();
        invalid.put("margin", "1px 2px 3px 4px 5px");
        assertEquals(Map.of(), invalid.toMap(), "読めない値は宣言ごと捨てる");
    }
}
