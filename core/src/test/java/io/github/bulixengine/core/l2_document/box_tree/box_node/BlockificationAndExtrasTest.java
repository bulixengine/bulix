package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxExtras;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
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
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-312C: flex・grid の項目のブロック化（CSS Display 3 §2.7）・{@code display: contents} の中のリスト項目の番号・希少な入力の
 * {@link BoxExtras}。
 *
 * <p>ブロック化の前は、項目の種類を自分の算出値だけで決めていたので、{@code display: table-cell} の項目は匿名の表 1 つに包まれて
 * 1 つの項目になり、インラインの項目は直交フローの根にも {@code ::first-line} の容器にもならなかった。番号は親の子の並びだけを数え、
 * {@code display: contents} の中の項目を contents の要素が 1 から数え直していた（1, 1, 2, 2）。どちらもこのテストで再現した。</p>
 */
class BlockificationAndExtrasTest {
    private static final float EPS = 0.02f;
    private static final String HEAD = "<html><head><style>body{margin:0;font-size:16px;line-height:20px} ul,ol{margin:0}</style></head><body>";

    private static SpikeView view(String body) {
        return new SpikeView(HEAD + body + "</body></html>", 800, 600);
    }

    /** {@code id} の要素の外側のマーカーの文字（無ければ null）。 */
    private static String marker(LayoutFragment root, String id) {
        LayoutFragment li = InlineTextTest.frag(root, id);
        assertNotNull(li, id);
        if (li.oof == null) return null;
        for (PlacedFragment p : li.oof) {
            if (p.frag().box.pseudo != BoxNode.Pseudo.MARKER) continue;
            StringBuilder sb = new StringBuilder();
            for (LineFragment l : p.frag().lines) for (LinePiece pc : l.pieces()) sb.append(pc.string());
            return sb.toString();
        }
        return null;
    }

