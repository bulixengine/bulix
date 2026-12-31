package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 塊ごとに組む容器（flex の {@link FlexChunks}・grid の {@code GridChunks}）の 1 回の整形の作業域のうち、前回の容器の断片を引く部分（BX-354）。
 * 前回の断片の塊（区画・帯。{@link FlowChunk}）の鍵は、触れた箱の塊ごとの要約（flex の {@link FlexRun}・grid の {@code GridRun}）を持つ。
 *
 * <p>前回の要約と今の箱の塊の対応（{@link #align}）は、両方の並びを前から突き合わせて取る（塊は箱の子の構造の共有で前回と同じ順に並ぶ）。
 * 差し込み・取り除き・置き換えは数個先までの先読みで追い、追えなくなったとき（大きな並べ替え）だけ前回の要約の表を作って引く
 * （1 件の変更で塊の数に比例する表を作らない）。項目の前回の候補（{@link #slots}）は作り直す分だけ集める: 同じ塊の前回の区画とその前後
 * （行が塊をまたぐと塊の項目が前後の区画に入る）、無ければ前後の当たった区画の間（項目を足した・除いた所）から、箱の同一性か同じ節で引く。
 * 項目は最終の断片と 2 パス測定の他の断片（{@link FlowChunk#slots}）を候補の集まり（{@link LayoutCache.Slots}）にする。</p>
 *
 * <p>小さな容器（塊が 1 つ）を組み直すたびに物を増やさないよう、塊が 1 つなら配列を作らない。前回の区画がどれも 1 つの要約から始まるなら
 * 要約の並びの表も作らない。</p>
 */
public abstract class ChunkPriors<R extends RunInput.Run, K extends RunInput<R>> {
    /** 突き合わせで先を読む数。 */
    private static final int LOOKAHEAD = 4;
    private static final FlowChunk[] NO_SEGS = {};

    /** この組み方の塊の鍵の型。 */
    private final Class<K> keys;
    final BoxNode node;
    public final int nc;

    /** 前回の容器の断片の塊。 */
    public final FlowChunk[] prevSegs;
    /** 前回の要約（並びの順。塊の無い要約〈並べ替えた容器〉は持たない）と、その要約から始まる区画の位置（無ければ -1）。どちらも null なら要約 i は区画 i のもの。 */
    private RunInput.Run[] prevRuns;
    private int[] prevSegOf;
    private int prevCount;
    /** 項目の候補を引く範囲と、たどる位置・外れたときの表（{@link #range}）。 */
    private int lo = Integer.MIN_VALUE, hi = Integer.MIN_VALUE, cursorSeg, cursorAt;
    private Map<BoxNode, Object[]> byBox;
    private Map<HtmlNode, Object[]> byNode;

    /** 今の箱の塊ごとの前回の要約の位置（{@link #align}。無ければ -1。塊が 1 つなら {@code priorRun0}）。 */
    private int[] priorRun;
    private int priorRun0;

    public ChunkPriors(Class<K> keys, BoxNode node, LayoutFragment prior) {
        this.keys = keys;
        this.node = node;
        this.nc = node.flow.chunkCount();
        this.prevSegs = prior == null || prior.flow == null ? NO_SEGS : prior.flow.chunks;
        indexPrior();
        if (nc > 1) priorRun = new int[nc];
        align();
    }

    /** 塊 {@code c}（無ければ null）の鍵（この組み方の塊でなければ null）。 */
    public final K key(FlowChunk c) {
        return c != null && keys.isInstance(c.input) ? keys.cast(c.input) : null;
    }

    /** 前回の最初の塊の鍵（無ければ null。容器の値が同じなら作り直さずに使う）。 */
    public final K prevKey() {
        return prevSegs.length > 0 ? key(prevSegs[0]) : null;
    }

    /**
     * 前回の要約の並び。区画 i が 1 つの要約だけに触れ、その塊から始まるなら（折り返さない容器。行が塊をまたがないとき）、要約 i は
     * 区画 i のものなので表を作らない。
     */
    private void indexPrior() {
        FlowChunk[] segs = prevSegs;
        boolean direct = true;
        for (int i = 0; i < segs.length && direct; i++) {
            K in = key(segs[i]);
            direct = in != null && in.runCount() == 1 && in.source(0) == segs[i].source;
        }
        if (direct) {
            prevCount = segs.length;
            return;
        }
        int n = 0;
        for (FlowChunk c : segs) n += key(c) == null ? 0 : key(c).runCount();
        prevRuns = new RunInput.Run[n];
        prevSegOf = new int[n];
        int at = 0;
        for (int i = 0; i < segs.length; i++) {
            K in = key(segs[i]);
            for (int q = 0, m = in == null ? 0 : in.runCount(); q < m; q++) {
                R r = in.run(q);
                if (r.source() == null) continue;
                boolean starts = q == 0 && segs[i].source == r.source();
                if (at > 0 && prevRuns[at - 1] == r) { // 行が塊をまたぐと前の区画も同じ要約を持つ
                    if (starts) prevSegOf[at - 1] = i;
                    continue;
                }
                prevRuns[at] = r;
                prevSegOf[at++] = starts ? i : -1;
            }
        }
        prevCount = at;
    }

    /** 前回の要約の数。 */
    public final int prevCount() {
        return prevCount;
    }

    /** 前回の要約の位置 {@code i} の要約。 */
    @SuppressWarnings("unchecked") public // prevRuns に入れるのは R だけ
    final R prevRun(int i) {
        return prevRuns != null ? (R) prevRuns[i] : key(prevSegs[i]).run(0);
    }

    /** 前回の要約の位置 {@code i} の要約から始まる前回の区画の位置（無ければ -1）。 */
    private int prevSegOf(int i) {
        return i < 0 ? -1 : prevSegOf == null ? i : prevSegOf[i];
    }

    /** 今の塊 {@code k} の前回の要約の位置（無ければ -1）。 */
    public final int priorRun(int k) {
        return priorRun != null ? priorRun[k] : priorRun0;
    }

    private void setPriorRun(int k, int i) {
        if (priorRun != null) priorRun[k] = i;
        else priorRun0 = i;
    }

    /** 今の塊 {@code k} の前回の区画の位置（無ければ -1）。 */
    public final int priorAt(int k) {
        return prevSegOf(priorRun(k));
    }

    /** 今の箱の塊ごとに前回の要約の位置を引く。 */
    private void align() {
        Map<BoxChunk, Integer> index = null;
        int m = 0;
        for (int k = 0; k < nc; k++) {
            BoxChunk c = node.flow.chunk(k);
            if (index != null) {
                Integer i = index.get(c);
                setPriorRun(k, i != null ? i : -1);
                continue;
            }
            int found = ahead(c, m);
            if (found >= 0) {
                setPriorRun(k, found);
                m = found + 1;
                continue;
            }
            setPriorRun(k, -1); // 新しい塊（差し込み・置き換え）か、遠くへ動いた塊
            if (k + 1 < nc && m < prevCount && ahead(node.flow.chunk(k + 1), m) < 0 && ahead(node.flow.chunk(k + 1), m + LOOKAHEAD) < 0) {
                index = new IdentityHashMap<>(prevCount); // 次の塊も近くに無い: 並びを追えないので表で引く
                for (int i = 0; i < prevCount; i++) index.put(prevRun(i).source(), i);
            }
        }
    }

    /** 前回の要約の {@code m} から先読みの数の内で、塊 {@code c} の要約の位置（無ければ -1）。 */
    private int ahead(BoxChunk c, int m) {
        for (int i = Math.max(0, m), end = Math.min(prevCount, m + LOOKAHEAD + 1); i < end; i++) if (prevRun(i).source() == c) return i;
        return -1;
    }

    /**
     * 塊 {@code k} の項目の候補を引く範囲: 同じ塊の前回の区画と前後、無ければ前後の当たった区画の間（{@code k < 0} は全て）。続く塊は同じ範囲を
     * 引くので、範囲が同じなら候補のたどる位置を続ける。
     */
    public final ChunkPriors<R, K> range(int k) {
        if (k < 0 || k >= nc) return range(0, prevSegs.length - 1);
        if (priorAt(k) >= 0) return range(priorAt(k) - 1, priorAt(k) + 1);
        int p = k - 1, q = k + 1;
        while (p >= 0 && priorAt(p) < 0) p--;
        while (q < nc && priorAt(q) < 0) q++;
        return range(p >= 0 ? priorAt(p) : 0, q < nc ? priorAt(q) : prevSegs.length - 1);
    }

    /**
     * 項目の候補を引く範囲を前回の区画 {@code from}〜{@code to}（両端を含む。範囲の外は切り詰める）にする。項目は前回と同じ順に引かれるので、
     * 範囲の区画の断片を順にたどって当て、外れたときだけ範囲の表を 1 度作って引く（小さな容器で毎回表を作らない）。
     */
    final ChunkPriors<R, K> range(int from, int to) {
        from = Math.max(0, from);
        to = Math.min(to, prevSegs.length - 1);
        if (from != lo || to != hi) {
            lo = from;
            hi = to;
            cursorSeg = from;
            cursorAt = 0;
            byBox = null;
            byNode = null;
        }
        return this;
    }

    /** 項目 {@code item} の前回の候補（箱の同一性、無ければ同じ節。{@link #range} の範囲から）。 */
    public final LayoutCache.Slots slots(BoxNode item) {
        if (byBox == null) {
            while (cursorSeg <= hi && cursorAt >= prevSegs[cursorSeg].frags.length) {
                cursorSeg++;
                cursorAt = 0;
            }
            if (cursorSeg <= hi) {
                FlowChunk c = prevSegs[cursorSeg];
                LayoutFragment f = c.frags[cursorAt];
                if (f != null && f.box != null && (f.box == item
                        || item.pseudo == BoxNode.Pseudo.NONE && f.box.pseudo == BoxNode.Pseudo.NONE && f.box.node == item.node)) {
                    LayoutFragment[] sl = c.slots != null ? c.slots[cursorAt] : null;
                    cursorAt++;
                    return new LayoutCache.Slots(f, sl);
                }
            }
            if (lo > hi) return new LayoutCache.Slots(null, null);
            index();
        }
        Object[] e = byBox.get(item);
        if (e == null && item.pseudo == BoxNode.Pseudo.NONE) e = byNode.get(item.node);
        return e == null ? new LayoutCache.Slots(null, null) : new LayoutCache.Slots((LayoutFragment) e[0], (LayoutFragment[]) e[1]);
    }

    private void index() {
        byBox = new IdentityHashMap<>();
        byNode = new IdentityHashMap<>();
        for (int k = lo; k <= hi; k++) {
            FlowChunk c = prevSegs[k];
            for (int i = 0; i < c.frags.length; i++) {
                LayoutFragment f = c.frags[i];
                if (f == null || f.box == null) continue;
                Object[] e = {f, c.slots != null ? c.slots[i] : null};
                byBox.put(f.box, e);
                if (f.box.pseudo == BoxNode.Pseudo.NONE) byNode.put(f.box.node, e);
            }
        }
    }
}
