package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import java.util.ArrayList;
import java.util.List;

/**
 * grid の帯が項目を置いた結果（BX-357 C4。BX-354 で帯の断片を作る形にした）。項目の位置へ相対位置のずれ（% の基準は項目の包含ブロック）を足して
 * 丸め、項目の中から上がってくる流れの外の箱を帯の座標へ持ち上げ、1 回の整形で使った断片の候補を次のフレームのために残す。項目の位置
 * （grid の領域）は帯が決める。
 */
public final class PlacedItems {
    private final LayoutFragment[] frags;
    private final float[] xs, ys;
    private LayoutFragment[][] slots;
    private List<PendingOof> pend;

    /** {@code n} 個の項目。 */
    public PlacedItems(int n) {
        this.frags = new LayoutFragment[n];
        this.xs = new float[n];
        this.ys = new float[n];
    }

    /** 項目 {@code i} を帯の {@code x}・{@code y} に置く。{@code itemSlots} はその項目が 1 回の整形で使った断片の候補。 */
    public void place(int i, LayoutFragment frag, float x, float y, LayoutCache.Slots itemSlots, LayoutSession s) {
        frags[i] = frag;
        float[] rel = frag.relativeOffset(s);
        xs[i] = LayoutUnit.snap(x + (rel != null ? rel[0] : 0));
        ys[i] = LayoutUnit.snap(y + (rel != null ? rel[1] : 0));
        if (frag.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (PendingOof p : frag.pending) pend.add(p.lift(xs[i], ys[i], frag.box));
        }
        LayoutFragment[] used = itemSlots.used(frag);
        if (used != null) {
            if (slots == null) slots = new LayoutFragment[frags.length][];
            slots[i] = used;
        }
    }

    /** 置いた項目の帯の断片（塊 {@code source}・高さ {@code height}・鍵と要約 {@code in}）。 */
    public FlowChunk chunk(io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk source, float height, Object in) {
        return new FlowChunk(source, null, frags, xs, ys, LayoutUnit.snap(height), slots,
                pend == null ? null : pend.toArray(new PendingOof[0]), in, in);
    }
}