    private static List<String> markers(LayoutFragment root, String... ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) out.add(marker(root, id));
        return out;
    }

    /** 箱の木（DOM の子の並び）から節 {@code node} の箱を探す。 */
    private static BoxNode box(BoxNode b, HtmlNode node) {
        if (b.node == node && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode hit = box(b.children.get(i), node);
            if (hit != null) return hit;
        }
        return null;
    }

    private static BoxNode box(SpikeView v, String id) {
        BoxNode b = box(v.boxRoot(), v.byId(id));
        assertNotNull(b, id);
        return b;
    }

    // ---- display: contents の中の番号 ----

    @Test
    void itemsInsideDisplayContentsContinueTheListNumbering() {
        LayoutFragment r = view("<ol><li id=a>a</li><div style='display:contents'><li id=b>b</li><li id=c>c</li></div><li id=d>d</li></ol>"
                + "<ol reversed><li id=e>e</li><div style='display:contents'><li id=f>f</li><li id=g>g</li></div></ol>"
                + "<ol start=7><div style='display:contents'><div style='display:contents'><li id=h>h</li></div></div><li id=i>i</li></ol>"
                + "<ol><div style='display:contents'><li id=j>j</li><li id=k>k</li></div></ol>")
                .frame();
        assertEquals(List.of("1. ", "2. ", "3. ", "4. "), markers(r, "a", "b", "c", "d"));
        assertEquals(List.of("3. ", "2. ", "1. "), markers(r, "e", "f", "g")); // reversed の既定の最初の値は contents の中の項目も数える
        assertEquals(List.of("7. ", "8. "), markers(r, "h", "i"));
        assertEquals(List.of("1. ", "2. "), markers(r, "j", "k")); // 項目が全て contents の中でも親が数える
    }

    @Test
    void editingItemsInsideContentsRenumbersLikeAFreshBuild() {
        SpikeView v = view("<ol id=l><li id=a>a</li><div id=w style='display:contents'><li id=b>b</li><li id=c>c</li></div><li id=d>d</li></ol>");
        v.frame();
        HtmlElement e = HtmlElement.create("li");
        e.setAttribute("id", "n");
        e.updateTextContent("new");
        v.byId("w").insertBefore(e, v.byId("b"));
        LayoutFragment inc = v.frame();
        assertEquals(List.of("1. ", "2. ", "3. ", "4. ", "5. "), markers(inc, "a", "n", "b", "c", "d"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        ((HtmlElement) v.byId("c")).setAttribute("value", "10"); // contents の中の項目の value は後ろの項目の番号を動かす
        inc = v.frame();
        assertEquals(List.of("10. ", "11. "), markers(inc, "c", "d"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        ((HtmlElement) v.byId("w")).setAttribute("style", "display:block"); // contents をやめても、間に一覧が無いので同じ番号の続き（BX-345 ㉑）
        inc = v.frame();
        assertEquals(List.of("1. ", "2. ", "3. ", "10. ", "11. "), markers(inc, "a", "n", "b", "c", "d"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        ((HtmlElement) v.byId("w")).setAttribute("style", "contain:style"); // 中の番号は外と分かれる（CSS Containment 3 §4.4）
        inc = v.frame();
        assertEquals(List.of("1. ", "1. ", "2. ", "10. ", "2. "), markers(inc, "a", "n", "b", "c", "d"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
    }

    // ---- flex・grid の項目のブロック化 ----

    @Test
    void tableInternalFlexItemsAreBlockifiedIntoSeparateItems() {
        LayoutFragment r = view("<div style='display:flex;justify-content:space-between;width:300px'>"
                + "<div id=a style='display:table-cell'>a</div><div id=b style='display:table-cell'>b</div></div>"
                + "<div style='display:grid;grid-template-columns:100px 100px'>"
                + "<span id=c style='display:table-row'>c</span><span id=d style='display:table-caption'>d</span></div>").frame();
        float[] a = SpikeView.find(r, "a"), b = SpikeView.find(r, "b");
        assertEquals(0, a[0], EPS);
        assertEquals(300 - b[2], b[0], EPS, "2 つの項目（匿名の表 1 つに包まない）");
        assertEquals(100, SpikeView.find(r, "c")[2], EPS, "グリッドの項目はトラックへ伸びるブロック");
        assertEquals(100, SpikeView.find(r, "d")[0], EPS);
    }

    @Test
    void inlineFlexItemsBecomeBlockContainers() {
        SpikeView v = view("<style>#fl::first-line{font-size:40px}</style>"
                + "<div style='display:flex;width:300px'><span id=v style='writing-mode:vertical-rl;height:100px'>vert</span></div>"
                + "<div style='display:flex'><span id=fl>first</span><img id=im style='width:10px;height:10px'>"
                + "<span id=it style='display:inline-table'>t</span><span id=ig style='display:inline-grid'>g</span></div>");
        LayoutFragment r = v.frame();
        assertEquals(20, SpikeView.find(r, "v")[2], EPS, "縦書きの項目は直交フローの根（1 列の幅が行の高さ）");
        assertNotNull(box(v, "fl").firstLine(), "::first-line の容器");
        LinePiece first = InlineTextTest.frag(r, "fl").lines[0].pieces()[0];
        float at16 = io.github.bulixengine.core.l1_base.text.text_types.FontFace.FALLBACK.advance("first", first.text().style.facts.fontStyle);
        assertEquals(at16 * 40 / 16, first.width(), 0.5f, "1 行目は ::first-line の 40px で測る");
        assertEquals(BoxKind.BLOCK, box(v, "fl").kind);
        assertEquals(BoxKind.BLOCK, box(v, "im").kind, "置換要素もブロック水準");
        assertEquals(BoxKind.TABLE, box(v, "it").kind);
        assertEquals(BoxKind.GRID, box(v, "ig").kind);
    }

    @Test
    void childrenOfContentsAndPseudoElementsOfTheContainerAreItems() {
        SpikeView v = view("<style>#f::before{content:'x';display:inline-flex} #f::after{content:'y'}</style>"
                + "<div id=f style='display:flex'><div style='display:contents'><span id=s>s</span>"
                + "<div style='display:contents'><span id=t style='display:inline-block'>t</span></div></div></div>"
                + "<div style='display:contents'><span id=out>out</span></div>");
        v.frame();
        assertEquals(BoxKind.BLOCK, box(v, "s").kind);
        assertEquals(BoxKind.BLOCK, box(v, "t").kind);
        assertEquals(BoxKind.INLINE, box(v, "out").kind, "flex・grid の外の contents の子はそのまま");
        BoxNode f = box(v, "f");
        assertEquals(BoxKind.FLEX, f.pseudoChild(BoxNode.Pseudo.BEFORE).kind);
        assertEquals(BoxKind.BLOCK, f.pseudoChild(BoxNode.Pseudo.AFTER).kind);
    }

    @Test
    void togglingTheContainerDisplayReblockifiesLikeAFreshBuild() {
        SpikeView v = view("<div id=c style='width:300px'><span id=a style='width:50px'>a</span>"
                + "<div style='display:contents'><span id=b style='display:table-cell'>b</span></div> text</div><p>tail</p>");
        v.frame();
        assertEquals(BoxKind.INLINE, box(v, "a").kind);
        for (String st : new String[]{"display:flex;width:300px", "display:block;width:300px", "display:inline-grid;width:300px",
                "display:contents", "display:flex;justify-content:flex-end;width:300px"}) {
            ((HtmlElement) v.byId("c")).setAttribute("style", st);
            List<String> inc = SpikeView.dump(v.frame());
            assertEquals(SpikeView.dump(v.scratch()), inc, st);
            boolean items = !st.startsWith("display:block") && !st.startsWith("display:contents");
            assertEquals(items ? BoxKind.BLOCK : BoxKind.INLINE, box(v, "a").kind, st);
            assertEquals(items ? BoxKind.BLOCK : BoxKind.TABLE_CELL, box(v, "b").kind, st);
        }
    }

    // ---- BoxExtras ----

    @Test
    void boxesWithoutRareInputsShareTheEmptyExtras() {
        SpikeView v = view("<div id=d><p id=p>text <b id=b>bold</b></p></div><ul><li id=li>x</li></ul>"
                + "<table><tr><td id=td colspan=2>c</td></tr></table><img id=im src='data:,' width=4 height=4>");
        v.frame();
        for (String id : new String[]{"d", "p", "b"}) assertSame(BoxExtras.NONE, box(v, id).extras, id);
        assertNotNull(box(v, "li").marker());
        assertEquals(2, box(v, "td").span() & 0xFFFF);
        assertNotNull(box(v, "im").replaced());
        BoxExtras li = box(v, "li").extras, td = box(v, "td").extras;
        ((HtmlElement) v.byId("d")).setAttribute("class", "x"); // 他の節の変化では前回の値をそのまま使う
        v.frame();
        assertSame(li, box(v, "li").extras);
        assertSame(td, box(v, "td").extras);
        ((HtmlElement) v.byId("td")).setAttribute("colspan", "3");
        LayoutFragment inc = v.frame();
        assertNotSame(td, box(v, "td").extras);
        assertEquals(3, box(v, "td").span() & 0xFFFF);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        assertTrue(box(v, "li").ordinal() == Integer.MIN_VALUE && box(v, "li").marker().extras == BoxExtras.NONE,
                "番号に依らないマーカー（disc）は番号を持たない");
    }
}
