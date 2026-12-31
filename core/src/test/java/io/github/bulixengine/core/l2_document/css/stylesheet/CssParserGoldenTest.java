package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.StyleResolver;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.Specificity;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;

public class CssParserGoldenTest {

    /** 値を要素の基準で px にし（算出の段）、割合の基準 {@code pct} で解く（後の段）。 */
    private static float dim(String value, float pct, float vw, float vh, float font, float rootFont) {
        return LengthResolver.compile(LengthUnits.computed(value, UnitBasis.of(vw, vh, font, rootFont))).resolve(pct);
    }

    @Test
    public void testParseDim() {
        // 各種単位が現状どのようにピクセル値へ変換されているかの固定
        assertEquals(50, dim("50px", 100, 1920, 1080, 16, 16));
        assertEquals(50, dim("50%", 100, 1920, 1080, 16, 16));

        // vh, vw はビューポート基準
        assertEquals(192, dim("10vw", 100, 1920, 1080, 16, 16));
        assertEquals(108, dim("10vh", 100, 1920, 1080, 16, 16));

        // 失敗時フォールバック (0)
        assertEquals(0, dim("invalid", 100, 1920, 1080, 16, 16));
        assertEquals(0, dim("auto", 100, 1920, 1080, 16, 16));
    }

    @Test
    public void testEmIsElementRelativeAndRemIsRootRelative() {
        // フェーズ2: em は要素のフォントサイズ、rem はルートのフォントサイズを基準にする
        assertEquals(40, dim("2em", 100, 1920, 1080, 20.0f, 16.0f));
        assertEquals(32, dim("2rem", 100, 1920, 1080, 20.0f, 16.0f));

    }

    @Test
    public void testCalcAndClamp() {
        assertEquals(60, dim("calc(100% - 40px)", 100, 1920, 1080, 16, 16));
        assertEquals(50, dim("clamp(10px, 100%, 50px)", 200, 1920, 1080, 16, 16));
        assertEquals(10, dim("clamp(10px, 100%, 50px)", 5, 1920, 1080, 16, 16));
    }

    @Test
    public void testColorParsing() {
        // ARGB形式での出力の固定
        assertEquals(0xFFFF0000, ColorParser.parseColor("#ff0000")); // 赤
        assertEquals(0xFFFFFFFF, ColorParser.parseColor("#fff"));    // 白 (短縮)
        assertEquals(0x8000FF00, ColorParser.parseColor("rgba(0, 255, 0, 0.5)")); // 半透明 (0.5 * 255 = 127.5 は 128。ブラウザと同じく丸める)
        assertEquals(0x00000000, ColorParser.parseColor("transparent"));
    }

    @Test
    public void testMarginAndPaddingShorthandAreExpanded() {
        // LayoutBox はロングハンド (margin-top 等) しか読まないため、
        // 算出スタイルの時点で 4 辺に展開されていなければならない
        Map<String, String> raw = new HashMap<>();
        raw.put("margin", "1px 2px 3px 4px");
        raw.put("padding", "5px");

        ComputedStyle s = StyleResolver.finalizeComputedStyle(raw, null, null);
        Style st = s.typed();

        assertEquals(1, st.boxPx(st.box.marginTop, 100));
        assertEquals(2, st.boxPx(st.box.marginRight, 100));
        assertEquals(3, st.boxPx(st.box.marginBottom, 100));
        assertEquals(4, st.boxPx(st.box.marginLeft, 100));

        assertEquals(5, st.boxPx(st.box.paddingTop, 100));
        assertEquals(5, st.boxPx(st.box.paddingRight, 100));
        assertEquals(5, st.boxPx(st.box.paddingBottom, 100));
        assertEquals(5, st.boxPx(st.box.paddingLeft, 100));
    }

    @Test
    public void testLonghandWinsOverShorthand() {
        // 宣言の順に重なる: 後に書いたロングハンドが前のショートハンドに勝つ
        Map<String, String> raw = new LinkedHashMap<>();
        raw.put("margin", "10px");
        raw.put("margin-left", "99px");

        ComputedStyle s = StyleResolver.finalizeComputedStyle(raw, null, null);
        Style st = s.typed();

        assertEquals(99, st.boxPx(st.box.marginLeft, 100));
        assertEquals(10, st.boxPx(st.box.marginTop, 100));
    }

