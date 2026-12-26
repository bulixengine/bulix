package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChunk;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/** 1 チャンクの子を縦に並べ、兄弟の間の余白を相殺する（1 回の整形の間だけの作業域）。 */
final class ChunkBuilder {
    private LayoutFragment[] frags;
    private float[] xs, ys;
    private int n;
    private boolean started;
    private int leadCount;
    /** 流れの箱が始まる前に積んだ静的位置の数（{@link FlowChunk#leadPending}）。 */
    private int leadPending;
    private float cursor, lp, ln, pp, pn;
    /** 次の流れの箱に掛ける clear の float の下端（無ければ -∞。{@link #clearTo}）。 */
    private float clearY = Float.NEGATIVE_INFINITY;
    private final LayoutSession s;
    private List<OutOfFlow.Pending> pend;
    /** 次に置く箱に足す、囲む相対位置のインライン要素のずれ（インラインの中のブロック。{@link #inlineRelative}）。 */
    private float inlineRelX, inlineRelY;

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
        float cleared = clearY;
        clearY = Float.NEGATIVE_INFINITY;
        if (cleared > hypothetical(f.topPos, f.topNeg)) {
            // clearance（CSS 2.2 §9.5.2）: clear が無いときの上端が float の下端に届かないので、border の上端を float の下端に置く。自分の上の
            // 余白は clearance に吸われ、前の余白とも親の上の余白とも相殺しない
            if (!started) {
                started = true;
                leadCount = n;
                leadPending = pend == null ? 0 : pend.size();
            }
            y = cleared;
            cursor = y + f.height;
            pp = f.bottomPos;
            pn = f.bottomNeg;
        } else if (f.collapseThrough) {
            float sp = Math.max(f.topPos, f.bottomPos), sn = Math.min(f.topNeg, f.bottomNeg);
            // 素通しの箱の上端は、前の余白と自分の上の余白を相殺した位置（CSS 2 §8.3.1）
            if (!started) { y = Math.max(lp, f.topPos) + Math.min(ln, f.topNeg); lp = Math.max(lp, sp); ln = Math.min(ln, sn); }
            else { y = cursor + Math.max(pp, f.topPos) + Math.min(pn, f.topNeg); pp = Math.max(pp, sp); pn = Math.min(pn, sn); }
        } else if (!started) {
            started = true;
            leadCount = n;
            leadPending = pend == null ? 0 : pend.size();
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
        float x = f.marginLeft + dx + inlineRelX;
        float[] rel = OutOfFlow.relativeOffset(f, s); // position: relative は流れを変えず置く位置だけずらす
        if (rel != null) { x += rel[0]; y += rel[1]; }
        y += inlineRelY;
        frags[n] = f;
        xs[n] = x;
        ys[n++] = LayoutUnit.snap(y);
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (OutOfFlow.Pending p : f.pending) pend.add(p.lift(x, y, f.box));
        }
    }

    boolean started() {
        return started;
    }

    /** 次の流れの箱 {@code f} の border-box の上端を {@code y} に置く（float の下へ下げた箱。前の余白とは相殺しない）。 */
    void placeAt(float y, LayoutFragment f) {
        clearY = Float.NEGATIVE_INFINITY; // y は clear の位置以下に来ない（peekY が含む）
        if (!started) {
            started = true;
            leadCount = n;
            leadPending = pend == null ? 0 : pend.size();
        }
        cursor = y - Math.max(0, f.topPos) - Math.min(0, f.topNeg);
        pp = pn = 0;
    }

    /** 上の余白 {@code (tp, tn)} の流れの箱を次に置いたときの border-box の上端（チャンク基準。素通しの箱は除く。clear を含む）。 */
    float peekY(float tp, float tn) {
        return Math.max(hypothetical(tp, tn), clearY);
    }

    /** clear が無いときの、上の余白 {@code (tp, tn)} の箱の border-box の上端（前の余白と相殺した位置。CSS 2.2 §9.5.2 の仮の位置）。 */
    private float hypothetical(float tp, float tn) {
        return started ? cursor + Math.max(pp, tp) + Math.min(pn, tn) : 0;
    }

    /** 次の流れの箱の上端が来るはずの位置（チャンクの上端基準。相殺前の余白は正の最大 ＋ 負の最小で足す）。 */
    float flowY() {
        return started ? cursor + pp + pn : 0;
    }

    /**
     * {@code clear}: 次の流れの箱の border の上端を、clear が無いときの位置（前の余白と自分の上の余白を相殺した位置）が {@code y} に届かなければ
     * {@code y} に置く（clearance。CSS 2.2 §9.5.2。判定は箱の余白が分かってから {@link #add} が行う）。
     */
    void clearTo(float y) {
        clearY = y;
    }

    /**
     * 次に置く箱（{@link #add}）に、囲む相対位置のインライン要素のずれ {@code d}（{dx, dy}。null で 0）を足す（CSS 2.1 §9.2.1.1。置く位置だけで、
     * 流れの位置は変えない。M8-16 ⑮）。
     */
    void inlineRelative(float[] d) {
        inlineRelX = d == null ? 0 : d[0];
        inlineRelY = d == null ? 0 : d[1];
    }

    /**
     * float を流れに影響させずに置く（{@code x}, {@code y} はチャンク基準の border-box の左上）。自分と、囲むインライン要素 {@code in}（無ければ
     * null）の相対位置のずれは置く位置だけに足す（除外領域は変えない。CSS 2.2 §9.4.3）。
     */
    void addFloat(LayoutFragment f, float x, float y, InlineSpans.Open in) {
        if (n == frags.length) {
            frags = java.util.Arrays.copyOf(frags, n * 2);
            xs = java.util.Arrays.copyOf(xs, n * 2);
            ys = java.util.Arrays.copyOf(ys, n * 2);
        }
        frags[n] = f;
        float[] rel = OutOfFlow.relativeOffset(f, s);
        if (rel != null) { x += rel[0]; y += rel[1]; }
        if (in != null) { x += in.relX; y += in.relY; }
        xs[n] = x;
        ys[n++] = y;
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (OutOfFlow.Pending p : f.pending) {
                OutOfFlow.Pending q = p.lift(x, y, f.box);
                for (InlineSpans.Open o = in; o != null; o = o.parent) q = q.through(o.box); // 囲むインライン要素も包含ブロックになれる
                pend.add(q);
            }
        }
    }

    /** 流れの外の子: 今の流れの位置（内容ボックスの左・次の子が来るはずの上端）を静的位置として渡す。 */
    void addOutOfFlow(BoxNode child) {
        if (pend == null) pend = new ArrayList<>();
        pend.add(new OutOfFlow.Pending(child, 0, started ? cursor + pp + pn : 0, Float.NaN, Float.NaN, 0, 0, n, OofPath.of(child))); // 次の子は塊の n 番目
    }

    FlowChunk build(BoxChunk source, ConstraintSpace space, LayoutFragment[][] slots) {
        LayoutFragment[] fs = n == frags.length ? frags : java.util.Arrays.copyOf(frags, n);
        float[] x = n == xs.length ? xs : java.util.Arrays.copyOf(xs, n);
        float[] y = n == ys.length ? ys : java.util.Arrays.copyOf(ys, n);
        OutOfFlow.Pending[] up = pend == null ? null : pend.toArray(OutOfFlow.NONE);
        if (!started) return new FlowChunk(source, space, fs, x, y, 0, lp, ln, lp, ln, true, slots, up, n);
        return new FlowChunk(source, space, fs, x, y, LayoutUnit.snap(cursor), lp, ln, pp, pn, false, slots, up, leadCount, leadPending);
    }
}
