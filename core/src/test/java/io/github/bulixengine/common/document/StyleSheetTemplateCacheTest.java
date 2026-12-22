package io.github.bulixengine.common.document;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.common.host.TestItems;
import io.github.bulixengine.common.view.FidelityDumper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.css.CssParser;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.common.view.TestItem;
import io.github.bulixengine.core.text.model.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 解析済みスタイルシートの雛形のキャッシュ（{@link SheetLoader#buildStyleSheet}。M3b-4.31 で切り替えを消し、比較の基準は雛形を使わない解析
 * {@code parseStyleSheet} か、雛形を捨てた直後の 1 回目）が、毎回解析する場合と
 * 同じシート・同じ描画を返し、写しどうしが互いに影響しないこと。
 */
class StyleSheetTemplateCacheTest {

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

    @Test
    void cachedSheetsHaveTheSameContentAsFreshlyParsedOnes() {
        for (int[] vp : new int[][]{{320, 200}, {800, 600}, {200, 200}}) {
            String fresh = dump(SheetLoader.parseStyleSheet(SheetLoader.userCss(null), CSS, vp[0], vp[1]));
            SheetLoader.clearSheetTemplates();
            String first = dump(SheetLoader.buildStyleSheet(CSS, vp[0], vp[1])); // 雛形を作る
            String second = dump(SheetLoader.buildStyleSheet(CSS, vp[0], vp[1])); // 雛形の写し
            assertEquals(fresh, first, "初回 @" + vp[0]);
            assertEquals(fresh, second, "写し @" + vp[0]);
        }
    }

    @Test
    void copiesAreIndependent() {
        StyleSheet a = SheetLoader.buildStyleSheet(CSS, 800, 600);
        StyleSheet b = SheetLoader.buildStyleSheet(CSS, 800, 600);
        StyleSheet c = SheetLoader.buildStyleSheet(CSS, 800, 600);
        assertNotSame(b.rules().get(0), c.rules().get(0));
        assertNotSame(b.rules(), c.rules(), "写しは規則の集合を共有しない（規則ごとのメディアの有効・無効を写しに持つ）");
        String before = dump(c);
        // b を書き換える: 規則の追加と並べ直し、メディア環境の変更、層の追加（規則の集合と宣言は不変で、書き換えは集合の差し替え。M3f-2）
        b.merge(CssParser.parse(".added { color: red }", 800));
        b.sortCascade();
        b.updateMediaEnvironment(CssParser.MediaEnvironment.of(100, 100));
        b.layers.declare(List.of("extra"));
        a.merge(CssParser.parse("@media (max-width: 10px) { .tiny { color: red } }", 800));
        assertEquals(before, dump(c), "別の写しは変わらない");
        assertEquals(before, dump(SheetLoader.buildStyleSheet(CSS, 800, 600)), "雛形も変わらない");
    }

    @Test
    void ruleSetsAndDeclarationsCannotBeEditedInPlace() {
        StyleSheet a = SheetLoader.buildStyleSheet(CSS, 800, 600);
        StyleSheet.StyleRule first = a.rules().get(0);
        assertThrows(UnsupportedOperationException.class, () -> a.rules().list().remove(0), "規則の並びは不変（M3f-2）");
        assertThrows(UnsupportedOperationException.class, () -> first.properties.put("margin", "1px"), "宣言は不変（M3f-2）");
    }

    @Test
    void fontFaceAndImportAreNeverCached() {
        List<String> seen = new ArrayList<>();
        // 受け手は文脈の差し込み口（M6a-0）。このスレッドの間だけ受け手を持つ文脈にする
        var ctx = new io.github.bulixengine.core.EngineContext(
                io.github.bulixengine.core.EngineContext.global().host().withFontFaceRules(seen::add));
        io.github.bulixengine.core.EngineContext.runWith(ctx, () -> {
            String css = "@font-face { font-family: X; src: url(x.ttf) } p { color: red }";
            SheetLoader.buildStyleSheet(css, 320, 200);
            SheetLoader.buildStyleSheet(css, 320, 200);
        });
        assertEquals(2, seen.size(), "@font-face は解析のたびに登録フックが呼ばれる（キャッシュで飛ばさない）");
    }

    private static List<TestItem> render(String html, int w, int h, boolean cache) {
        if (!cache) SheetLoader.clearSheetTemplates(); // 捨てた直後の 1 回目は解析し直した結果そのもの（雛形の写しではない）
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
                render(html, vp[0], vp[1], true); // 雛形を作る
                List<TestItem> actual = render(html, vp[0], vp[1], true); // 雛形の写しで描く
                assertEquals(expected.size(), actual.size(), name + ": 項目の数");
                for (int i = 0; i < expected.size(); i++) assertEquals(expected.get(i), actual.get(i), name + ": 項目 " + i);
            }
            cases++;
        }
        assertTrue(cases > 100, "コーパスが読めている: " + cases);
    }
}
