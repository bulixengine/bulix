package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;

/**
 * 上から組む歩き手（{@link Fragmenter}）が子の流れを列の中身の分だけ歩くための補助（BX-309 ⑧。計画書 §1.4 決定 Y: 列 1 本の費用を列の中身に
 * 比例させる）。前の列で終わった子の前置きは {@link BlockBreakToken#from} から飛ばし、列の下端より下の後ろの子はチャンクの上端（{@link FlowChunk#top}）
 * で歩かずに済むかを決める。
 */
final class FlowWalk {
    private FlowWalk() {
    }

    /**
     * 行だけを持つ箱 {@code c}（上端が列の座標 {@code top}。始まっていない）を 1 つの原子に数えるときの下端（{@link Fragmenter} が行と下の辺の
     * 原子に分けて数えたときの最も下の原子の下端と同じ）。子の箱・流れの外の子・float・layout containment・はみ出す行を持てば NaN（数えない）。
     */
    static float wholeBottom(LayoutFragment c, float top, LayoutSession s) {
        if (c.box == null || c.flow != null || c.oof != null || FloatSpace.isFloat(c.box) || BreakRules.containsLayout(c)) return Float.NaN;
        float lb = top + c.insetTop;
        if (c.lines != null && c.lines.length > 0) { // 行は上から積むので、最後の行の下端が最も下
            LineFragment l = c.lines[c.lines.length - 1];
            lb = Math.max(lb, top + c.insetTop + l.y() + l.height());
        }
        float edge = BreakRules.bottomEdge(c, s), content = top + c.height - edge;
        if (lb > content + Fragmentainer.EPS) return Float.NaN;
        return (content - lb > Fragmentainer.EPS ? content : lb) + edge;
    }

    /** {@link #wholeBottom} で数えた箱の、分けない最も高い原子の高さ（上の辺・行・下の辺。{@link ColumnBreaker#tallest}）。 */
    static float tallest(LayoutFragment c, LayoutSession s) {
        float t = Math.max(c.insetTop, BreakRules.bottomEdge(c, s));
        if (c.lines != null) for (LineFragment l : c.lines) t = Math.max(t, l.height());
        return t;
    }

    /** 子の流れ {@code fl} の通し番号 {@code idx} の子を持つチャンクの番号と、その中の番号（上位 32 ビットと下位 32 ビット）。 */
    static long locate(ChunkedFlow fl, int idx) {
        int k = 0, i = idx;
        while (k < fl.chunks.length && i >= fl.chunks[k].frags.length) i -= fl.chunks[k++].frags.length;
        return ((long) k << 32) | (i & 0xffffffffL);
    }

    /** チャンク {@code k} の {@code i} 番目より後ろの子が、全て上端 {@code thr}（親の内容ボックスの上端から）以下で始まらないか。 */
    static boolean restBelow(ChunkedFlow fl, int k, int i, float thr) {
        FlowChunk ch = fl.chunks[k];
        for (int j = i + 1; j < ch.frags.length; j++) if (fl.y(k, j) < thr) return false;
        for (int q = k + 1; q < fl.chunks.length; q++) {
            FlowChunk c = fl.chunks[q];
            if (fl.isKeyed(q)) {
                if (c.top <= c.bottom && fl.chunkY[q] + c.top < thr) return false;
            } else {
                for (int j = 0; j < c.frags.length; j++) if (fl.y(q, j) < thr) return false;
            }
        }
        return true;
    }

    /**
     * 子の流れ {@code fl} を番号 {@code [from, to)} だけ歩いた箱の再開の印（{@link BlockBreakToken}。{@code t} はこの列の印）。次の列の歩き始めは、
     * まだ始まっていない最初の子 {@code first} と、印を持つ最も前の子の手前。
     */
    static BlockBreakToken token(float consumed, float used, int first, boolean rowEnd, ChunkedFlow fl, int from, int to, BlockBreakToken t,
                                 BreakTokens out) {
        if (fl == null) return new BlockBreakToken(consumed, used, first, rowEnd, null, 0, 0, -1, Float.NEGATIVE_INFINITY, null);
        long m = marks(fl, from, to, out);
        int next = Math.min(first, Math.min(to, (int) (m >>> 32)));
        float r = Math.max(from > 0 ? t.fromReach() : Float.NEGATIVE_INFINITY, reach(fl, from, next));
        return new BlockBreakToken(consumed, used, first, rowEnd, null, 0, next, (int) m, r, null);
    }

    /** 番号 {@code [from, to)} の子の下端の最大（親の内容ボックスの上端から。無ければ負の無限）。 */
    static float reach(ChunkedFlow fl, int from, int to) {
        float r = Float.NEGATIVE_INFINITY;
        long at = locate(fl, from);
        int idx = from;
        for (int k = (int) (at >>> 32); k < fl.chunks.length && idx < to; k++) {
            FlowChunk ch = fl.chunks[k];
            for (int i = k == (int) (at >>> 32) ? (int) at : 0; i < ch.frags.length && idx < to; i++, idx++) {
                r = Math.max(r, fl.y(k, i) + ch.frags[i].height);
            }
        }
        return r;
    }

    /** 番号 {@code [from, to)} の子のうち、印 {@code out} を持つ子の最も前と最も後ろの番号（上位と下位 32 ビット。無ければ {@code to} と -1）。 */
    static long marks(ChunkedFlow fl, int from, int to, BreakTokens out) {
        int first = to, last = -1;
        long at = locate(fl, from);
        int idx = from;
        for (int k = (int) (at >>> 32); k < fl.chunks.length && idx < to; k++) {
            FlowChunk ch = fl.chunks[k];
            for (int i = k == (int) (at >>> 32) ? (int) at : 0; i < ch.frags.length && idx < to; i++, idx++) {
                if (out.of(ch.frags[i]) == null) continue;
                first = Math.min(first, idx);
                last = idx;
            }
        }
        return ((long) first << 32) | (last & 0xffffffffL);
    }
}
