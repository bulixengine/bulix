package io.github.bulixengine.core.l3_layout.flow_placement;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowEntry;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 前回のブロックの流れから、今の塊と子の前回の結果を引く作業域（1 回の整形の間だけ。候補を渡すだけで、使い回せるかは鍵が決める）。並びは概ね保たれる
 * ので、位置を覚えて順に進める。塊は最初の子の箱（{@code ==}）で引き、数個先まで見て外れが続いたときだけ表を作る。子の断片は節の同一性で引く
 * （{@link PriorChildren#same}。足された節は見つからず、位置は進まない）。
 */
public final class PriorFlow {
    private static final int CHUNKS_AHEAD = 4, KIDS_AHEAD = 8;
    private static final FlowChunk[] NONE = {};

    private final FlowChunk[] chunks;
    private int chunk, idx, misses;
    private Map<BoxNode, Integer> heads;

    /** 前回の流れ {@code flow}（無ければ null）。 */
    public PriorFlow(ChunkedFlow flow) {
        this.chunks = flow == null ? NONE : flow.chunks;
    }

    /** 最初の子が {@code head} だった前回の塊へ進む（無ければ null で、位置はそのまま）。 */
    public FlowChunk at(BoxNode head) {
        int k = -1;
        for (int i = chunk, end = Math.min(chunks.length, chunk + CHUNKS_AHEAD + 1); i < end && k < 0; i++) if (head(chunks[i]) == head) k = i;
        if (k < 0 && ++misses > CHUNKS_AHEAD && chunks.length > 1) {
            if (heads == null) {
                heads = new IdentityHashMap<>(chunks.length * 2);
                for (int i = 0; i < chunks.length; i++) if (head(chunks[i]) != null) heads.put(head(chunks[i]), i);
            }
            k = heads.getOrDefault(head, -1);
        }
        if (k < 0) return null;
        misses = 0;
        chunk = k;
        idx = 0;
        return chunks[k];
    }

    /** 今の塊を使い回した: 次の塊へ進む。 */
    public void next() {
        chunk++;
        idx = 0;
    }

    private static BoxNode head(FlowChunk c) {
        if (c.source == null || c.source.size() == 0) return null;
        return c.input instanceof FlowEntry e && e.span() != null ? e.span().head() : c.source.get(0);
    }

    /** 子 {@code child} の前回の断片（無ければ null）。 */
    public LayoutFragment find(BoxNode child) {
        int c = chunk, i = idx;
        for (int step = 0; step < KIDS_AHEAD && c < chunks.length; step++) {
            LayoutFragment[] fs = chunks[c].frags;
            if (i >= fs.length) {
                c++;
                i = 0;
                step--;
                continue;
            }
            LayoutFragment f = fs[i];
            if (PriorChildren.same(f, child)) {
                chunk = c;
                idx = i + 1;
                return f;
            }
            i++;
        }
        return null;
    }
}