    @Test
    public void testMarginAutoSurvivesShorthandExpansion() {
        // "margin: 0 auto" による中央寄せが効くこと
        Map<String, String> raw = new HashMap<>();
        raw.put("margin", "0 auto");

        ComputedStyle s = StyleResolver.finalizeComputedStyle(raw, null, null);

        assertEquals("auto", s.get("margin-left"));
        assertEquals("auto", s.get("margin-right"));
        assertEquals("0px", s.get("margin-top"));
    }

    @Test
    public void testGapShorthandIsExpandedToBothAxes() {
        Map<String, String> one = new HashMap<>();
        one.put("gap", "8px");
        ComputedStyle s1 = StyleResolver.finalizeComputedStyle(one, null, null);
        assertEquals("8px", s1.get("row-gap"));
        assertEquals("8px", s1.get("column-gap"));

        // gap: <row-gap> <column-gap>
        Map<String, String> two = new HashMap<>();
        two.put("gap", "4px 12px");
        ComputedStyle s2 = StyleResolver.finalizeComputedStyle(two, null, null);
        assertEquals("4px", s2.get("row-gap"));
        assertEquals("12px", s2.get("column-gap"));
    }

    @Test
    public void testGapLonghandsAndGridAliases() {
        Map<String, String> longhand = new LinkedHashMap<>();
        longhand.put("gap", "8px");
        longhand.put("column-gap", "20px");
        ComputedStyle s = StyleResolver.finalizeComputedStyle(longhand, null, null);
        assertEquals("8px", s.get("row-gap"));
        assertEquals("20px", s.get("column-gap"), "ロングハンドがショートハンドより優先される");

        Map<String, String> grid = new HashMap<>();
        grid.put("grid-gap", "6px 10px");
        ComputedStyle g = StyleResolver.finalizeComputedStyle(grid, null, null);
        assertEquals("6px", g.get("row-gap"));
        assertEquals("10px", g.get("column-gap"));
    }

    @Test
    public void testSpecificityAndCascade() {
        String css = ".btn { color: blue; } #submit { color: red; } div { color: green; }";
        StyleSheet sheet = CssParser.parse(css, 1920);

        // 詳細度によるソート結果の固定
        // 期待される順序: div (低) -> .btn -> #submit (高)
        assertEquals("div", sheet.rules().get(0).selector);
        assertEquals(".btn", sheet.rules().get(1).selector);
        assertEquals("#submit", sheet.rules().get(2).selector);
    }

    @Test
    public void testSpecificityTupleOrdering() {
        // 文字数カウントではなく (id, class, type) タプルで比較されること
        Specificity id = Specificity.calculate("#a", CascadeOrigin.AUTHOR);
        Specificity cls = Specificity.calculate(".averylongclassname.another", CascadeOrigin.AUTHOR);
        Specificity type = Specificity.calculate("div span p", CascadeOrigin.AUTHOR);

        assertTrue(cls.compareTo(id) < 0, "クラスはIDより弱い");
        assertTrue(type.compareTo(cls) < 0, "型セレクタはクラスより弱い");

        // オリジンは他のどの成分よりも優先される（UA の #id より作者の型セレクタが強い）
        Specificity uaId = Specificity.calculate("#a", CascadeOrigin.USER_AGENT);
        Specificity authorType = Specificity.calculate("div", CascadeOrigin.AUTHOR);
        assertTrue(uaId.compareTo(authorType) < 0, "オリジンが最優先");

        // !important はオリジンよりさらに強い
        Specificity important = Specificity.calculate("div", CascadeOrigin.USER_AGENT).withImportant(true);
        assertTrue(Specificity.calculate("#a", CascadeOrigin.INLINE).compareTo(important) < 0,
                "!important が最優先");
    }

    @Test
    public void testMediaQueryIsAndNotOr() {
        String css = "@media (min-width: 500px) and (max-width: 1000px) { .x { color: red; } }";

        // 範囲内なのでルールが掛かる
        assertEquals(1, CssParser.parse(css, 800).activeRuleCount());

        // 下限割れ・上限超えでは両方とも外れる（OR ではなく AND で評価される）。規則自体はシートに残る
        assertEquals(0, CssParser.parse(css, 400).activeRuleCount());
        assertEquals(0, CssParser.parse(css, 1200).activeRuleCount());
        assertEquals(1, CssParser.parse(css, 400).rules().size());
    }
}
