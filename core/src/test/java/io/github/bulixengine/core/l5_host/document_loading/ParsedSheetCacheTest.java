package io.github.bulixengine.core.l5_host.document_loading;

import io.github.bulixengine.chrome_comparison.layout_and_text.FidelityDumper;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.chrome_comparison.layout_and_text.FidelityDumper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.ParsedSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.document_object.PageSheet;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 解析した CSS の控え（{@link SheetLoader#build}。BX-409 で、頁の CSS 全部で 1 つから 1 枚ずつにした。比較の基準は、控えを捨てた直後の 1 回目）が、
 * 毎回解析する場合と同じシート・同じ描画を返し、同じ控えから組んだシートどうしが互いに影響しないこと。
 */
class ParsedSheetCacheTest {

    /** シートの中身を、規則の順・詳細度・宣言・状態・メディア・レイヤーまで文字列にする。 */
    private static String dump(StyleSheet sheet) {
        StringBuilder sb = new StringBuilder();
        for (StyleSheet.StyleRule r : sheet.rules()) {
            sb.append(r.selector).append('|').append(r.specificity).append('|').append(r.properties)
                    .append('|').append(r.stateMask)
                    .append(r.isBefore).append(r.isAfter).append('|').append(r.pseudoElement)
                    .append('|').append(r.layer).append('|').append(r.mediaQueries).append(r.mediaActive)
                    .append('|').append(r.containerQueries).append('|').append(r.parsedSelector().text())
                    .append('|').append(sheet.layers.rankOf(r.layer)).append('\n');
        }
        sb.append("kf=").append(sheet.keyframes.keySet()).append(" cs=").append(sheet.counterStyles.keySet())
                .append(" reg=").append(sheet.registeredProperties.keySet())
                .append(" env=").append(sheet.mediaEnvironment()).append(" layersEmpty=").append(sheet.layers.isEmpty());
        return sb.toString();
    }

    private static final String CSS = """
            @layer base, theme;
            @layer base { a { color: red } }
            @layer theme { a { color: blue } }
            @media (min-width: 500px) { .wide { width: 500px } }
            @media (max-width: 300px) { .narrow { width: 100px } }
            .a:hover, .b::before { content: "x"; color: #123 }
            li::marker { color: green }
            input::placeholder { color: gray }
            @keyframes spin { from { opacity: 0 } to { opacity: 1 } }
            @property --x { syntax: '<length>'; inherits: false; initial-value: 0px }
            @counter-style dots { system: cyclic; symbols: '*' }
            :root { --c: 1 }
            """;

    private static StyleSheet build(String css, int w, int h) {
        return SheetLoader.build(SheetLoader.userCss(), List.of(PageSheet.of(css)), CssParser.MediaEnvironment.of(w, h));
    }

    @Test
    void cachedSheetsHaveTheSameContentAsFreshlyParsedOnes() {
        for (int[] vp : new int[][]{{320, 200}, {800, 600}, {200, 200}}) {
            ParsedSheet.forgetAll();
            assertEquals(dump(build(CSS, vp[0], vp[1])), dump(build(CSS, vp[0], vp[1])), "控えから @" + vp[0]);
        }
    }

    /** 1 枚を変えると、その 1 枚だけを解析し直す（ほかの規則は、同じ解析の結果を持つ）。 */
    @Test
    void changingOneSheetKeepsTheOthersParsed() {
        PageSheet big = PageSheet.of(CSS), small = PageSheet.of(".s { color: red }"), changed = PageSheet.of(".s { color: blue }");
        CssParser.MediaEnvironment env = CssParser.MediaEnvironment.of(800, 600);
        StyleSheet a = SheetLoader.build("", List.of(big, small), env), b = SheetLoader.build("", List.of(big, changed), env);
        assertEquals(a.rules().size(), b.rules().size());
        for (int i = 0; i < a.rules().size(); i++) {
            StyleSheet.StyleRule x = a.rules().get(i), y = b.rules().get(i);
            assertNotSame(x, y);
            if (x.selector.equals(".s")) assertNotSame(x.parsedSelector(), y.parsedSelector());
            else assertSame(x.parsedSelector(), y.parsedSelector(), x.selector);
        }
    }

    @Test
    void sheetsFromTheSameParsedCssAreIndependent() {
        StyleSheet b = build(CSS, 800, 600);
        StyleSheet c = build(CSS, 800, 600);
        assertNotSame(b.rules().get(0), c.rules().get(0));
        assertNotSame(b.rules(), c.rules(), "規則の集合を共有しない（規則ごとのメディアの有効・無効を持つ）");
        String before = dump(c);
        // b を書き換える: メディア環境の変更、層の追加（規則の集合と宣言は不変。BX-285）
        b.updateMediaEnvironment(CssParser.MediaEnvironment.of(100, 100));
        b.layers.declare(List.of("extra"));
        assertEquals(before, dump(c), "別のシートは変わらない");
        assertEquals(before, dump(build(CSS, 800, 600)), "控えも変わらない");
    }

    @Test
    void ruleSetsAndDeclarationsCannotBeEditedInPlace() {
        StyleSheet a = build(CSS, 800, 600);
        StyleSheet.StyleRule first = a.rules().get(0);
        assertThrows(UnsupportedOperationException.class, () -> a.rules().list().remove(0), "規則の並びは不変（BX-285）");
        assertThrows(UnsupportedOperationException.class, () -> first.properties.put("margin", "1px"), "宣言は不変（BX-285）");
    }

    @Test
    void fontFaceRulesAreHandedOverOnEveryBuild() {
        List<String> seen = new ArrayList<>();
        // 受け手は文脈の差し込み口（BX-337）。このスレッドの間だけ受け手を持つ文脈にする
        var ctx = new io.github.bulixengine.core.l5_host.engine_context.EngineContext(
                io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().host().base(b -> b.withFontFaceRules(seen::add)));
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.runWith(ctx, () -> {
            String css = "@font-face { font-family: X; src: url(x.ttf) } p { color: red }";
            build(css, 320, 200);
            build(css, 320, 200);
        });
        assertEquals(2, seen.size(), "@font-face は、シートを組むたびに受け手へ渡る（控えで飛ばさない）");
    }

    private static List<TestItem> render(String html, int w, int h, boolean cache) {
        if (!cache) ParsedSheet.forgetAll(); // 捨てた直後の 1 回目は、全ての CSS を解析し直した結果
        StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        return new ArrayList<>(TestItems.of(v.ui()));
    }

    @Test
    void renderingIsIdenticalOnTheFidelityCorpus() {
        int cases = 0;
        for (String name : FidelityDumper.caseNames()) {
            String html = FidelityDumper.caseHtml(name);
            for (int[] vp : new int[][]{{320, 200}, {800, 600}}) {
                List<TestItem> expected = render(html, vp[0], vp[1], false);
                render(html, vp[0], vp[1], true); // 控えを作る
                List<TestItem> actual = render(html, vp[0], vp[1], true); // 控えから描く
                assertEquals(expected.size(), actual.size(), name + ": 項目の数");
                for (int i = 0; i < expected.size(); i++) assertEquals(expected.get(i), actual.get(i), name + ": 項目 " + i);
            }
            cases++;
        }
        assertTrue(cases > 100, "コーパスが読めている: " + cases);
    }
}
