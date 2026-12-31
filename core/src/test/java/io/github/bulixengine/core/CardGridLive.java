package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l4_paint.RenderBackend;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code latency:card-grid-N:scrolllive} の場面（BX-237。デモの {@code CatalogApp} で測った形をゲートに固定する）: ポインタをカードの格子の上に
 * 置いたまま毎フレーム 1 段スクロールし（下を通るカードが変わるのでホバーの補間が始まり終わる）、{@value #TICK_FRAMES} フレーム（16 ms で約 1 秒）
 * ごとに 10 枚の価格を書き換え、前の 6 枚の影を戻して別の 6 枚に影を付ける（デモの毎秒の更新と {@code .flash}。{@code box-shadow} の補間は
 * 再スタイルで進むので、その間はシーンを組み直す）。書き換える札は格子の全体に散らす（デモと同じく、ほとんどは見えないカード）。
 */
final class CardGridLive {
    static final int TICK_FRAMES = 60;
    private static final int PRICES = 10, FLASHED = 6;
    private static final String FLASH = "box-shadow: 0 0 0 3px #f59e0b";

    private final HtmlElement[] cards;
    private final HtmlText[] prices;
    private final List<HtmlElement> lit = new ArrayList<>();
    private int tick;

    private CardGridLive(HtmlElement[] cards, HtmlText[] prices) {
        this.cards = cards;
        this.prices = prices;
    }

    /** 文書 {@code MemoryAndLatencyGate#cardGrid} のカード（{@code item-1} から）と、その価格の文字の節。 */
    static CardGridLive of(StandaloneHost v) {
        List<HtmlElement> cs = new ArrayList<>();
        List<HtmlText> ps = new ArrayList<>();
        for (int i = 1; ; i++) {
            HtmlNode n = v.root().getNodeById("item-" + i);
            if (!(n instanceof HtmlElement e)) break;
            cs.add(e);
            HtmlNode price = byClass(e, "price");
            ps.add(price != null && !price.children().isEmpty() && price.children().get(0) instanceof HtmlText t ? t : null);
        }
        if (cs.isEmpty()) throw new IllegalStateException("カードの格子でない文書");
        return new CardGridLive(cs.toArray(new HtmlElement[0]), ps.toArray(new HtmlText[0]));
    }

    private static HtmlNode byClass(HtmlNode n, String cls) {
        if (n instanceof HtmlElement e && cls.equals(e.getAttribute("class"))) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode r = byClass(c, cls);
            if (r != null) return r;
        }
        return null;
    }

    /** 第 {@code i} フレームの入力（ホイール 1 段・ポインタ・{@value #TICK_FRAMES} フレームごとの書き換え）。 */
    void step(StandaloneHost v, RenderBackend backend, int i) {
        if (!v.input().scrolling().wheel(100, 100, 0, -1)) v.input().scrolling().wheel(100, 100, 0, 1_000_000);
        v.mouseMove(100, 100);
        if (Math.floorMod(i, TICK_FRAMES) == 0) update();
    }

    private void update() {
        tick++;
        int n = cards.length;
        for (int k = 0; k < PRICES; k++) {
            HtmlText t = prices[(tick * 37 + k * 101) % n];
            if (t != null) t.setData("$" + (5 + (tick * 131 + k * 17) % 995));
        }
        for (HtmlElement e : lit) e.removeAttribute("style");
        lit.clear();
        for (int k = 0; k < FLASHED; k++) {
            HtmlElement e = cards[(tick * 7919 + k * 613) % n];
            e.setAttribute("style", FLASH);
            lit.add(e);
        }
    }
}
