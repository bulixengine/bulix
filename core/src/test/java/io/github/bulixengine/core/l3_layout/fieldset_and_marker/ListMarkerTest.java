package io.github.bulixengine.core.l3_layout.fieldset_and_marker;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-181: リスト項目の {@code ::marker}（{@code MarkerBoxes}・{@code OutsideMarker}）と閉じた {@code details}。
 * 外側のマーカーは項目の border-box の行の始めの側の外（ltr は右の余白の端が項目の左端、rtl は左の余白の端が項目の右端）に最初の行の
 * ベースラインで揃え、内側のマーカーは行の先頭の原子。
 * 番号は兄弟の順に依るので、子の並びが変わったら数え直し、増分の結果が最初から作った結果と同じであること。
 * 期待値は同じ書体（ヘッドレスの {@link FallbackFontFace#INSTANCE}）の {@code advance} から求める。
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
        for (LineFragment l : marker.lines) for (LinePiece p : l.pieces()) sb.append(p.string());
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
        assertEquals(FallbackFontFace.INSTANCE.advance("• ", fs), m.frag().width, EPS);
        assertEquals(-m.frag().width, m.x(), EPS); // 右の端が項目の左端
        assertEquals(0, m.y(), EPS); // 同じ書体・行の高さなのでベースラインが揃うと上端も揃う
        assertEquals(20, InlineTextTest.frag(r, "a").height, EPS); // マーカーは項目の高さに寄与しない
    }

    @Test
    void outsideMarkerSitsOnTheInlineStartSideOfARightToLeftItem() {
        // rtl の項目の行の始めは右: マーカーの左の端が項目の右端に接する（BX-345 ⑩。css-lists/list-style-type-string-005a ほか）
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
        // 行の無い項目はマーカーの行を高さとベースラインにする（Blink・Gecko と同じ。BX-345 ⑭。CSS2/lists の *-applies-to-012・-014）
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
        // UA の ::marker の white-space: pre・text-transform: none は作者の宣言より弱い（CSS Lists 3 付録 A。BX-345 ⑯。以前は作者の値を上書きした。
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
        // 行の無い項目のマーカーの行も float を避ける（Blink と同じ。BX-345 ⑭。CSS2/lists の *-applies-to-017）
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
        assertEquals(FallbackFontFace.INSTANCE.advance("• ", fs), l.pieces()[0].x(), EPS); // 文字はマーカーの後ろ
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
     * 番号を数える箱とマーカーを持つ箱は同じ判定（{@code display} が {@code list-item} を含む。BX-357 A2 で 1 か所にした）: 通常の要素と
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
        HtmlElement e = HtmlElement.create("li");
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

    /** 項目の中の項目は、間に自分の一覧（{@code ol}・{@code ul}・{@code contain: style}）が無ければ同じ番号の続き（CSS Lists 3 §4.4。BX-345 ㉑）。 */
    @Test
    void itemsInsideItemsContinueTheSameNumbers() {
        SpikeView v = view("<ol><li id=a>a<section id=box><li id=b>b</li></section></li><div><section><li id=c>c</li></section></div>"
                + "<li id=d>d<ol><li id=e>e</li></ol></li><li id=f>f</li></ol>"
                + "<ol reversed><li id=g>g<section><li id=h>h</li></section></li><li id=i>i</li></ol>");
        assertEquals(List.of("1. ", "2. ", "3. ", "4. ", "1. ", "5. "), markers(v.frame(), "a", "b", "c", "d", "e", "f"));
        assertEquals(List.of("3. ", "2. ", "1. "), markers(v.frame(), "g", "h", "i"));
        HtmlElement li = HtmlElement.create("li");
        li.updateTextContent("new");
        v.byId("box").appendChild(li);
        LayoutFragment inc = v.frame();
        assertEquals(List.of("1. ", "2. ", "4. ", "5. ", "1. ", "6. "), markers(inc, "a", "b", "c", "d", "e", "f"), "中に足した項目が後ろの全てを進める");
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        ((HtmlElement) v.byId("box")).setAttribute("style", "contain:style");
        inc = v.frame();
        assertEquals(List.of("1. ", "1. ", "2. ", "3. "), markers(inc, "a", "b", "c", "d"), "contain: style の中の番号は外へ出ない");
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        v.byId("a").parent().removeChild(v.byId("a"));
        inc = v.frame();
        assertEquals(List.of("1. ", "2. ", "3. "), markers(inc, "c", "d", "f"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
    }

    /** {@code details} の中の項目も、外の一覧の番号の続き（開いているときだけ箱があり、数える）。 */
    @Test
    void itemsInsideOpenDetailsAreCounted() {
        SpikeView v = view("<ol><li id=a>a</li><details id=d><summary>s</summary><li id=b>b</li></details><li id=c>c</li></ol>");
        assertEquals(List.of("1. ", "2. "), markers(v.frame(), "a", "c"));
        ((HtmlElement) v.byId("d")).setAttribute("open", "");
        LayoutFragment inc = v.frame();
        assertEquals(List.of("1. ", "2. ", "3. "), markers(inc, "a", "b", "c"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
    }

    /** {@code ::before}・{@code ::after} も {@code display: list-item} ならマーカーを持ち、要素の項目と同じ番号で数える（BX-345 ㉑）。 */
    @Test
    void generatedListItemsHaveMarkers() {
        SpikeView v = view("<style>.x::before,.x::after{content:'c';display:list-item;list-style-type:decimal}</style><ol><li id=a>a</li><div id=x class=x>m</div><li id=b>b</li></ol>");
        LayoutFragment r = v.frame();
        List<String> found = new ArrayList<>();
        InlineTextTest.frag(r, "x").flow.forEach((c, x, y) -> {
            if (c.oof != null) for (PlacedFragment p : c.oof) if (p.frag().box.pseudo.marker()) found.add(text(p.frag()));
        });
        assertEquals(List.of("2. ", "3. "), found);
        assertEquals(List.of("1. ", "4. "), markers(r, "a", "b"));
        ((HtmlElement) v.byId("x")).setAttribute("class", "");
        assertEquals(List.of("1. ", "2. "), markers(v.frame(), "a", "b"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
    }

    /** UA の {@code ::marker} の規則（CSS Lists 3 付録 A）: 字の変換・空白・双方向の分離・数字の幅は項目から継がない（BX-345 ㉑）。 */
    @Test
    void theMarkerKeepsItsUaStyle() {
        LayoutFragment r = view("<ol style='list-style-type:lower-alpha;text-transform:uppercase;white-space:normal;padding-left:40px;text-indent:30px'><li id=a>x</li></ol>").frame();
        PlacedFragment m = outside(r, "a");
        assertNotNull(m);
        assertEquals("a. ", text(m.frag()));
        assertEquals(-m.frag().width, m.x(), EPS, "字下げは項目の行だけ");
        assertEquals("isolate", m.frag().box.style.cssProperty("unicode-bidi"));
        assertEquals("preserve", m.frag().box.style.cssProperty("white-space-collapse"));
        assertTrue(m.frag().box.style.cssProperty("font-variant").contains("tabular-nums"));
    }

    private static final String IMAGE = "url(data:image/svg+xml,%3Csvg%20xmlns%3D%27http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%27%20width%3D%2712%27%20height%3D%2730%27%2F%3E)";

    /** 画像のマーカーは後ろに 7px の余白を持ち、最初の行が高さに収める（行が子のブロックの中なら中身を下げる。Chrome 159 の実測。BX-345 ㉓）。 */
    @Test
    void anImageMarkerMakesRoomOnTheFirstLine() {
        SpikeView v = view("<ul id=u style='padding-left:40px'><li id=a>x</li><li id=b><p id=p style='margin:0'>x</p></li><li id=c></li><li id=t>x<br>y</li></ul>");
        v.frame();
        ((HtmlElement) v.byId("u")).setAttribute("style", "padding-left:40px;list-style-image:" + IMAGE);
        LayoutFragment r = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(r));
        float below = 20 - InlineTextTest.frag(view("<p id=q>x</p>").frame(), "q").firstBaseline; // 行のベースラインより下
        for (String id : new String[]{"a", "b", "c"}) {
            PlacedFragment m = outside(r, id);
            assertNotNull(m, id);
            assertEquals(-19, m.x(), EPS, "12px の画像と 7px の余白");
            assertEquals(0, m.y(), EPS, "項目の上へはみ出さない: " + id);
            assertEquals(30 + below, InlineTextTest.frag(r, id).height, EPS, id);
        }
        assertEquals(30 + below + 20, InlineTextTest.frag(r, "t").height, EPS, "2 行目は元の高さ");
    }

    /** {@code display: inline list-item} はマーカーで始まるインライン（いつも内側）で、行の中に割れる（BX-345 ㉓。以前はブロックになった）。 */
    @Test
    void anInlineListItemStartsWithItsMarker() {
        SpikeView v = view("<ol><li id=a>a</li></ol><p id=p style='width:300px'>x<span id=s style='display:inline list-item;list-style-type:\"* \"'>one two</span>y</p>");
        LayoutFragment r = v.frame();
        LineFragment l = InlineTextTest.frag(r, "p").lines[0];
        assertEquals(1, l.atoms().length);
        assertEquals("* ", text(l.atoms()[0].frag()));
        List<float[]> s = SpikeView.spans(r, "s");
        assertEquals(1, s.size());
        FontStyle fs = InlineTextTest.frag(r, "p").box.style.facts.fontStyle;
        assertEquals(FallbackFontFace.INSTANCE.advance("* one two", fs), s.get(0)[2], EPS);
        ((HtmlElement) v.byId("s")).setAttribute("style", "display:inline");
        assertEquals(0, InlineTextTest.frag(v.frame(), "p").lines[0].atoms().length);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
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
