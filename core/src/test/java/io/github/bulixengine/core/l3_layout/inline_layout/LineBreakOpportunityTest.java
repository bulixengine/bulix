package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineBreakingTest;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-345 ⑰: 折り返しの機会の不整合。
 *
 * <ul>
 *   <li>ゼロ幅の空白（ZW）・単語結合子（WJ）を箱の中身から除いていたので、UAX #14 の LB8（ZW の後ろで割れる）・LB11（WJ の前後で割らない）が
 *       効かなかった（WPT css-text/line-breaking-001〜008 ほか）。</li>
 *   <li>要素の境目の機会を後ろの節の {@code white-space} で決めていた。CSS Text 3 §5.1 は 2 字の最も近い共通の祖先の値（line-breaking-009・011、
 *       break-boundary-2-chars-001）。</li>
 *   <li>{@code overflow-wrap: anywhere} の min-content が要素の境目で割れなかった（overflow-wrap-min-content-size-003・007）。</li>
 *   <li>{@code word-wrap} を {@code overflow-wrap} の別名として読まなかった（word-wrap-001・002）。</li>
 *   <li>タブの間隔が {@code word-spacing} を含まず、保った空白の片の中の {@code word-spacing} を描かなかった（tab-size-spacing-003）。</li>
 * </ul>
 *
 * <p>書体は代替のビットマップ書体（{@code monospace}。期待値は字の幅 {@code ch} の倍数で書く）。</p>
 */
class LineBreakOpportunityTest {
    private static SpikeView view(String body) {
        return new SpikeView("<html><body style='margin:0;font:20px/1 monospace'>" + body + "</body></html>", 800, 600);
    }

    private static LayoutFragment frag(SpikeView v, String id) {
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        return f;
    }

    private static List<String> lines(String body) {
        return InlineBreakingTest.lines(frag(view(body), "p"));
    }

    /** 1 字の幅（代替の書体は等幅）。 */
    private static float ch() {
        return frag(view("<span id=p style='display:inline-block'>X</span>"), "p").width;
    }

    @Test
    void zeroWidthSpaceIsABreakOpportunity() {
        assertEquals(List.of("X\u200B", "X"), lines("<div id=p style='width:1ch'>X&#x200B;X</div>"));
        // 空白を保つ型でも ZW の後ろは機会。描かず幅 0 なので 1 行目は X だけの幅
        assertEquals(List.of("X\u200B", "X"), lines("<div id=p style='width:1ch;white-space:pre-wrap'>X&#x200B;X</div>"));
    }

    @Test
    void wordJoinerForbidsABreakAroundIt() {
        assertEquals(List.of("a-\u2060b"), lines("<div id=p style='width:1ch'>a-&#x2060;b</div>"));
        assertEquals(List.of("a-", "b"), lines("<div id=p style='width:1ch'>a-b</div>"), "WJ が無ければハイフンの後ろで割れる");
    }

    @Test
    void theZeroWidthCharactersHaveNoAdvance() {
        float w = ch();
        LayoutFragment p = frag(view("<span id=p style='display:inline-block'>X&#x200B;X&#x2060;X&#xFEFF;X</span>"), "p");
        assertEquals(4 * w, p.width, 0.1f);
    }

    /** CSS Text 3 §5.1: 境目の機会は 2 字の最も近い共通の祖先の white-space が決める（後ろの節の値ではない）。 */
    @Test
    void theCommonAncestorsWhiteSpaceControlsABreakAtAnElementBoundary() {
        String pre = "<span style='white-space:pre'>";
        assertEquals(List.of("X\u200B", "X"), lines("<div id=p style='width:1ch'>" + pre + "X</span>&#x200B;" + pre + "X</span></div>"));
        assertEquals(List.of("X\u200B", "X"), lines("<div id=p style='width:1ch'>X&#x200B;" + pre + "X</span></div>"));
        // 共通の祖先が nowrap なら、中の要素が normal でも境目では割らない
        String normal = "<span style='white-space:normal'>";
        assertEquals(List.of("X\u200BX"), lines("<div id=p style='width:1ch;white-space:nowrap'>" + normal + "X\u200B</span>" + normal + "X</span></div>"));
    }

