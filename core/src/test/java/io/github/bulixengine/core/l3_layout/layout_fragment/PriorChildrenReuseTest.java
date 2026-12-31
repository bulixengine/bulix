package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-335: 親が前回の子の断片を引く照合（{@link PriorChildren}）の正しさ。
 *
 * <ul>
 *   <li>先頭への挿入・削除・{@code order} の変更・幅の変更・疑似要素・段組のスパナー・流れの外の箱の並びで、増分の結果がゼロから作った結果と
 *       全ての断片で一致する（{@link SpikeView#scratch}。FrameOracle 相当の独立の面）。</li>
 *   <li>段組のスパナーは前回の断片を文書の順に引き、変わっていないスパナーを組み直さない。</li>
 * </ul>
 * 同じ鍵の断片を出現順に 1 つずつ渡すことは {@link PriorChildrenTest} が作業域を直接引いて確かめる。
 */
class PriorChildrenReuseTest {

    private static final String ITEMS = "<html><head><style>body{margin:0;font:12px monospace}"
            + "#g{%s;position:relative;width:420px} #g::before{content:'B';display:block} #g::after{content:'A';display:block}"
            + ".i{padding:2px;border:1px solid #888} .w{padding:6px 12px} .a{position:absolute;width:6px;height:6px;left:3px}"
            + "</style></head><body><div id=g></div></body></html>";

    /** グリッド（dense を含む）・flex（折り返し）・ブロックの流れの外の箱で、並びの変更の後の全ての断片がゼロから作った結果と一致する。 */
    @Test
    void reorderInsertRemoveMatchScratch() {
        String[] containers = {"display:grid;grid-template-columns:repeat(6,1fr)", "display:grid;grid-template-columns:repeat(5,1fr);grid-auto-flow:dense",
                "display:flex;flex-wrap:wrap", "display:block"};
        for (String c : containers) {
            SpikeView v = new SpikeView(ITEMS.formatted(c), 500, 400);
            HtmlNode g = v.byId("g");
            for (int i = 0; i < 40; i++) g.appendChild(item(i, i % 7 == 3 ? "i w" : "i"));
            for (int i = 0; i < 12; i++) g.appendChild(abs(i));
            v.frame();
            List<Consumer<SpikeView>> steps = List.of(
                    x -> g.insertBefore(item(100, "i"), g.children().get(0)), // 先頭へ挿入
                    x -> g.insertBefore(item(101, "i w"), x.byId("i20")), // 途中へ挿入（幅の違う項目）
                    x -> g.removeChild(x.byId("i0")), // 削除
                    x -> el(x, "i39").setAttribute("style", "order:-1"), // 末尾を先頭へ
                    x -> el(x, "i5").setAttribute("style", "order:2;grid-column:span 2"),
                    x -> { for (int i = 10; i < 30; i++) el(x, "i" + i).setAttribute("style", "order:" + (40 - i)); }, // 逆順
                    x -> g.insertBefore(abs(50), g.children().get(0)), // 流れの外の箱を先頭へ
                    x -> g.removeChild(x.byId("a3")),
                    x -> el(x, "a7").setAttribute("style", "top:40px"),
                    x -> el(x, "i39").removeAttribute("style"),
                    x -> el(x, "g").setAttribute("style", "width:300px"), // 幅の変更
                    x -> { for (int i = 10; i < 30; i++) el(x, "i" + i).removeAttribute("style"); });
            for (int k = 0; k < steps.size(); k++) {
                steps.get(k).accept(v);
                LayoutFragment inc = v.frame();
                assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), c + " 手 " + k);
            }
        }
    }

    private static final String SPANNERS = "<html><head><style>body{margin:0;font:12px monospace}"
            + "#m{columns:3;column-gap:10px;width:400px} p{margin:4px 0} h2{column-span:all;margin:6px 0;font-size:14px}"
            + "</style></head><body><div id=m><p id=p0>alpha beta gamma delta</p><h2 id=s1>one</h2><p id=p1>epsilon zeta eta theta iota</p>"
            + "<h2 id=s2>two</h2><p id=p2>kappa lambda mu nu xi omicron pi</p><h2 id=s3>three</h2><p id=p3>rho sigma</p></div></body></html>";

    /** 段組のスパナーは前回の断片を文書の順に引き、変わっていないスパナーは組み直さない。挿入・削除の後もゼロから作った結果と一致する。 */
    @Test
    void columnSpannersKeepTheirPrior() {
        SpikeView v = new SpikeView(SPANNERS, 500, 400);
        LayoutCache cache = v.layout.session().cache();
        cache.trackPerBox(true);
        v.frame();
        ((HtmlText) v.byId("p2").children().get(0)).setData("kappa lambda mu nu xi omicron pi rho sigma tau upsilon phi chi psi omega");
        v.frame();
        for (String id : new String[]{"s1", "s2", "s3"}) {
            assertEquals(0, cache.perBox(findBox(v.boxRoot, v.byId(id)))[0], id + " は変わっていないのに組み直した " + cache.stats());
        }
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.layout.root()));
        HtmlElement h = HtmlElement.create("h2");
        h.updateTextContent("new");
        v.byId("m").insertBefore(h, v.byId("p0"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()), "先頭にスパナーを挿入");
        v.byId("m").removeChild(v.byId("s2"));
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()), "スパナーを削除");
    }

    private static HtmlElement item(int i, String cls) {
        HtmlElement e = HtmlElement.create("div");
        e.setAttribute("id", "i" + i);
        e.setAttribute("class", cls);
        e.updateTextContent("item " + i);
        return e;
    }

    private static HtmlElement abs(int i) {
        HtmlElement e = HtmlElement.create("i");
        e.setAttribute("id", "a" + i);
        e.setAttribute("class", "a");
        e.setAttribute("style", "top:" + (i * 9) + "px");
        return e;
    }

    private static HtmlElement el(SpikeView v, String id) {
        return (HtmlElement) v.byId(id);
    }

    private static BoxNode findBox(BoxNode b, HtmlNode node) {
        if (b.node == node && b.pseudo == BoxNode.Pseudo.NONE) return b;
        for (int i = 0, n = b.flow.size(); i < n; i++) {
            BoxNode r = findBox(b.flow.get(i), node);
            if (r != null) return r;
        }
        return null;
    }
}
