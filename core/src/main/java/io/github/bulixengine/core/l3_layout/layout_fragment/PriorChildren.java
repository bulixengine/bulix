package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 親の前回の断片が持つ子の並びから、今の子の前回の断片を引く作業域（BX-335）。グリッド・flex の項目、流れの外の箱（{@link LayoutFragment#oof}）、
 * 段組のスパナーが使う。1 回の親の整形の間だけ持ち、記憶ではない（再利用の可否は {@link LayoutCache} の鍵が決める。ここは候補を渡すだけ）。
 *
 * <p>照合の鍵は {@link #same}（節の同一性と疑似要素の種類）。順序が変わらなければ直前に当たった次の位置から 1 回の比較で当たる。外れたときだけ、
 * 前回の並びを鍵で引く表を 1 度作り（開番地法の {@code int[]}。同じ鍵の断片は出現順につなぐ）、以後はその表で引く。同じ鍵に複数の断片があれば（表の匿名の箱は
 * 持ち主の節を共有する。断片化の文脈で同じ箱が並ぶ）出現順に渡し、一度渡した断片は二度渡さない。比べた回数は
 * {@link LayoutCache.Stats#priorVisits} に足す（子の数に比例すること。順序の入れ替え・先頭への挿入・削除でも先頭から探し直さない）。</p>
 */
public final class PriorChildren {
    /** 前回の並び: {@link LayoutFragment}[] か {@link PlacedFragment}[]（{@link #placed}）。 */
    private final Object[] src;
    private final boolean placed;
    /** 並びの元のチャンク（グリッド・flex の項目の 2 パス測定の候補 {@link FlowChunk#slots} を引く。無ければ null）。 */
    private final FlowChunk chunk;
    private final LayoutCache.Stats stats;
    private final int n;
    /** 次に照合する位置（直前に当たった位置の次）。 */
    private int next;
    // 鍵の表（最初に外れたときに作る）: 開番地法の表は最初の出現 + 1、chain は同じ鍵の次の出現、head は最初の出現ごとの未使用の先頭
    private int[] table, chain, head;
    private boolean[] taken;

    private PriorChildren(Object[] src, boolean placed, FlowChunk chunk, LayoutCache.Stats stats) {
        this.src = src;
        this.placed = placed;
        this.chunk = chunk;
        this.stats = stats;
        this.n = src.length;
    }

    /** 前回の断片 {@code f} が子 {@code k} の候補か（節の同一性と疑似要素の種類。匿名の表の箱は持ち主の節を共有する）。 */
    public static boolean same(LayoutFragment f, BoxNode k) {
        return f != null && f.box != null && f.box.node == k.node && f.box.pseudo == k.pseudo;
    }

    /** 1 つのチャンクに並べた項目（グリッド・flex。前回の流れが 1 つのチャンクでなければ null）。 */
    static PriorChildren items(LayoutFragment prior, LayoutSession s) {
        if (prior == null || prior.flow == null || prior.flow.chunks.length != 1) return null;
        FlowChunk c = prior.flow.chunks[0];
        return new PriorChildren(c.frags, false, c, s.cache().stats());
    }

    /** 全てのチャンクの子を文書の順に並べたもの（段組のスパナー）。 */
    public static PriorChildren flow(LayoutFragment prior, LayoutSession s) {
        if (prior == null || prior.flow == null) return null;
        FlowChunk[] cs = prior.flow.chunks;
        if (cs.length == 1) return new PriorChildren(cs[0].frags, false, null, s.cache().stats());
        int total = 0;
        for (FlowChunk c : cs) total += c.frags.length;
        LayoutFragment[] all = new LayoutFragment[total];
        int at = 0;
        for (FlowChunk c : cs) {
            System.arraycopy(c.frags, 0, all, at, c.frags.length);
            at += c.frags.length;
        }
        return new PriorChildren(all, false, null, s.cache().stats());
    }

    /** 置いた流れの外の箱（包含ブロックの前回の {@link LayoutFragment#oof}。無ければ null）。 */
    public static PriorChildren oof(LayoutFragment prior, LayoutSession s) {
        return prior == null || prior.oof == null ? null : new PriorChildren(prior.oof, true, null, s.cache().stats());
    }

    /** 前回の {@link LayoutFragment#oof} から 1 つの箱を引く（legend・外側のマーカーのように親ごとに 1 度だけ引くもの。表を作らない）。 */
    public static LayoutFragment oofOnce(LayoutFragment prior, BoxNode k) {
        if (prior == null || prior.oof == null) return null;
        for (PlacedFragment p : prior.oof) if (same(p.frag(), k)) return p.frag();
        return null;
    }

    /** {@code p} から {@code k} の前回の断片を引く（{@code p} が null・候補が無ければ null）。 */
    public static LayoutFragment take(PriorChildren p, BoxNode k) {
        if (p == null) return null;
        int j = p.find(k);
        return j < 0 ? null : p.frag(j);
    }

    /** {@code p} から {@code k} の前回の候補の集まり（最終の断片と 2 パス測定の他の断片）を引く。 */
    static LayoutCache.Slots slots(PriorChildren p, BoxNode k) {
        int j = p == null ? -1 : p.find(k);
        if (j < 0) return new LayoutCache.Slots(null, null);
        return new LayoutCache.Slots(p.frag(j), p.chunk != null && p.chunk.slots != null ? p.chunk.slots[j] : null);
    }

    private LayoutFragment frag(int i) {
        return placed ? ((PlacedFragment) src[i]).frag() : (LayoutFragment) src[i];
    }

    /** {@code k} の前回の断片の位置を返して使用済みにする（無ければ -1）。 */
    int find(BoxNode k) {
        if (table == null) { // 表を作るまでは順に当たっている（使用済みは next より前だけ）
            if (next < n) {
                stats.priorVisits++;
                if (same(frag(next), k)) return use(next);
            }
            if (n == 0) return -1;
            index(); // 以後は表で引く（同じ鍵の断片を出現順に渡すため、順の手がかりで後ろの同じ鍵を先に渡さない）
        }
        int mask = table.length - 1;
        for (int at = hash(k.node, k.pseudo) & mask; ; at = (at + 1) & mask) {
            stats.priorVisits++;
            int e = table[at];
            if (e == 0) return -1;
            int first = e - 1;
            if (!same(frag(first), k)) continue;
            int h = head[first];
            while (h >= 0 && taken[h]) { // 先頭の使用済みは 1 度だけ飛ばす（飛ばした分を head に残す）
                stats.priorVisits++;
                h = chain[h];
            }
            head[first] = h;
            return h < 0 ? -1 : use(h);
        }
    }

    private int use(int j) {
        if (taken != null) taken[j] = true;
        next = j + 1;
        return j;
    }

    /** 鍵の表を作る。これまで順に当たった位置（{@code next} より前）は使用済み。 */
    private void index() {
        int cap = Integer.highestOneBit(Math.max(2, n) - 1) << 2; // 2n 以上の 2 の冪
        table = new int[cap];
        chain = new int[n];
        head = new int[n];
        taken = new boolean[n];
        int[] tail = new int[n];
        for (int i = 0; i < next; i++) taken[i] = true;
        int mask = cap - 1;
        for (int i = 0; i < n; i++) {
            chain[i] = -1;
            head[i] = -1;
            LayoutFragment f = frag(i);
            if (f == null || f.box == null) continue;
            for (int at = hash(f.box.node, f.box.pseudo) & mask; ; at = (at + 1) & mask) {
                stats.priorVisits++;
                int e = table[at];
                if (e == 0) {
                    table[at] = i + 1;
                    head[i] = i;
                    tail[i] = i;
                    break;
                }
                int first = e - 1;
                if (same(frag(first), f.box)) {
                    chain[tail[first]] = i;
                    tail[first] = i;
                    break;
                }
            }
        }
    }

    private static int hash(Object node, BoxNode.Pseudo pseudo) {
        int h = (node == null ? 0 : System.identityHashCode(node)) * 0x9E3779B9 + pseudo.ordinal();
        return h ^ (h >>> 16);
    }
}
