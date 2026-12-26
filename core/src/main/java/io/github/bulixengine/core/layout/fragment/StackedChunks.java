package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.kernel.LayoutUnit;

/**
 * ブロックの流れの子のチャンクを縦に並べ、チャンク境界を跨いで余白を相殺した結果（1 回の整形の間だけの作業域）。
 *
 * <p>チャンク（{@link FlowChunk}）は前のチャンクに依らない相対値だけを持つので、前のチャンクの終わりの余白と隣り合う物――チャンクの頭の
 * 素通しの箱と、流れの箱が始まる前に置いた流れの外の箱の静的位置――の位置はここで解く。どこで子を塊に分けても同じ位置になる
 * （{@code ChunkDivisionTest}）。</p>
 */
final class StackedChunks {
    final float[] chunkY;
    float contentH, leadPos, leadNeg, trailPos, trailNeg;
    /** 最初に流れの箱が始まったチャンク（無ければチャンクの数。行だけの流れは 1 つのチャンクと数える）。 */
    int firstStarted;
    /** 素通しの箱を前のチャンクの余白と相殺した位置（{@link ChunkedFlow#y}。無ければ null）。 */
    float[][] carriedY;
    /** チャンクの流れの箱が始まる前の静的位置のずれ（{@link #leadShift}。ずれの無いチャンクと、全て無ければ全体が null）。 */
    private float[][] leadShift;

    /** 行だけの流れ（高さ {@code contentH}）。 */
    StackedChunks(float contentH) {
        this.chunkY = null;
        this.contentH = contentH;
        this.firstStarted = contentH > 0 ? 0 : 1;
    }

    private StackedChunks(int n) {
        this.chunkY = new float[n];
        this.firstStarted = n;
    }

    /** 流れの中身の全部を {@code d} だけ下げる（外側のマーカーが最初の行より高い。{@link OutsideMarker#push}）。 */
    void push(float d) {
        if (d <= 0 || !started()) return;
        for (int k = 0; k < chunkY.length; k++) chunkY[k] += d;
        contentH += d;
    }

    /** 流れの箱が始まったか（始まらなければ、余白は箱の上下で隣り合う）。 */
    boolean started() {
        return firstStarted < (chunkY == null ? 1 : chunkY.length);
    }

    /** チャンク {@code fc} の {@link FlowChunk#pending} の先頭から、流れの箱が始まる前に積んだ物の数。 */
    static int leading(FlowChunk fc) {
        return fc.pending == null ? 0 : fc.through ? fc.pending.length : fc.leadPending;
    }

    /** チャンク {@code k} の、流れの箱が始まる前に積んだ {@code i} 番目の静的位置を、親の内容ボックス基準の位置へずらす縦の量。 */
    float leadShift(int k, int i) {
        return leadShift == null || leadShift[k] == null ? 0 : leadShift[k][i];
    }

    static StackedChunks of(FlowChunk[] chunks, boolean collapseTop, boolean collapseBottom) {
        StackedChunks a = new StackedChunks(chunks.length);
        float y = 0, pp = 0, pn = 0;
        for (int k = 0; k < chunks.length; k++) {
            FlowChunk fc = chunks[k];
            boolean started = a.started();
            a.lead(fc, k, y, started ? pp : a.leadPos, started ? pn : a.leadNeg, collapseTop);
            if (fc.through) {
                if (!started) { a.leadPos = Math.max(a.leadPos, fc.leadPos); a.leadNeg = Math.min(a.leadNeg, fc.leadNeg); }
                else { pp = Math.max(pp, fc.leadPos); pn = Math.min(pn, fc.leadNeg); }
                a.chunkY[k] = y;
                continue;
            }
            if (!started) {
                a.firstStarted = k;
                float lp = Math.max(a.leadPos, fc.leadPos), ln = Math.min(a.leadNeg, fc.leadNeg);
                if (collapseTop) { a.leadPos = lp; a.leadNeg = ln; y = 0; }
                else { y = lp + ln; a.leadPos = a.leadNeg = 0; }
            } else {
                y += Math.max(pp, fc.leadPos) + Math.min(pn, fc.leadNeg);
            }
            a.chunkY[k] = y;
            y += fc.height;
            pp = fc.trailPos;
            pn = fc.trailNeg;
        }
        if (!a.started()) {
            a.contentH = collapseTop ? 0 : Math.max(0, a.leadPos + a.leadNeg);
            if (!collapseTop) a.leadPos = a.leadNeg = 0;
        } else if (collapseBottom) {
            a.contentH = y;
            a.trailPos = pp;
            a.trailNeg = pn;
        } else {
            a.contentH = y + pp + pn;
        }
        a.contentH = LayoutUnit.snap(a.contentH);
        return a;
    }

