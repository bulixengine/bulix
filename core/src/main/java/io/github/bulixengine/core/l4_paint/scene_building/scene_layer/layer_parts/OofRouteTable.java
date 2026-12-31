package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 1 つの層が子へ渡す項を、次に入る子の箱（{@link OofRoute#next} の箱）で分けた表（BX-313B）。{@code OofRouter} がその層の子を組む間だけ持ち、
 * 層を出るときに捨てる（記憶ではない。シーンの経路を置き換える BX-313C の前の作業域で、層にも次の組み立てにも残さない）。
 *
 * <p>箱の同一性の開番地法（線形探索）で、同じ箱の項は渡された順のまま連続して並べる。作るのは項の数に比例し、引くのは 1 回あたり定数回の比較
 * （{@link #takeProbes}）。</p>
 */
public final class OofRouteTable {
    private final BoxNode[] keys;
    private final int[] from, count;
    private final OofRoute[] routes;
    private int probes;

    public OofRouteTable(OofRoute[] pass) {
        int cap = Integer.highestOneBit(Math.max(4, pass.length * 2 - 1)) << 1;
        keys = new BoxNode[cap];
        from = new int[cap];
        count = new int[cap];
        for (OofRoute r : pass) {
            if (r.next == null) continue;
            int s = slot(r.next.box);
            keys[s] = r.next.box;
            count[s]++;
        }
        int at = 0;
        for (int s = 0; s < cap; s++) {
            from[s] = at;
            at += count[s];
        }
        routes = new OofRoute[at];
        int[] fill = new int[cap];
        for (OofRoute r : pass) {
            if (r.next == null) continue;
            int s = slot(r.next.box);
            routes[from[s] + fill[s]++] = r;
        }
    }

    /** 箱 {@code b} の項の組（{@link #from}・{@link #count} に渡す。無ければ -1）。 */
    public int find(BoxNode b) {
        int s = slot(b);
        return keys[s] == b ? s : -1;
    }

    public int from(int at) { return from[at]; }

    public int count(int at) { return count[at]; }

    public OofRoute route(int i) { return routes[i]; }

    /** 表の要素の枠の数。 */
    public int slots() { return keys.length * 4 + routes.length; }

    /** 前に読んでから比べた回数（読むと 0 に戻る）。 */
    public int takeProbes() {
        int p = probes;
        probes = 0;
        return p;
    }

    /** 箱 {@code b} の場所、無ければ入れられる空きの場所。 */
    private int slot(BoxNode b) {
        int mask = keys.length - 1;
        int s = System.identityHashCode(b) * 0x9E3779B9 >>> 7 & mask;
        while (true) {
            probes++;
            BoxNode k = keys[s];
            if (k == null || k == b) return s;
            s = (s + 1) & mask;
        }
    }
}
