package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.ParsedSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.SheetRef;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.TestSheets;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** BX-409: 1 枚ずつ解析した CSS を重ねて文書のシートを組む（{@code SheetAssembly}）。算出値での照合は {@code StylesheetsChromeParityTest}。 */
class SheetAssemblyTest {
    private static final MediaEnvironment ENV = MediaEnvironment.of(800, 600);

    private static ParsedSheet author(String name, String css) {
        return CssParser.sheet(css, name, CascadeOrigin.AUTHOR);
    }

    private static StyleRule rule(StyleSheet sheet, String selector) {
        List<StyleRule> found = sheet.rules().stream().filter(r -> r.selector.equals(selector)).toList();
        assertEquals(1, found.size(), selector);
        return found.getFirst();
    }

    @Test
    void everyRuleKnowsItsSheet() {
        StyleSheet sheet = TestSheets.assembly(ENV, Map.of("css/base/b.css", ".b{top:0}")::get)
                .add(CssParser.sheet(".ua{top:0}", null, CascadeOrigin.USER_AGENT), null, -1)
                .add(author(null, ".style{top:0}"), null, 0)
                .add(author("css/a.css", "@import 'base/b.css'; .a{top:0}"), null, 1).build();
        assertNull(rule(sheet, ".ua").from());
        assertEquals(new SheetRef(null, 0), rule(sheet, ".style").from());
        assertEquals(new SheetRef("css/a.css", 1), rule(sheet, ".a").from());
        assertEquals(new SheetRef("css/base/b.css", 1), rule(sheet, ".b").from(), "@import で読んだ規則は、読んだ先の名前と、読んだ側の番号");
    }

    @Test
    void fontFilesCountFromTheirSheetAndFollowItsMedia() {
        List<String> seen = new ArrayList<>();
        EngineContext.runWith(new EngineContext(EngineContext.global().host().base(b -> b.withFontFaceRules(seen::add))), () -> {
            TestSheets.assembly(ENV, Map.of("css/f/b.css", "@font-face{font-family:B;src:url(b.woff2)}")::get)
                    .add(author("css/a.css", "@import 'f/b.css'; @font-face{font-family:A;src:local(x), url('../a.woff2') format(\"woff2\")}"), null, 0)
                    .add(author(null, "@font-face{font-family:P;src:url(p.woff2)}"), "print", 1)
                    .add(author(null, "@media (max-width: 10px){@font-face{font-family:N;src:url(n.woff2)}} @font-face{font-family:S;src:url(s.woff2)}"), "screen", 2).build();
        });
        assertEquals(List.of("@font-face{font-family:B;src:url(css/f/b.woff2)}\n@font-face{font-family:A;src:local(x), url(\"a.woff2\") format(\"woff2\")}\n"
                + "@font-face{font-family:S;src:url(s.woff2)}"), seen, "1 度の組み立てで 1 度だけ渡す");
    }

    @Test
    void namedRulesOfLaterSheetsWin() {
        StyleSheet sheet = TestSheets.assembly(ENV, Map.of("i.css", "@keyframes k{from{top:0}} @counter-style c{system:cyclic;symbols:a}")::get)
                .add(author(null, "@import 'i.css'; @keyframes k{from{top:1px}}"), null, 0)
                .add(author(null, "@counter-style c{system:cyclic;symbols:b}"), null, 1).build();
        assertEquals("1px", sheet.keyframes.get("k").blocks().getFirst().declarations().get("top"));
        assertEquals(CssParser.parse("@counter-style c{system:cyclic;symbols:b}", 800).counterStyles, sheet.counterStyles);
    }

    @Test
    void layersOfTheWholeListAreOrderedByFirstMention() {
        Map<String, String> files = Map.of("i.css", ".x{top:0} @layer in{.y{top:0}}");
        StyleSheet sheet = TestSheets.assembly(ENV, files::get)
                .add(author(null, "@layer one; @import 'i.css' layer(two); @layer three;"), null, 0)
                .add(author(null, "@layer three{.a{top:0}} @layer one{.b{top:0}} .free{top:0}"), null, 1).build();
        assertEquals(List.of(".b", ".y", ".x", ".a", ".free"), sheet.rules().stream().map(r -> r.selector).toList());
        assertEquals(List.of("two", "in"), rule(sheet, ".y").layer);
    }

    @Test
    void layersWithoutANameAreNeverShared() {
        ParsedSheet twice = author("a.css", "@layer{.x{top:0}} @layer{.y{top:0}}");
        StyleSheet sheet = TestSheets.assembly(ENV, name -> "@layer{.i{top:0}}")
                .add(twice, null, 0).add(twice, null, 1)
                .add(author(null, "@import 'i.css' layer; @import 'i.css' layer;"), null, 2).build();
        assertEquals(6, sheet.rules().stream().map(r -> r.layer).distinct().count());
        assertEquals(List.of(".x", ".y", ".x", ".y", ".i", ".i"), sheet.rules().stream().map(r -> r.selector).toList());
    }

    @Test
    void importsInARingAndImportsWithoutEndStop() {
        Map<String, String> ring = new HashMap<>(Map.of("css/b.css", "@import 'a.css'; .b{top:0}", "css/a.css", "@import 'b.css'; .a{top:0}"));
        StyleSheet sheet = TestSheets.assembly(ENV, ring::get).add(author("css/a.css", ring.get("css/a.css")), null, 0).build();
        assertEquals(List.of(".b", ".a"), sheet.rules().stream().map(r -> r.selector).toList());

        int[] asked = {0};
        StyleSheet deep = TestSheets.assembly(ENV, name -> {
            asked[0]++;
            return "@import 'x/" + asked[0] + ".css'; .d{top:0}";
        }).add(author(null, "@import '0.css';"), null, 0).build();
        assertTrue(asked[0] < 20 && deep.rules().size() < 20, asked[0] + " 枚");
    }

    /** 変数の中の名前を数える CSS だけが違う規則は、別の規則（差し替えたときに解き直す）。 */
    @Test
    void sameTextUnderAnotherFolderIsAnotherRuleOnlyWhenNamesWait() {
        String css = ".v{background-image:var(--x)} .p{color:red}";
        StyleSheet a = TestSheets.assembly(ENV, n -> null).add(author("css/a.css", css), null, 0).build();
        StyleSheet b = TestSheets.assembly(ENV, n -> null).add(author("other/a.css", css), null, 0).build();
        assertEquals("css/a.css", rule(a, ".v").compiled().base);
        assertEquals("other/a.css", rule(b, ".v").compiled().base);
        assertNull(rule(a, ".p").compiled().base);
    }
}
