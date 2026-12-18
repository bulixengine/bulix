package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/**
 * grid の帯が項目を置いた結果（M6a-7 C4。M8-22 で帯の断片を作る形にした）。項目の位置へ相対位置のずれ（% の基準は項目の包含ブロック）を足して
 * 丸め、項目の中から上がってくる流れの外の箱を帯の座標へ持ち上げ、1 回の整形で使った断片の候補を次のフレームのために残す。項目の位置
 * （grid の領域）は帯が決める。
 */
final class PlacedItems {
    private final LayoutFragment[] frags;
    private final float[] xs, ys;
    private LayoutFragment[][] slots;
    private List<OutOfFlow.Pending> pend;

    /** {@code n} 個の項目。 */
    PlacedItems(int n) {
        this.frags = new LayoutFragment[n];
        this.xs = new float[n];
        this.ys = new float[n];
    }

    /** 項目 {@code i} を帯の {@code x}・{@code y} に置く。{@code itemSlots} はその項目が 1 回の整形で使った断片の候補。 */
    void place(int i, LayoutFragment frag, float x, float y, LayoutCache.Slots itemSlots, LayoutSession s) {
        frags[i] = frag;
        float[] rel = OutOfFlow.relativeOffset(frag, s);
        xs[i] = LayoutUnit.snap(x + (rel != null ? rel[0] : 0));
        ys[i] = LayoutUnit.snap(y + (rel != null ? rel[1] : 0));
        if (frag.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (OutOfFlow.Pending p : frag.pending) pend.add(p.lift(xs[i], ys[i], frag.box));
        }
        LayoutFragment[] used = itemSlots.used(frag);
        if (used != null) {
            if (slots == null) slots = new LayoutFragment[frags.length][];
            slots[i] = used;
        }
    }

    /** 置いた項目の帯の断片（塊 {@code source}・高さ {@code height}・鍵と要約 {@code in}）。 */
    FlowChunk chunk(com.nishiyu.enderframelib.core.box.BoxChunk source, float height, Object in) {
        return new FlowChunk(source, null, frags, xs, ys, LayoutUnit.snap(height), 0, 0, 0, 0, false, slots,
                pend == null ? null : pend.toArray(new OutOfFlow.Pending[0]), 0, in, in);
    }
}
