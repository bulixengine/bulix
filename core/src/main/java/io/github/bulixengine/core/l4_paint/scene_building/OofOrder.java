package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneNodes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 流れの外の層を子の並びの文書の順の位置へ差し込む（BX-313B。1 回の親の子の並びを組む間だけの作業域で、記憶ではない）。
 *
 * <p>規則は差し込んだ順に 1 つずつ置くのと同じ: 番号 {@code at}（{@link SceneNodes#orderOf}）の層は、並びの中で番号が {@code at} より大きい最初の
 * 項目の前に置き、番号の無い層（-1）は末尾に足す。差し込んだ層の番号は {@code at}（番号の無い層は {@link SceneNodes#rankOf}）。</p>
 *
 * <p>以前は層ごとに並びを先頭から探し（子の数 × 層の数）、チャンクへ入れるたびにチャンクを写した。今は番号のある層を番号の順（同じ番号は差し込んだ順。
 * 差し込んだ順がすでに番号の順なら並べ替えない）に並べ、元の項目を 1 度だけ前から歩いて隙間を決める。元の項目の番号を {@code r_g} とすると、番号
 * {@code a} の層の隙間は {@code r_g > a} となる最初の {@code g}（{@code a} について単調）なので、末尾でない隙間の中は番号の順で、番号の無い層は入らない。
 * 末尾の隙間だけは番号の無い層と混ざるので、差し込んだ順に置き直す（番号が昇順なら末尾に足すだけ）。並びは後ろから併合してその場で広げる。
 * 比べた回数は {@link OofRouter#visited} に足す。</p>
 */
final class OofOrder {
    private final Map<Object, Integer> order;
    private final SceneLayer[] layers;
    /** 下書きの子の並びへ差し込む層の位置（チャンクの並びでは層の位置を使うので持たない）。 */
    private final float[] xy;
    /**
     * 1 つの配列を 5 つに分けて使う（容量 c）: 層の番号 {@code [0, c)}、置いた順の層の添字 {@code [c, 2c)}、それぞれの隙間 {@code [2c, 3c)}（元の項目 g の前。
     * 元の項目の数なら末尾）、末尾の隙間の項目の番号 {@code [3c, 4c)}、末尾へ行く番号のある層 {@code [4c, 5c)}。
     */
    private final int[] w;
    private final int c;
    private int n;
    /** 歩いている元の項目（チャンクの並びではチャンクとその中の位置）。 */
    private List<?> walked;
    private boolean walksChunks;
    private int walkChunk, walkAt;

    /** {@code capacity} は差し込む層の数の上限。 */
    OofOrder(Map<Object, Integer> order, int capacity, boolean positions) {
        this.order = order;
        c = capacity;
        layers = new SceneLayer[capacity];
        xy = positions ? new float[capacity * 2] : null;
        w = new int[capacity * 5];
    }

    /** 流れの外の層 {@code placed}（親の座標 {@code (x, y)}）を、箱を含む流れの子 {@code via} の位置に置く。 */
    void add(BoxNode via, SceneLayer placed, float x, float y) {
        layers[n] = placed;
        if (xy != null) {
            xy[2 * n] = x;
            xy[2 * n + 1] = y;
        }
        w[n] = SceneNodes.orderOf(via, placed, order);
        n++;
    }

    /** 下書きの子の並び {@code children} へ差し込む。 */
    void into(List<SceneInlineBuilder.Child> children, OofRouter cost) {
        if (n == 0) return;
        int base = children.size();
        walked = children;
        walksChunks = false;
        place(base, cost);
        for (int i = 0; i < n; i++) children.add(null);
        int o = base + n, s = n - 1;
        for (int g = base; g >= 0; g--) {
            for (; s >= 0 && gap(s) == g; s--) {
                int k = placed(s);
                children.set(--o, new SceneInlineBuilder.Child(layers[k], xy[2 * k], xy[2 * k + 1]));
            }
            if (g > 0) children.set(--o, children.get(g - 1));
        }
        walked = null;
    }

    /**
     * チャンクの並び {@code entries} へ差し込む: チャンクの先頭の前と末尾は層 1 つのチャンク、チャンクの中はそのチャンクを差し込んだ層を含めて
     * 1 度だけ作り直す（位置はチャンクの基準から）。組んでいないチャンクは 1 つの項目で、番号は中の最初の箱の番号（{@link #rankAt}。項目の無い
     * チャンクと数えると、窓の外の中身より前の層が後ろへ回り、組んだときと並びが変わる。BX-369）。
     */
    void intoChunks(ArrayList<SceneEmitter.ChunkEntry> entries, OofRouter cost) {
        if (n == 0) return;
        int base = 0;
        for (SceneEmitter.ChunkEntry e : entries) base += items(e.chunk());
        walked = entries;
        walksChunks = true;
        walkChunk = walkAt = 0;
        place(base, cost);
        walked = null;
        // 新しいチャンクの数: チャンクの先頭の前と末尾の隙間の層（チャンクの中の隙間の層はそのチャンクに入る）
        int added = 0, s = 0, g = 0;
        for (SceneEmitter.ChunkEntry e : entries) {
            int len = items(e.chunk());
            if (len == 0) continue;
            for (; s < n && gap(s) == g; s++) added++;
            while (s < n && gap(s) < g + len) s++;
            g += len;
        }
        added += n - s;
        int read = entries.size(), o = read + added;
        entries.ensureCapacity(o);
        for (int i = 0; i < added; i++) entries.add(null);
        s = n - 1;
        for (; s >= 0 && gap(s) == base; s--) entries.set(--o, single(placed(s)));
        g = base;
        while (read > 0) {
            SceneEmitter.ChunkEntry e = entries.get(--read);
            SceneLayer[] ls = e.chunk().layers;
            int len = items(e.chunk());
            if (len == 0) {
                entries.set(--o, e);
                continue;
            }
            g -= len;
            int to = s;
            while (s >= 0 && gap(s) > g) s--;
            if (s == to) {
                entries.set(--o, e);
            } else {
                SceneLayer[] merged = new SceneLayer[ls.length + to - s];
                for (int i = ls.length - 1, k = merged.length - 1, q = to; i >= 0; i--) {
                    merged[k--] = ls[i];
                    for (; q > s && gap(q) == g + i; q--) {
                        SceneLayer oof = layers[placed(q)];
                        merged[k--] = oof.withPosition(oof.x - e.cx(), oof.y - e.cy());
                    }
                }
                entries.set(--o, new SceneEmitter.ChunkEntry(SceneChunk.of(null, merged), e.cx(), e.cy()));
            }
            for (; s >= 0 && gap(s) == g; s--) entries.set(--o, single(placed(s)));
        }
    }

    private int placed(int s) {
        return w[c + s];
    }

    private int gap(int s) {
        return w[2 * c + s];
    }

    private SceneEmitter.ChunkEntry single(int k) {
        return new SceneEmitter.ChunkEntry(SceneChunk.of(null, new SceneLayer[]{layers[k]}), 0f, 0f);
    }

    private static int items(SceneChunk c) {
        return c.isUnbuilt() ? 1 : c.layers.length;
    }

    /** 元の項目 g の番号（g の昇順に 1 度ずつ、必要な所までだけ読む）。 */
    private int rankAt(int g) {
        if (!walksChunks) return rankOf(((SceneInlineBuilder.Child) walked.get(g)).item(), order);
        SceneChunk c = ((SceneEmitter.ChunkEntry) walked.get(walkChunk)).chunk();
        while (walkAt >= items(c)) {
            walkAt = 0;
            c = ((SceneEmitter.ChunkEntry) walked.get(++walkChunk)).chunk();
        }
        int i = walkAt++;
        if (!c.isUnbuilt()) return rankOf(c.layers[i], order);
        for (BoxNode b : c.latest) {
            int r = rankOf(b, order);
            if (r >= 0) return r;
        }
        return -1;
    }

    /** 置いた順と隙間を決める（元の項目は {@code base} 個）。 */
    private void place(int base, OofRouter cost) {
        int[] p = w;
        int pl = c, gp = 2 * c, rk = 3 * c, tl = 4 * c;
        // 番号のある層を番号の順に（差し込んだ順がすでに番号の順ならそのまま）
        int m = 0, prev = Integer.MIN_VALUE;
        boolean inOrder = true;
        for (int k = 0; k < n; k++) {
            if (p[k] < 0) continue;
            inOrder &= p[k] >= prev;
            prev = p[k];
            p[pl + m++] = k;
        }
        if (!inOrder) {
            long[] sorted = new long[m];
            for (int i = 0; i < m; i++) sorted[i] = ((long) p[p[pl + i]] << 32) | p[pl + i];
            Arrays.sort(sorted); // 同じ番号は差し込んだ順
            for (int i = 0; i < m; i++) p[pl + i] = (int) sorted[i];
        }
        int q = 0, visits = 0;
        for (; q < m && p[p[pl + q]] == SceneNodes.FRONT; q++) p[gp + q] = 0; // 外側のマーカーは生成した箱の項目より前でも先頭
        for (int g = 0; g < base && q < m; g++) {
            int r = rankAt(g);
            visits++;
            for (; q < m && p[p[pl + q]] < r; q++, visits++) p[gp + q] = g;
        }
        // 末尾の隙間（置いた順の q 以降）: 差し込んだ順に、番号の大きい最初の項目の前（番号の無い層は末尾）。隙間の決まらなかった番号のある層を
        // 差し込んだ順に写して読む
        int tn = m - q;
        System.arraycopy(p, pl + q, p, tl, tn);
        if (!inOrder) Arrays.sort(p, tl, tl + tn);
        int s = q, ti = 0, max = Integer.MIN_VALUE;
        boolean ascending = true;
        for (int k = 0; k < n; k++) {
            boolean ordered = p[k] >= 0;
            if (ordered) {
                if (ti >= tn || p[tl + ti] != k) continue; // 末尾でない隙間に置いた
                ti++;
            }
            int r = ordered ? p[k] : rankOf(layers[k], order);
            int i = s;
            if (ordered && s > q && r < max) {
                if (ascending) {
                    int lo = q, hi = s;
                    while (lo < hi) {
                        int mid = (lo + hi) >>> 1;
                        visits++;
                        if (p[rk + mid] > r) hi = mid;
                        else lo = mid + 1;
                    }
                    i = lo;
                } else {
                    for (i = q; i < s && p[rk + i] <= r; i++) visits++;
                }
                System.arraycopy(p, pl + i, p, pl + i + 1, s - i);
                System.arraycopy(p, rk + i, p, rk + i + 1, s - i);
            } else if (r < max) {
                ascending = false;
            }
            p[pl + i] = k;
            p[rk + i] = r;
            max = Math.max(max, r);
            s++;
        }
        for (int i = q; i < n; i++) p[gp + i] = base;
        cost.visited(visits);
    }

    /** 子の並びの項目 {@code item}（下書き・層・組んでいないチャンクの箱）の文書の順の番号（生成した箱・番号の無い項目は -1）。 */
    static int rankOf(Object item, Map<Object, Integer> order) {
        BoxNode box = item instanceof SceneInlineBuilder.Draft d ? d.box : item instanceof SceneLayer l ? l.source().box : (BoxNode) item;
        if (box == null || box.generated()) return -1;
        Integer at = order.get(box);
        if (at == null && item instanceof SceneLayer l && l.source().frag != null) at = order.get(l.source().frag.box);
        return at == null ? -1 : at;
    }
}