    /** 測る側（min-content）も同じ規則: 共通の祖先が割れるなら ZW の後ろの境目は塊を分ける。 */
    @Test
    void minContentUsesTheCommonAncestorAtElementBoundaries() {
        float w = ch();
        LayoutFragment p = frag(view("<div id=p style='width:min-content'><span style='white-space:pre'>XX</span>&#x200B;"
                + "<span style='white-space:pre'>XX</span></div>"), "p");
        assertEquals(2 * w, p.width, 0.1f);
    }

    /** overflow-wrap: anywhere の min-content は要素の境目でも書記素クラスタごとに割れる（CSS Text 3 §5.5）。 */
    @Test
    void overflowWrapAnywhereBreaksAtElementEdgesForMinContent() {
        float w = ch();
        LayoutFragment p = frag(view("<div id=p style='width:min-content;overflow-wrap:anywhere'><span>X</span><span>X</span><span>.</span></div>"), "p");
        assertEquals(w, p.width, 0.1f);
        assertEquals(3, p.lines.length);
        // 結合文字は前の要素の字から離さない
        LayoutFragment q = frag(view("<div id=p style='width:min-content;overflow-wrap:anywhere'><span>e</span><span>\u0301X</span></div>"), "p");
        assertEquals(List.of("e\u0301", "X"), InlineBreakingTest.lines(q));
    }

    /** word-wrap は overflow-wrap の旧い別名（CSS Text 3 §5.5）。 */
    @Test
    void wordWrapIsALegacyNameOfOverflowWrap() {
        assertEquals(List.of("XXXX", "XXXX", "XX"), lines("<div id=p style='width:4ch;word-wrap:break-word'>XXXXXXXXXX</div>"));
        assertEquals(List.of("XXXXXXXXXX"), lines("<div id=p style='width:4ch'>XXXXXXXXXX</div>"));
    }

    /** タブの間隔は word-spacing を含む空白の幅の倍数（CSS Text 3 §4.2）。 */
    @Test
    void theTabSizeCountsWordSpacing() {
        float one = width("1"), space = width("1 1") - 2 * one;
        // タブは行の頭から間隔の倍数の位置へ進む（"1" の後ろの最初の位置は間隔の 1 倍）
        assertEquals(3 * (space + 10) + one, width("1&#9;1", "word-spacing:10px;tab-size:3"), 0.1f);
        assertEquals(3 * space + one, width("1&#9;1", "tab-size:3"), 0.1f);
    }

    /** 空白を保つ inline-block の中身 {@code content} の幅。 */
    private static float width(String content, String... style) {
        return frag(view("<div id=p style='display:inline-block;white-space:pre;" + String.join(";", style) + "'>" + content + "</div>"), "p").width;
    }

    /** 保った空白の word-spacing は、語ごとの片に割って描く（1 つの命令の書体の送りでは描けない）。 */
    @Test
    void preservedWordSpacingIsDrawnBetweenTheWords() {
        List<TestItem> spaced = texts("word-spacing:20px", "1 2 1");
        assertEquals(3, spaced.size(), spaced.toString());
        // 語の頭の間は、word-spacing なしの片（同じ語を要素で割って描く）の幅に word-spacing を足した分
        List<TestItem> plain = texts("", "<span>1 </span><span>2 </span>1");
        assertEquals(3, plain.size(), plain.toString());
        assertEquals(plain.get(0).width() + 20, spaced.get(1).x() - spaced.get(0).x(), 1f);
        assertEquals(plain.get(1).width() + 20, spaced.get(2).x() - spaced.get(1).x(), 1f);
    }

    private static List<TestItem> texts(String style, String content) {
        String html = "<html><body style='margin:0;font:20px/1 monospace'><div style='white-space:pre;" + style + "'>" + content
                + "</div></body></html>";
        return TestBoxes.render(html, 400, 200).stream().filter(i -> i.type() == ElementType.TEXT).toList();
    }
}
