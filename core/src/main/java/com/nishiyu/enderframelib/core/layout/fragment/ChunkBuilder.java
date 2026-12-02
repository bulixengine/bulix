package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/** 1 チャンクの子を縦に並べ、兄弟の間の余白を相殺する（1 回の整形の間だけの作業域）。 */
final class ChunkBuilder {
    private LayoutFragment[] frags;
    private float[] xs, ys;
    private int n;
    private boolean started;
    private int leadCount;
    private float cursor, lp, ln, pp, pn;
    private final LayoutSession s;
    private List<OutOfFlow.Pending> pend;

    ChunkBuilder(int cap, LayoutSession s) {
        this.s = s;
        frags = new LayoutFragment[Math.max(1, cap)];
        xs = new float[frags.length];
        ys = new float[frags.length];
    }

    /** 流れの箱を次の位置に置く（{@code dx} は外の float を避けて右へ寄せる分）。 */
    void add(LayoutFragment f, float dx) {
        if (n == frags.length) {
            frags = java.util.Arrays.copyOf(frags, n * 2);
            xs = java.util.Arrays.copyOf(xs, n * 2);
            ys = java.util.Arrays.copyOf(ys, n * 2);
        }
        float y;
        if (f.collapseThrough) {
            float sp = Math.max(f.topPos, f.bottomPos), sn = Math.min(f.topNeg, f.bottomNeg);
            // 素通しの箱の上端は、前の余白と自分の上の余白を相殺した位置（CSS 2 §8.3.1）
            if (!started) { y = Math.max(lp, f.topPos) + Math.min(ln, f.topNeg); lp = Math.max(lp, sp); ln = Math.min(ln, sn); }
            else { y = cursor + Math.max(pp, f.topPos) + Math.min(pn, f.topNeg); pp = Math.max(pp, sp); pn = Math.min(pn, sn); }
        } else if (!started) {
            started = true;
            leadCount = n;
            lp = Math.max(lp, f.topPos);
            ln = Math.min(ln, f.topNeg);
            y = 0;
            cursor = f.height;
            pp = f.bottomPos;
            pn = f.bottomNeg;
        } else {
            y = cursor + Math.max(pp, f.topPos) + Math.min(pn, f.topNeg);
            cursor = y + f.height;
            pp = f.bottomPos;
            pn = f.bottomNeg;
        }
        float x = f.marginLeft + dx;
        if (f.box != null) { // position: relative は流れを変えず置く位置だけずらす
            float[] rel = OutOfFlow.relativeOffset(f.box.style, f.space.availableWidth, f.space.percentHeightBase, s);
            if (rel != null) { x += rel[0]; y += rel[1]; }
        }
        frags[n] = f;
        xs[n] = x;
        ys[n++] = LayoutUnit.snap(y);
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (OutOfFlow.Pending p : f.pending) pend.add(p.shift(x, y));
        }
    }

    boolean started() {
        return started;
    }

    /** 次の流れの箱 {@code f} の border-box の上端を {@code y} に置く（float の下へ下げた箱。前の余白とは相殺しない）。 */
    void placeAt(float y, LayoutFragment f) {
        if (!started) {
            started = true;
            leadCount = n;
        }
        cursor = y - Math.max(0, f.topPos) - Math.min(0, f.topNeg);
        pp = pn = 0;
    }

    /** 上の余白 {@code (tp, tn)} の流れの箱を次に置いたときの border-box の上端（チャンク基準。素通しの箱は除く）。 */
    float peekY(float tp, float tn) {
        return started ? cursor + Math.max(pp, tp) + Math.min(pn, tn) : 0;
    }

    /** 次の流れの箱の上端が来るはずの位置（チャンクの上端基準。相殺前の余白は正の最大 ＋ 負の最小で足す）。 */
    float flowY() {
        return started ? cursor + pp + pn : 0;
    }

    /** {@code clear}: 次の流れの箱を {@code y} より下へ（clearance。前の余白とは相殺しない）。 */
    void clearTo(float y) {
        if (y == Float.NEGATIVE_INFINITY || y <= flowY()) return;
        if (!started) {
            started = true;
            leadCount = n;
        }
        cursor = y;
        pp = pn = 0;
    }

    /** float を流れに影響させずに置く（{@code x}, {@code y} はチャンク基準の border-box の左上）。 */
    void addFloat(LayoutFragment f, float x, float y) {
        if (n == frags.length) {
            frags = java.util.Arrays.copyOf(frags, n * 2);
            xs = java.util.Arrays.copyOf(xs, n * 2);
            ys = java.util.Arrays.copyOf(ys, n * 2);
        }
        frags[n] = f;
        xs[n] = x;
        ys[n++] = y;
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (OutOfFlow.Pending p : f.pending) pend.add(p.shift(x, y));
        }
    }

    /** 流れの外の子: 今の流れの位置（内容ボックスの左・次の子が来るはずの上端）を静的位置として渡す。 */
    void addOutOfFlow(BoxNode child) {
        if (pend == null) pend = new ArrayList<>();
        pend.add(new OutOfFlow.Pending(child, 0, started ? cursor + pp + pn : 0));
    }

    FlowChunk build(BoxChunk source, ConstraintSpace space, LayoutFragment[][] slots) {
        LayoutFragment[] fs = n == frags.length ? frags : java.util.Arrays.copyOf(frags, n);
        float[] x = n == xs.length ? xs : java.util.Arrays.copyOf(xs, n);
        float[] y = n == ys.length ? ys : java.util.Arrays.copyOf(ys, n);
        OutOfFlow.Pending[] up = pend == null ? null : pend.toArray(OutOfFlow.NONE);
        if (!started) return new FlowChunk(source, space, fs, x, y, 0, lp, ln, lp, ln, true, slots, up, n);
        return new FlowChunk(source, space, fs, x, y, LayoutUnit.snap(cursor), lp, ln, pp, pn, false, slots, up, leadCount);
    }
}
