package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.List;

/**
 * flex と grid の容器が項目を置いた結果（M6a-7 C4。以前は {@link FlexFlow} と {@link GridFlow} が同じ置き方を 1 つずつ持っていた）。
 * 項目の位置へ相対位置のずれ（% の基準は項目の包含ブロック）を足して丸め、項目の中から上がってくる流れの外の箱を容器の座標へ持ち上げ、
 * 1 回の整形で使った断片の候補を次のフレームのために残す。項目の位置（flex の主軸・交差軸、grid の領域）は各組み方が決める。
 */
final class PlacedItems {
    private final LayoutFragment[] frags;
    private final float[] xs, ys;
    private LayoutFragment[][] slots;
    private final List<OutOfFlow.Pending> pend;
    private final float insetL, insetT;

    /** {@code n} 個の項目。持ち上げた流れの外の箱は {@code pend} へ足す（内容ボックスの左上は border-box から {@code insetL}・{@code insetT}）。 */
    PlacedItems(int n, List<OutOfFlow.Pending> pend, float insetL, float insetT) {
        this.frags = new LayoutFragment[n];
        this.xs = new float[n];
        this.ys = new float[n];
        this.pend = pend;
        this.insetL = insetL;
        this.insetT = insetT;
    }

    /** 項目 {@code i} を内容ボックスの {@code x}・{@code y} に置く。{@code itemSlots} はその項目が 1 回の整形で使った断片の候補。 */
    void place(int i, LayoutFragment frag, float x, float y, LayoutCache.Slots itemSlots, LayoutSession s) {
        frags[i] = frag;
        float[] rel = OutOfFlow.relativeOffset(frag, s);
        xs[i] = LayoutUnit.snap(x + (rel != null ? rel[0] : 0));
        ys[i] = LayoutUnit.snap(y + (rel != null ? rel[1] : 0));
        if (frag.pending != null) for (OutOfFlow.Pending p : frag.pending) pend.add(p.lift(insetL + xs[i], insetT + ys[i], frag.box));
        LayoutFragment[] used = itemSlots.used(frag);
        if (used != null) {
            if (slots == null) slots = new LayoutFragment[frags.length][];
            slots[i] = used;
        }
    }

    /** 置いた項目を 1 つの塊にした流れ（内容の高さ {@code contentH}）。 */
    ChunkedFlow flow(float contentH) {
        FlowChunk fc = new FlowChunk(null, null, frags, xs, ys, contentH, 0, 0, 0, 0, false, slots, null, 0);
        return new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0}, 0, false);
    }
}
