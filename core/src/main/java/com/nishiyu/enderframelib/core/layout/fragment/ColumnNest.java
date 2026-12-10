package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 外側の段組の列に入る、入れ子の段組の容器（M8-7 ①。CSS Multicol 1 §8.1）。外側の詰め（{@link ColumnPacking}）は、列に丸ごと収まらない入れ子の
 * 段組に当たると、今の列の残りと列の高さを断片化の器（{@link Fragmentainer}）にして段組の容器を組み直させ（{@link #rows}）、返った列の並び
 * （行）を 1 つずつ外側の列へ置く。切り出す側（{@link ColumnSlicer}）は行ごとの断片（{@link Rows#fragment}）を置く。
 *
 * <p>組み直しは段組の容器の箱を器つきの制約で整形するだけで、中身の子は前回の断片（{@code whole}）から引くので組み直さない。外側の釣り合わせの
 * 探索は同じ器を何度も問うので、器ごとの結果を少しだけ覚える（この詰めの間だけ。フレームをまたいで持たない）。</p>
 */
final class ColumnNest {
    /** 覚える器の数（外側の釣り合わせの二分探索で、前に問うた器を引き直す分）。 */
    private static final int MEMO = 8;
    /** 1 つの入れ子の段組を分ける行の数の上限（低い器に高い中身を詰めるときの止め。{@link ColumnPacking} の列の上限と同じ）。 */
    static final int MAX_ROWS = 1000;

    /** 外側の中身として組んだ、入れ子の段組の全体の断片（器なし）。 */
    final LayoutFragment whole;
    private final LayoutSession s;
    private final Rows[] memo = new Rows[MEMO];
    private int memoNext;

    ColumnNest(LayoutFragment whole, LayoutSession s) {
        this.whole = whole;
        this.s = s;
    }

    /**
     * 今の器の残り {@code first}（箱の border-box の上端から）と器の高さ {@code next} で分けた行。{@code atStart} は箱が器の先頭にあるか。
     */
    Rows rows(float first, float next, boolean atStart) {
        Fragmentainer fr = new Fragmentainer(LayoutUnit.snap(Math.max(0, first)), LayoutUnit.snap(Math.max(next, 1)), atStart);
        for (Rows r : memo) if (r != null && r.fr.equals(fr)) return r;
        LayoutFragment stacked = s.cache().layout(whole.box, whole.space.withFragmentainer(fr), whole, s);
        Rows r = new Rows(fr, whole, stacked, bounds(stacked));
        memo[memoNext] = r;
        memoNext = (memoNext + 1) % MEMO;
        return r;
    }

    /** 行の境（border-box の上端から。先頭は 0、末尾は箱の高さ）。 */
    private static float[] bounds(LayoutFragment stacked) {
        float[] br = stacked.fragmentBreaks();
        int n = br == null ? 0 : br.length;
        float[] b = new float[n + 2];
        for (int i = 0; i < n; i++) b[i + 1] = br[i];
        b[n + 1] = Math.max(stacked.height, n > 0 ? br[n - 1] : 0);
        return b;
    }

    /**
     * 器で分けた入れ子の段組の行。行 {@code j} は border-box の {@code [b[j], b[j+1])} を持つ。最初の行は上の辺を、最後の行は下の辺を持つ
     * （{@link BreakToken} の印で描画が切り口を描き分ける）。
     */
    static final class Rows {
        final Fragmentainer fr;
        private final LayoutFragment whole, stacked;
        private final float[] b;
        private final LayoutFragment[] built;

        Rows(Fragmentainer fr, LayoutFragment whole, LayoutFragment stacked, float[] b) {
            this.fr = fr;
            this.whole = whole;
            this.stacked = stacked;
            this.b = b;
            this.built = new LayoutFragment[b.length - 1];
        }

        int count() {
            return b.length - 1;
        }

        /** 最初の行に中身（子の断片か行）が入るか。 */
        boolean startsWithContent() {
            LayoutFragment f = stacked;
            if (f.flow != null && f.flow.chunks.length > 0 && f.flow.chunks[0].frags.length > 0) return true;
            if (f.lines == null) return false;
            float bottom = count() > 1 ? b[1] - f.insetTop : Float.POSITIVE_INFINITY;
            for (LineFragment l : f.lines) if (l.y() < bottom - ColumnPacking.EPS) return true;
            return false;
        }

        /** 行 {@code j} の上端（border-box の上端から）。 */
        float offset(int j) {
            return b[j];
        }

        float height(int j) {
            return b[j + 1] - b[j];
        }

        /** 行 {@code j} の断片（border-box 基準の自分の座標）。 */
        LayoutFragment fragment(int j) {
            if (built[j] == null) built[j] = build(j);
            return built[j];
        }

        private LayoutFragment build(int j) {
            LayoutFragment f = stacked;
            int last = count() - 1;
            float top = b[j], bottom = b[j + 1];
            float inset = j == 0 ? f.insetTop : 0;
            // 中身の座標（内容ボックスの上端から）での行の上端: 行の中身は、この断片の内容ボックスの上端を 0 として置き直す
            float contentTop = j == 0 ? 0 : top - f.insetTop;
            float contentBottom = j == last ? Float.POSITIVE_INFINITY : bottom - f.insetTop;
            ChunkedFlow flow = null;
            if (f.flow != null && j < f.flow.chunks.length && f.flow.chunks[j].frags.length > 0) {
                flow = new ChunkedFlow(new FlowChunk[]{f.flow.chunks[j]}, new float[]{0}, 0, false);
            }
            LineFragment[] lines = null;
            if (f.lines != null) {
                List<LineFragment> ls = new ArrayList<>();
                for (LineFragment l : f.lines) {
                    if (l.y() >= contentTop - ColumnPacking.EPS && l.y() < contentBottom - ColumnPacking.EPS) ls.add(l.at(l.x(), l.y() - contentTop));
                }
                if (!ls.isEmpty()) lines = ls.toArray(new LineFragment[0]);
            }
            float[] rules = rules(f.columnRules(), top, j == last ? Float.POSITIVE_INFINITY : bottom);
            BreakToken token = new BreakToken(top, j > 0, j < last);
            // 流れの外の子・外側の ::marker は上端の入る行が持つ（M8-7 ②）
            PlacedFragment[] oof = ColumnSlicer.placedIn(f.oof, 0, j == 0 ? Float.NEGATIVE_INFINITY : top, j == last ? Float.POSITIVE_INFINITY : bottom, top);
            return new LayoutFragment(whole.box, whole.space.withBreakToken(token), f.width, LayoutUnit.snap(bottom - top), f.marginLeft,
                    0, 0, 0, 0, f.insetLeft, inset, false, flow, lines, null, oof, Float.NaN, Floats.Space.EMPTY,
                    ColumnOutput.of(rules, null));
        }

        /** 線のうち上端が {@code [top, bottom)} にあるものを、行の上端からの座標へ移す。 */
        private static float[] rules(float[] all, float top, float bottom) {
            if (all == null) return null;
            float[] out = new float[all.length];
            int n = 0;
            for (int i = 0; i < all.length; i += 4) {
                if (all[i + 1] < top - ColumnPacking.EPS || all[i + 1] >= bottom - ColumnPacking.EPS) continue;
                out[n] = all[i];
                out[n + 1] = all[i + 1] - top;
                out[n + 2] = all[i + 2];
                out[n + 3] = all[i + 3];
                n += 4;
            }
            return n == 0 ? null : Arrays.copyOf(out, n);
        }
    }
}
