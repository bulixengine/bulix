package io.github.bulixengine.core.l3_layout.scroll_and_viewport;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * ある時点のスクロール量の不変の写し（BX-248A。論理と描画の境界で描画の側へ渡す値。{@code ScrollState#offsets()}）。0 でない量の節だけを持つ。
 * 論理の側がスクロールを動かすと {@code ScrollState} は次の写しを作り、この写しは変わらない。描画器は前のフレームの写しを参照のまま覚えて
 * 今の写しと比べる（以前は描画器がフレームごとにライブの表を写していた）。
 *
 * <p>スクロールしている箱はふつう数個なので、節の配列と {x, y} を詰めた配列で持ち、線形に引く（計画書 §1.5 決定 O）。多いときだけ作るときに
 * 節 → 番号の索引を組む。</p>
 */
public final class ScrollOffsets implements ScrollPositions {
    /** どの節もスクロールしていない写し。 */
    public static final ScrollOffsets EMPTY = new ScrollOffsets(new HtmlNode[0], new int[0], new float[0]);
    /** これより多い節を持つ写しは、作るときに節 → 番号の索引を組む。 */
    private static final int LINEAR_LIMIT = 16;

    private final HtmlNode[] nodes;
    /**
     * 節 {@code i} の番号（写しを作ったときの {@code HtmlNode#paintHandle}。文書の外の節は 0。BX-323D・決定 DN）。描画の側はこれでシーンの層を
     * 引き（{@link #number}）、節の中身を読まない。
     */
    private final int[] numbers;
    /** 節 {@code i} の量は {@code xy[2i]}・{@code xy[2i + 1]}。 */
    private final float[] xy;
    /** 節 → 番号（節が多いときだけ。作った後は書かない）。 */
    private final IdentityHashMap<HtmlNode, Integer> index;

    private ScrollOffsets(HtmlNode[] nodes, int[] numbers, float[] xy) {
        this.nodes = nodes;
        this.numbers = numbers;
        this.xy = xy;
        IdentityHashMap<HtmlNode, Integer> idx = null;
        if (nodes.length > LINEAR_LIMIT) {
            idx = new IdentityHashMap<>(nodes.length);
            for (int i = 0; i < nodes.length; i++) idx.put(nodes[i], i);
        }
        this.index = idx;
    }

    /**
     * 節 {@code nodes[i]}（番号 {@code numbers[i]}）の量 {@code {xy[2i], xy[2i + 1]}} の写し（配列は受け取ったまま持つ。呼び出し側は後で書かない）。
     * 番号は論理の側が写しを作るときに節から写す（{@code ScrollState}）。
     */
    public static ScrollOffsets of(HtmlNode[] nodes, int[] numbers, float[] xy) {
        if (nodes.length != numbers.length || xy.length != 2 * nodes.length) throw new IllegalArgumentException("lengths");
        return nodes.length == 0 ? EMPTY : new ScrollOffsets(nodes, numbers, xy);
    }

    /** 節 {@code node}（番号 {@code number}）の量だけを {@code (x, y)} に替えた写し（同じ量ならこの写し。0 になった節は抜く）。 */
    public ScrollOffsets with(HtmlNode node, int number, float x, float y) {
        int i = indexOf(node), n = nodes.length;
        if (x == getScrollX(node) && y == getScrollY(node)) return this;
        boolean gone = x == 0f && y == 0f;
        int at = i >= 0 ? i : n, size = gone ? n - 1 : Math.max(n, at + 1);
        HtmlNode[] ns = java.util.Arrays.copyOf(nodes, size);
        int[] ids = java.util.Arrays.copyOf(numbers, size);
        float[] to = java.util.Arrays.copyOf(xy, 2 * size);
        if (gone) {
            System.arraycopy(nodes, at + 1, ns, at, size - at);
            System.arraycopy(numbers, at + 1, ids, at, size - at);
            System.arraycopy(xy, 2 * at + 2, to, 2 * at, 2 * (size - at));
        } else {
            ns[at] = node;
            ids[at] = number;
            to[2 * at] = x;
            to[2 * at + 1] = y;
        }
        return of(ns, ids, to);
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

    /** {@code i} 番目の節（{@code 0 <= i < size()}。描画の側は中身を読まない不透明な参照。層の {@code node} と {@code ==} で照らす）。 */
    public HtmlNode node(int i) {
        return nodes[i];
    }

    /** {@code i} 番目の節の、写しを作ったときの番号（文書の外の節は 0。BX-323D）。 */
    public int number(int i) {
        return numbers[i];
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
}
