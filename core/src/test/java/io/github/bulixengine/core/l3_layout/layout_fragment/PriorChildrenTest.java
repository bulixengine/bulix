package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-335: 前回の子の断片を引く作業域 {@link PriorChildren}。
 *
 * <ul>
 *   <li>同じ鍵（節と疑似要素）の断片は出現順に渡し、一度渡した断片を二度渡さない（表の匿名の箱は持ち主の節を共有する）。</li>
 *   <li>グリッド・flex の項目と流れの外の箱の並びで、比べる回数（{@link LayoutCache.Stats#priorVisits}）が子の数に比例する。幅の変更
 *       （順序は不変）、先頭への挿入、先頭の削除、{@code order} で末尾を先頭へ、半分を逆順に、の 5 手。修正前のグリッドは項目ごとに先頭から
 *       探し（2,000 件で約 200 万回）、flex は位置の手がかりが外れると先頭から探した。</li>
 * </ul>
 */
class PriorChildrenTest {
    /** 子 1 個あたりの比べる回数の上限（順に当たれば 1、表を作れば作る分と引く分。2 回組む親の分も含む）。 */
    private static final int VISITS_PER_CHILD = 8;

    @Test
    void duplicateKeysAreHandedOutInOrderAndNeverTwice() {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font:12px monospace} .c{display:table-cell}</style></head><body>"
                + "<div id=b><span class=c>one</span><div>m</div><span class=c>two</span><div>x</div><span class=c>three</span></div></body></html>", 400, 200);
        LayoutFragment root = v.frame();
        BoxNode b = box(v.boxRoot, v.byId("b"));
        List<BoxNode> anon = new ArrayList<>();
        for (int i = 0, n = b.flow.size(); i < n; i++) if (b.flow.get(i).anonymousTableBox()) anon.add(b.flow.get(i));
        assertEquals(3, anon.size(), "持ち主の節を共有する匿名の表");
        LayoutFragment bf = frag(root, b);
        LayoutSession s = v.layout.session();

        // 順に引く: それぞれ自分の断片（同じ鍵でも出現順に 1 つずつ）
        PriorChildren p = PriorChildren.flow(bf, s);
        for (BoxNode a : anon) assertSame(a, PriorChildren.take(p, a).box);
        assertEquals(null, PriorChildren.take(p, anon.get(0)), "渡し終えた鍵は二度渡さない");

        // 順が崩れてから（表を引く道で）引いても、出現順に 1 つずつ渡し、重ねて渡さない
        p = PriorChildren.flow(bf, s);
        BoxNode mid = b.flow.get(1);
        assertSame(mid, PriorChildren.take(p, mid).box, "先に 2 番目の子を引く（順の手がかりが外れる）");
        List<LayoutFragment> got = new ArrayList<>();
        for (int i = 0; i < 4; i++) got.add(PriorChildren.take(p, anon.get(0)));
        assertSame(anon.get(0), got.get(0).box);
        assertSame(anon.get(1), got.get(1).box);
        assertSame(anon.get(2), got.get(2).box);
        assertEquals(null, got.get(3));

        // 順の道で当たった断片は、表を作った後も使用済み
        p = PriorChildren.flow(bf, s);
        assertSame(anon.get(0), PriorChildren.take(p, anon.get(0)).box);
        assertEquals(null, PriorChildren.take(p, box(v.boxRoot, v.doc.root)), "無い鍵で表を作る");
        assertSame(anon.get(1), PriorChildren.take(p, anon.get(0)).box, "順に当たった 1 つ目は渡さない");
        assertNotEquals(-1, p.find(anon.get(2)));
        assertEquals(-1, p.find(anon.get(2)));
    }

    private static final String GRID = "<html><head><style>body{margin:0;font:10px monospace} #g{display:grid;grid-template-columns:repeat(10,1fr);"
            + "grid-auto-rows:8px;width:380px} #g>div{overflow:hidden}</style></head><body><div id=g></div></body></html>";
    private static final String FLEX = "<html><head><style>body{margin:0;font:10px monospace} #g{display:flex;flex-wrap:wrap;width:380px}"
            + " #g>div{width:30px;height:8px;overflow:hidden}</style></head><body><div id=g></div></body></html>";
    private static final String OOF = "<html><head><style>body{margin:0;font:10px monospace} #g{position:relative;width:380px;height:300px}"
            + " #g>div{position:absolute;width:2px;height:2px}</style></head><body><div id=g></div></body></html>";

    @Test
    void gridItemVisitsGrowLinearly() { // grid も塊ごとの候補の表で引く（BX-354。PriorChildren を通らないので比べた回数は数えない）
        assertLinear(GRID, "grid", false);
    }

    @Test
    void flexItemVisitsGrowLinearly() { // flex は塊ごとの区画の候補の表で引く（BX-354。PriorChildren を通らないので比べた回数は数えない）
        assertLinear(FLEX, "flex", false);
    }

    @Test
    void outOfFlowVisitsGrowLinearly() {
        assertLinear(OOF, "oof", true);
    }

    private static void assertLinear(String html, String what, boolean viaPriorChildren) {
        int[] counts = {500, 1_000, 2_000};
        int[][] visits = new int[counts.length][];
        for (int c = 0; c < counts.length; c++) {
            int n = counts[c];
            SpikeView v = new SpikeView(html, 400, 300);
            HtmlNode g = v.byId("g");
            for (int i = 0; i < n; i++) g.appendChild(child(i, i * 7 % 300));
            v.frame();
            List<Consumer<SpikeView>> steps = List.of(
                    x -> ((HtmlElement) x.byId("g")).setAttribute("style", "width:390px"), // 順序は不変（幅だけ）
                    x -> g.insertBefore(child(n, 5), g.children().get(0)), // 先頭へ挿入
                    x -> g.removeChild(g.children().get(0)), // 先頭を削除
                    x -> ((HtmlElement) x.byId("c" + (n - 1))).setAttribute("style", "order:-1;top:1px"), // 末尾を先頭へ
                    x -> { for (int i = 0; i < n / 2; i++) ((HtmlElement) x.byId("c" + i)).setAttribute("style", "order:" + (n - i) + ";top:" + i % 300 + "px"); });
            visits[c] = new int[steps.size()];
            for (int k = 0; k < steps.size(); k++) {
                steps.get(k).accept(v);
                v.frame();
                visits[c][k] = v.cacheStats().priorVisits();
                assertTrue(visits[c][k] <= VISITS_PER_CHILD * n, what + " " + n + " 件の手 " + k + " で " + visits[c][k] + " 回比べた " + v.cacheStats());
            }
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.layout.root()), what + " " + n + " 件");
        }
        if (viaPriorChildren) assertTrue(visits[2][0] >= 2_000, what + ": 幅の変更で全ての子を引く（数え漏れの確認）" + visits[2][0]);
    }

    private static HtmlElement child(int i, int top) {
        HtmlElement e = HtmlElement.create("div");
        e.setAttribute("id", "c" + i);
        e.setAttribute("style", "top:" + top + "px");
        e.updateTextContent(Integer.toString(i));
        return e;
    }

    private static BoxNode box(BoxNode b, HtmlNode node) {
        if (b.node == node && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0, n = b.flow.size(); i < n; i++) {
            BoxNode r = box(b.flow.get(i), node);
            if (r != null) return r;
        }
        return null;
    }

    private static LayoutFragment frag(LayoutFragment f, BoxNode b) {
        if (f.box == b) return f;
        if (f.flow == null) return null;
        for (FlowChunk c : f.flow.chunks) {
            for (LayoutFragment k : c.frags) {
                LayoutFragment r = frag(k, b);
                if (r != null) return r;
            }
        }
        return null;
    }
}
