package com.nishiyu.enderframelib.core.layout.model;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * ある時点のスクロール量の不変の写し（M4-5a。論理と描画の境界で描画の側へ渡す値。{@link ScrollState#offsets()}）。0 でない量の節だけを持つ。
 * 論理の側がスクロールを動かすと {@link ScrollState} は次の写しを作り、この写しは変わらない。描画器は前のフレームの写しを参照のまま覚えて
 * 今の写しと比べる（以前は描画器がフレームごとにライブの表を写していた）。
 *
 * <p>スクロールしている箱はふつう数個なので、節の配列と {x, y} を詰めた配列で持ち、線形に引く（計画書 §1.5 決定 O）。多いときだけ作るときに
 * 節 → 番号の索引を組む。</p>
 */
public final class ScrollOffsets implements ScrollPositions {
    /** どの節もスクロールしていない写し。 */
    public static final ScrollOffsets EMPTY = new ScrollOffsets(new HtmlNode[0], new float[0]);
    /** これより多い節を持つ写しは、作るときに節 → 番号の索引を組む。 */
    private static final int LINEAR_LIMIT = 16;

    private final HtmlNode[] nodes;
    /** 節 {@code i} の量は {@code xy[2i]}・{@code xy[2i + 1]}。 */
    private final float[] xy;
    /** 節 → 番号（節が多いときだけ。作った後は書かない）。 */
    private final IdentityHashMap<HtmlNode, Integer> index;

    private ScrollOffsets(HtmlNode[] nodes, float[] xy) {
        this.nodes = nodes;
        this.xy = xy;
        IdentityHashMap<HtmlNode, Integer> idx = null;
        if (nodes.length > LINEAR_LIMIT) {
            idx = new IdentityHashMap<>(nodes.length);
            for (int i = 0; i < nodes.length; i++) idx.put(nodes[i], i);
        }
        this.index = idx;
    }

    /** {@code byNode} の 0 でない量を写して作る（呼び出し側が {@code byNode} の同期を持つ）。 */
    static ScrollOffsets copyOf(Map<HtmlNode, float[]> byNode) {
        int n = 0;
        for (float[] v : byNode.values()) if (v[0] != 0f || v[1] != 0f) n++;
        if (n == 0) return EMPTY;
        HtmlNode[] nodes = new HtmlNode[n];
        float[] xy = new float[2 * n];
        int i = 0;
        for (Map.Entry<HtmlNode, float[]> e : byNode.entrySet()) {
            float[] v = e.getValue();
            if (v[0] == 0f && v[1] == 0f) continue;
            nodes[i] = e.getKey();
            xy[2 * i] = v[0];
            xy[2 * i + 1] = v[1];
            i++;
        }
        return new ScrollOffsets(nodes, xy);
    }

    /** 節の番号（持っていなければ -1）。 */
    private int indexOf(HtmlNode node) {
        if (node == null || nodes.length == 0) return -1;
        if (index != null) {
            Integer i = index.get(node);
            return i != null ? i : -1;
        }
        for (int i = 0; i < nodes.length; i++) if (nodes[i] == node) return i;
        return -1;
    }

    @Override
    public float getScrollX(HtmlNode node) {
        int i = indexOf(node);
        return i >= 0 ? xy[2 * i] : 0f;
    }

    @Override
    public float getScrollY(HtmlNode node) {
        int i = indexOf(node);
        return i >= 0 ? xy[2 * i + 1] : 0f;
    }

    public boolean isEmpty() {
        return nodes.length == 0;
    }

    /** 量を持つ節の数。 */
    public int size() {
        return nodes.length;
    }

    /** {@code i} 番目の節（{@code 0 <= i < size()}）。 */
    public HtmlNode node(int i) {
        return nodes[i];
    }

    /** 節 → {x, y} の新しい表（調べる用。描くフレームの経路では使わない）。 */
    public Map<HtmlNode, float[]> asMap() {
        Map<HtmlNode, float[]> out = new IdentityHashMap<>(nodes.length);
        for (int i = 0; i < nodes.length; i++) out.put(nodes[i], new float[]{xy[2 * i], xy[2 * i + 1]});
        return out;
    }

    /** {@code before} から量が変わった節を {@code out} へ渡す（無い節は 0 として比べる）。 */
    public void changedSince(ScrollOffsets before, Consumer<HtmlNode> out) {
        if (before == this) return;
        for (int i = 0; i < nodes.length; i++) {
            int j = before.indexOf(nodes[i]);
            if (j < 0 || before.xy[2 * j] != xy[2 * i] || before.xy[2 * j + 1] != xy[2 * i + 1]) out.accept(nodes[i]);
        }
        for (int j = 0; j < before.nodes.length; j++) {
            if (indexOf(before.nodes[j]) < 0) out.accept(before.nodes[j]);
        }
    }

    /** {@code before} から量が変わった節のうち、{@code handled} に含まれないものがあるか。 */
    public boolean changedOutside(ScrollOffsets before, Set<HtmlNode> handled) {
        if (before == this) return false;
        boolean[] found = {false};
        changedSince(before, node -> {
            if (!handled.contains(node)) found[0] = true;
        });
        return found[0];
    }
}
