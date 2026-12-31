package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** SVG の要素へスタイルシートの規則を当てる（提示属性 &lt; スタイルシート &lt; style 属性）。 */
class SvgStyleCascadeTest {

    private static Pixmap draw(String svg) {
        SvgImage img = SvgImage.parse(svg);
        assertNotNull(img);
        return img.rasterize(20, 20, 0xFF000000, null, null);
    }

    private static int center(Pixmap p) {
        return p.getStraight(10, 10);
    }

    private static final String RECT = "<rect id='r' class='c' width='20' height='20'";

    @Test
    void classRuleInsideSvgStyleElement() {
        assertEquals(0xFFFF0000, center(draw("<svg width='20' height='20'><style>.c{fill:#f00}</style>" + RECT + "/></svg>")));
    }

    @Test
    void typeSelectorAndInheritanceThroughGroup() {
        // g の fill は子へ継承される
        assertEquals(0xFF00FF00, center(draw("<svg width='20' height='20'><style>g{fill:#0f0}</style><g>" + RECT + "/></g></svg>")));
    }

    @Test
    void stylesheetBeatsPresentationAttributeButNotStyleAttribute() {
        String css = "<style>.c{fill:#0000ff}</style>";
        assertEquals(0xFF0000FF, center(draw("<svg width='20' height='20'>" + css + RECT + " fill='#ff0000'/></svg>")));
        assertEquals(0xFFFFFF00, center(draw("<svg width='20' height='20'>" + css + RECT + " fill='#ff0000' style='fill:#ffff00'/></svg>")));
    }

    @Test
    void specificityAndOrderDecideBetweenRules() {
        // id は class より強い。同じ詳細度なら後の規則
        assertEquals(0xFF00FF00, center(draw("<svg width='20' height='20'><style>#r{fill:#0f0}.c{fill:#f00}</style>" + RECT + "/></svg>")));
        assertEquals(0xFF0000FF, center(draw("<svg width='20' height='20'><style>.c{fill:#f00}.c{fill:#00f}</style>" + RECT + "/></svg>")));
    }

    /** 閉じ忘れた {@code <style>} は、次の {@code <style>} を巻き込まない（BX-409。以前は 1 本の字句につないだ）。 */
    @Test
    void everyStyleElementIsItsOwnSheet() {
        for (String open : new String[] {".x{fill:#f00", "/* open", "@media all{.x{fill:#f00}", ".x{fill:url(a"}) {
            assertEquals(0xFF00FF00, center(draw("<svg width='20' height='20'><style>" + open + "</style><style>.c{fill:#0f0}</style>" + RECT + "/></svg>")), open);
        }
        assertEquals(0xFF000000, center(draw("<svg width='20' height='20'><style media='print'>.c{fill:#0f0}</style>" + RECT + "/></svg>")));
    }

    @Test
    void importantRuleBeatsPresentationAttribute() {
        assertEquals(0xFF00FF00, center(draw("<svg width='20' height='20'><style>rect{fill:#0f0!important}</style>" + RECT + " fill='#f00'/></svg>")));
    }

    @Test
    void descendantSelectorAndCurrentColor() {
        Pixmap p = draw("<svg width='20' height='20'><style>g.on rect{fill:currentColor;color:#f0f}</style><g class='on'>" + RECT + "/></g></svg>");
        assertEquals(0xFFFF00FF, center(p));
        Pixmap off = draw("<svg width='20' height='20'><style>g.on rect{fill:#f0f}</style><g class='off'>" + RECT + "/></g></svg>");
        assertEquals(0xFF000000, center(off), "一致しない規則は当たらない（既定は黒）");
    }

    @Test
    void strokeAndOpacityPropertiesFromRules() {
        Pixmap p = draw("<svg width='20' height='20'><style>.c{fill:none;stroke:#f00;stroke-width:4}</style>" + RECT + "/></svg>");
        assertEquals(0xFFFF0000, p.getStraight(1, 10));
        assertEquals(0, center(p), "fill: none");
    }

    @Test
    void displayNoneFromRuleHidesElement() {
        assertEquals(0, center(draw("<svg width='20' height='20'><style>.c{display:none}</style>" + RECT + "/></svg>")));
    }

    @Test
    void stateAndPseudoRulesAreIgnored() {
        Pixmap p = draw("<svg width='20' height='20'><style>.c:hover{fill:#f00}.c::before{fill:#f00}</style>" + RECT + " fill='#0f0'/></svg>");
        assertEquals(0xFF00FF00, center(p));
    }

    @Test
    void externalSheetAppliesToInlineTree() {
        HtmlNode tree = HtmlParser.parse("<svg width='20' height='20'>" + RECT + "/></svg>");
        HtmlNode svg = find(tree, "svg");
        StyleSheet sheet = CssParser.parse("svg .c{fill:#0ff}", 800);
        assertEquals(0xFF00FFFF, SvgRenderer.render(svg, 20, 20, 0xFF000000, null, sheet).getStraight(10, 10));
        assertEquals(0xFF000000, SvgRenderer.render(svg, 20, 20, 0xFF000000, null, null).getStraight(10, 10));
    }

    @Test
    void signatureChangesWhenTheSheetChangesTheResult() {
        HtmlNode svg = find(HtmlParser.parse("<div class='dark'><svg width='20' height='20'>" + RECT + "/></svg></div>"), "svg");
        long none = SvgSnapshot.copyOf(svg, null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null).signature();
        long a = SvgSnapshot.copyOf(svg, CssParser.parse(".c{fill:#f00}", 800), () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null).signature();
        long b = SvgSnapshot.copyOf(svg, CssParser.parse(".c{fill:#00f}", 800), () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null).signature();
        assertNotEquals(none, a);
        assertNotEquals(a, b);
        assertEquals(a, SvgSnapshot.copyOf(svg, CssParser.parse(".c{fill:#f00}", 800), () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null).signature(), "同じ規則なら同じ署名");
        // 規則が当たらない要素なら署名は変わらない（無関係な規則でキャッシュを無効にしない）
        assertEquals(none, SvgSnapshot.copyOf(svg, CssParser.parse(".other{fill:#00f}", 800), () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null).signature());
    }

    private static HtmlNode find(HtmlNode n, String tag) {
        if (tag.equals(n.tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode h = find(c, tag);
            if (h != null) return h;
        }
        return null;
    }
}
