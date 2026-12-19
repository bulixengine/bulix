package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2b-1: リスト項目の {@code ::marker}（{@code MarkerBoxes}・{@link OutsideMarker}）と閉じた {@code details}。
 * 外側のマーカーは項目の border-box の行の始めの側の外（ltr は右の余白の端が項目の左端、rtl は左の余白の端が項目の右端）に最初の行の
 * ベースラインで揃え、内側のマーカーは行の先頭の原子。
 * 番号は兄弟の順に依るので、子の並びが変わったら数え直し、増分の結果が最初から作った結果と同じであること。
 * 期待値は同じ書体（ヘッドレスの {@link FontFace#FALLBACK}）の {@code advance} から求める。
 */
class ListMarkerTest {
    private static final float EPS = 0.02f;
    private static final String HEAD = "<html><head><style>body{margin:0;font-size:16px;line-height:20px} ul,ol{margin:0}</style></head><body>";

    private static SpikeView view(String body) {
        return new SpikeView(HEAD + body + "</body></html>", 800, 600);
    }

    /** {@code id} の項目の外側のマーカーの置いた断片（無ければ null）。 */
    private static PlacedFragment outside(LayoutFragment root, String id) {
        LayoutFragment li = InlineTextTest.frag(root, id);
        assertNotNull(li, id);
        if (li.oof == null) return null;
        for (PlacedFragment p : li.oof) if (p.frag().box.pseudo == BoxNode.Pseudo.MARKER) return p;
        return null;
    }

    private static String text(LayoutFragment marker) {
        StringBuilder sb = new StringBuilder();
        for (LineFragment l : marker.lines) for (LineFragment.Piece p : l.pieces()) sb.append(p.string());
        return sb.toString();
    }

    private static List<String> markers(LayoutFragment root, String... ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            PlacedFragment p = outside(root, id);
            out.add(p == null ? null : text(p.frag()));
        }
        return out;
    }

    @Test
    void outsideMarkerSitsLeftOfTheItemOnTheFirstBaseline() {
        LayoutFragment r = view("<ul style='padding-left:40px'><li id=a>first line</li></ul>").frame();
        PlacedFragment m = outside(r, "a");
        assertNotNull(m);
        FontStyle fs = InlineTextTest.frag(r, "a").box.style.facts.fontStyle;
        assertEquals("• ", text(m.frag()));
        assertEquals(FontFace.FALLBACK.advance("• ", fs), m.frag().width, EPS);
        assertEquals(-m.frag().width, m.x(), EPS); // 右の端が項目の左端
        assertEquals(0, m.y(), EPS); // 同じ書体・行の高さなのでベースラインが揃うと上端も揃う
        assertEquals(20, InlineTextTest.frag(r, "a").height, EPS); // マーカーは項目の高さに寄与しない
    }

    @Test
    void outsideMarkerSitsOnTheInlineStartSideOfARightToLeftItem() {
        // rtl の項目の行の始めは右: マーカーの左の端が項目の右端に接する（M8-16 ⑩。css-lists/list-style-type-string-005a ほか）
        LayoutFragment r = view("<ul dir=rtl style='padding-right:40px;width:200px'><li id=a>first line</li>"
                + "<li id=b style='list-style-type:\"ab\"'>x</li></ul>").frame();
        LayoutFragment li = InlineTextTest.frag(r, "a");
        PlacedFragment m = outside(r, "a");
        assertNotNull(m);
        assertEquals(li.width, m.x(), EPS);
        assertEquals(0, m.y(), EPS);
        PlacedFragment s = outside(r, "b");
        assertNotNull(s);
        assertEquals("ab", text(s.frag()));
        assertEquals(InlineTextTest.frag(r, "b").width, s.x(), EPS);
    }

    @Test
    void anEmptyItemTakesTheMarkersLineAsItsHeightAndBaseline() {
        // 行の無い項目はマーカーの行を高さとベースラインにする（Blink・Gecko と同じ。M8-16 ⑭。CSS2/lists の *-applies-to-012・-014）
        LayoutFragment r = view("<ul style='padding-left:40px'><li id=a></li><li id=b>x</li></ul>"
                + "<div id=ib style='display:inline-block;list-style:square;margin-left:40px'><span id=c style='display:list-item'></span></div>").frame();
        LayoutFragment a = InlineTextTest.frag(r, "a"), b = InlineTextTest.frag(r, "b");
        assertEquals(b.height, a.height, EPS, "空の項目は 1 行の高さ（文字のある項目と同じ）");
        assertEquals(b.firstBaseline, a.firstBaseline, EPS, "ベースラインはマーカーの行のベースライン");
        PlacedFragment m = outside(r, "a");
        assertNotNull(m);
        assertEquals(0, m.y(), EPS);
        LayoutFragment ib = InlineTextTest.frag(r, "ib");
        assertEquals(b.height, ib.height, EPS, "空の項目を持つ inline-block もマーカーの行の高さ");
        assertEquals(b.firstBaseline, ib.lastBaseline, EPS, "inline-block のベースラインはマーカーの行のベースライン");
        LayoutFragment tall = InlineTextTest.frag(view("<ul><li id=t><div style='height:50px'></div></li></ul>").frame(), "t");
        assertEquals(50, tall.height, EPS, "中身がマーカーより高ければ中身の高さのまま");
    }

    @Test
    void theAuthorsMarkerRuleOverridesTheUaWhiteSpaceAndTextTransform() {
        // UA の ::marker の white-space: pre・text-transform: none は作者の宣言より弱い（CSS Lists 3 付録 A。M8-16 ⑯。以前は作者の値を上書きした。
        // WPT css-pseudo の marker-text-transform-uppercase・marker-hyphens）
        LayoutFragment r = view("<style>#u::marker{text-transform:uppercase} #w::marker{white-space:normal}</style>"
                + "<ol style='list-style-type:lower-roman;padding-left:40px'><li id=u>x</li><li id=p>y</li></ol>"
                + "<ul style='padding-left:40px;list-style-type:\"aa bb\"'><li id=w style='width:0'>z</li><li id=n style='width:0'>z</li></ul>").frame();
        assertEquals(List.of("I. ", "ii. "), markers(r, "u", "p"));
        assertEquals(2, outside(r, "w").frag().lines.length, "作者の white-space: normal で折り返す");
        assertEquals(1, outside(r, "n").frag().lines.length, "規則の無い項目は UA の pre のまま");
    }

    @Test
    void anEmptyItemsMarkerLineAvoidsFloats() {
        // 行の無い項目のマーカーの行も float を避ける（Blink と同じ。M8-16 ⑭。CSS2/lists の *-applies-to-017）
        LayoutFragment r = view("<div style='float:left;width:96px;height:96px'></div>"
                + "<div id=e style='display:list-item;list-style:square'></div>").frame();
        PlacedFragment e = outside(r, "e");
        LayoutFragment ref = view("<div id=f style='display:list-item;list-style:square;margin-left:96px'>&nbsp;</div>").frame();
        PlacedFragment f = outside(ref, "f");
        assertNotNull(e);
        assertNotNull(f);
        assertEquals(96 + f.x(), e.x(), EPS, "float の右の端が行の始め");
    }

    @Test
    void theMarkersOwnDirectionDoesNotMoveItsBox() {
        // 向きは項目の direction で決める（css-lists/marker-direction-does-not-move-box）
        LayoutFragment r = view("<style>#a::marker{direction:rtl} #b::marker{direction:ltr}</style>"
                + "<ul style='padding-left:40px'><li id=a>x</li></ul><ul dir=rtl style='padding-right:40px'><li id=b>y</li></ul>").frame();
        PlacedFragment a = outside(r, "a"), b = outside(r, "b");
        assertNotNull(a);
        assertNotNull(b);
        assertEquals(-a.frag().width, a.x(), EPS);
        assertEquals(InlineTextTest.frag(r, "b").width, b.x(), EPS);
    }

    @Test
    void insideMarkerIsTheFirstAtomOfTheLine() {
        LayoutFragment r = view("<ul style='padding-left:0;list-style-position:inside'><li id=a>x</li></ul>").frame();
        LayoutFragment li = InlineTextTest.frag(r, "a");
        assertNull(outside(r, "a"));
        FontStyle fs = li.box.style.facts.fontStyle;
        LineFragment l = li.lines[0];
        assertEquals(1, l.atoms().length);
        assertEquals(0, l.atoms()[0].x(), EPS);
        assertEquals(FontFace.FALLBACK.advance("• ", fs), l.pieces()[0].x(), EPS); // 文字はマーカーの後ろ
    }

    @Test
    void orderedListNumbersFollowStartReversedAndValue() {
        LayoutFragment r = view("<ol><li id=a>a<li id=b>b<li id=c value=10>c<li id=d>d</ol>"
                + "<ol start=5 reversed><li id=e>e<li id=f>f</ol><ol reversed><li id=g>g<li id=h>h<li id=i>i</ol>").frame();
        assertEquals(List.of("1. ", "2. ", "10. ", "11. "), markers(r, "a", "b", "c", "d"));
        assertEquals(List.of("5. ", "4. "), markers(r, "e", "f"));
        assertEquals(List.of("3. ", "2. ", "1. "), markers(r, "g", "h", "i"));
    }

    /**
     * 番号を数える箱とマーカーを持つ箱は同じ判定（{@code display} が {@code list-item} を含む。M6a-7 A2 で 1 か所にした）: 通常の要素と
     * {@code display} を書かない要素は数えずマーカーも持たず、{@code display: list-item} にした {@code div} は数えてマーカーを持つ。
     * {@code display} だけを切り替えても、番号とマーカーの有無が最初から作った結果と一致する。
     */
    @Test
    void numberingAndMarkersUseTheSameListItemTest() {
        SpikeView v = view("<ol><li id=a>a</li><div id=x>x</div><x-item id=y>y</x-item>"
                + "<div id=b style='display:list-item'>b</div><li id=c>c</li></ol>");
        LayoutFragment r = v.frame();
        assertEquals(java.util.Arrays.asList("1. ", null, "2. ", "3. "), markers(r, "a", "x", "b", "c"));
        ((HtmlElement) v.byId("b")).setAttribute("style", "display:block");
        ((HtmlElement) v.byId("x")).setAttribute("style", "display:list-item");
        r = v.frame();
        assertEquals(java.util.Arrays.asList("1. ", "2. ", null, "3. "), markers(r, "a", "x", "b", "c"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(r));
    }

    @Test
    void insertingAnItemRenumbersTheFollowingItemsLikeAFreshBuild() {
        StringBuilder sb = new StringBuilder("<ol id=l>");
        for (int i = 0; i < 80; i++) sb.append("<li id=i").append(i).append(">item ").append(i).append("</li>");
        SpikeView v = view(sb.append("</ol>").toString());
        v.frame();
        HtmlNode list = v.byId("l");
        HtmlElement e = new HtmlElement("li");
        e.updateTextContent("new");
        list.insertBefore(e, v.byId("i3"));
        LayoutFragment inc = v.frame();
        assertEquals(List.of("3. ", "5. ", "6. ", "81. "), markers(inc, "i2", "i3", "i4", "i79")); // 新しい項目が 4
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        list.removeChild(v.byId("i0"));
        ((HtmlElement) list).setAttribute("start", "7");
        inc = v.frame();
        assertEquals(List.of("8. ", "86. "), markers(inc, "i2", "i79"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
    }

    @Test
    void closedDetailsShowsOnlyTheSummaryWithADisclosureMarker() {
        SpikeView v = view("<details id=d><summary id=s>sum</summary><div id=c style='height:30px'>body</div></details>");
        LayoutFragment r = v.frame();
        assertNull(InlineTextTest.frag(r, "c"));
        assertEquals(20, InlineTextTest.frag(r, "d").height, EPS);
        LineFragment l = InlineTextTest.frag(r, "s").lines[0];
        assertEquals(1, l.atoms().length); // 内側の ▸ の原子
        ((HtmlElement) v.byId("d")).setAttribute("open", "");
        r = v.frame();
        assertNotNull(InlineTextTest.frag(r, "c"));
        assertEquals(50, InlineTextTest.frag(r, "d").height, EPS);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(r));
        assertTrue(text(InlineTextTest.frag(r, "s").lines[0].atoms()[0].frag()).startsWith("▾"));
    }
}