    /** チャンク {@code k} の、流れの箱が始まる前の物の位置を解く（前のチャンクの border-box の下端 {@code base} と終わりの余白 {@code (cp, cn)}）。 */
    private void lead(FlowChunk fc, int k, float base, float cp, float cn, boolean collapseTop) {
        int pre = fc.through ? fc.frags.length : fc.leadCount;
        float[] carried = pre == 0 ? null : carried(fc, pre, base, cp, cn);
        if (carried != null) {
            if (carriedY == null) carriedY = new float[chunkY.length][];
            carriedY[k] = carried;
        }
        int n = leading(fc);
        float[] shift = n == 0 ? null : shifts(fc, pre, n, base, cp, cn, collapseTop, carried);
        if (shift == null) return;
        if (leadShift == null) leadShift = new float[chunkY.length][];
        leadShift[k] = shift;
    }

    /**
     * チャンクの最初の流れの箱より前にある素通しの箱（高さ 0 で上下の余白が隣り合う箱）の、チャンクを跨いだ余白と相殺した位置（親の内容ボックス
     * 基準。前のチャンクの終わりの余白・流れが始まる前なら親の先頭の余白と相殺する。CSS 2 §8.3.1）。チャンクの中の位置
     * （{@link ChunkBuilder}）はチャンクの頭から相殺しているので、跨いだ余白の分だけずらす。素通しでない子（float）は NaN、流れが始まる前で
     * 跨ぐ余白が無ければ null（チャンクの中の位置のまま）。
     */
    private float[] carried(FlowChunk fc, int pre, float base, float cp, float cn) {
        if (!started() && cp == 0 && cn == 0) return null;
        float[] out = new float[pre];
        float lp = cp, ln = cn, llp = 0, lln = 0;
        for (int i = 0; i < pre; i++) {
            LayoutFragment f = fc.frags[i];
            if (!f.collapseThrough) { // float は流れの余白に効かない
                out[i] = Float.NaN;
                continue;
            }
            float delta = base + Math.max(lp, f.topPos) + Math.min(ln, f.topNeg) - (Math.max(llp, f.topPos) + Math.min(lln, f.topNeg));
            float sp = Math.max(f.topPos, f.bottomPos), sn = Math.min(f.topNeg, f.bottomNeg);
            lp = Math.max(lp, sp);
            ln = Math.min(ln, sn);
            llp = Math.max(llp, sp);
            lln = Math.min(lln, sn);
            out[i] = LayoutUnit.snap(fc.y[i] + delta);
        }
        return out;
    }

    /**
     * チャンクの流れの箱が始まる前に積んだ {@code n} 個の静的位置のずれ（全て 0 なら null）。子の間に置いた箱は、流れが始まる前なら親の内容ボックスの上端（CSS 2.2 §10.6.4 の
     * 仮の箱は余白の前）、始まった後なら前のチャンクの終わりの余白とそこまでの素通しの箱の余白を相殺した下（同じチャンクの中の
     * {@link ChunkBuilder#addOutOfFlow} と同じ）。素通しの箱の中の箱は、その箱の位置（{@link ChunkedFlow#y}）に付いて動く。
     */
    private float[] shifts(FlowChunk fc, int pre, int n, float base, float cp, float cn, boolean collapseTop, float[] carried) {
        boolean started = started();
        float[] out = null;
        float lp = cp, ln = cn;
        int next = 0, owner = 0; // 余白を足し終えた子の数・中に箱を持つ子（どちらも文書の順に進む）
        for (int j = 0; j < n; j++) {
            OutOfFlow.Pending p = fc.pending[j];
            float y;
            if (p.next() >= 0) {
                for (; next < p.next(); next++) {
                    LayoutFragment f = fc.frags[next];
                    if (!f.collapseThrough) continue;
                    lp = Math.max(lp, Math.max(f.topPos, f.bottomPos));
                    ln = Math.min(ln, Math.min(f.topNeg, f.bottomNeg));
                }
                if (!started) continue;
                y = base + lp + ln;
            } else {
                int i = owner;
                while (i < pre && fc.frags[i].box != p.via()) i++;
                if (i == pre) continue; // 箱を持たない匿名の行の塊（混在の流れ。チャンクは 1 つで、跨ぐ余白は無い）
                owner = i;
                float top = !started && collapseTop && fc.frags[i].collapseThrough ? 0
                        : carried != null && !Float.isNaN(carried[i]) ? carried[i] : fc.y[i];
                y = top + (p.y() - fc.y[i]);
            }
            if (y == p.y()) continue;
            if (out == null) out = new float[n];
            out[j] = y - p.y();
        }
        return out;
    }
}
