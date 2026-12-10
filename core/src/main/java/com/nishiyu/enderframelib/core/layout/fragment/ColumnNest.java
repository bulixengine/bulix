package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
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
    /**
     * 箱の上端から、箱の下端と中身の下端（箱をはみ出す子孫を含む。M8-7 ⑤）の大きい方まで。外側の列に丸ごと収まるかはこれで問う: はみ出す中身
     * （スパナーの子など）も外側の列の切れ目で次の器へ続く（WPT spanner-fragmentation-004）。
     */
    final float reach;
    private final LayoutSession s;
    private final Rows[] memo = new Rows[MEMO];
    private int memoNext;

    ColumnNest(LayoutFragment whole, LayoutSession s) {
        this.whole = whole;
        this.s = s;
        this.reach = reach(whole);
    }

    /**
     * 断片 {@code f} の上端から、箱の下端と行・子の断片（はみ出す子孫を含む）の下端の大きい方まで。スクロールコンテナ・切り抜く箱の中は数えず、
     * 流れの外の子も数えない（流れの外の箱は列で分けない）。
     */
    private static float reach(LayoutFragment f) {
        float r = f.height;
        if (f.lines != null) for (LineFragment l : f.lines) r = Math.max(r, f.insetTop + l.y() + l.height());
        if (f.flow != null) {
            float[] acc = {r};
            f.flow.forEach((c, cx, cy) -> acc[0] = Math.max(acc[0], f.insetTop + cy + (clips(c) ? c.height : reach(c))));
            r = acc[0];
        }
        return r;
    }

    private static boolean clips(LayoutFragment f) {
        return f.box != null && (f.box.style.facts.overflowX != Overflow.VISIBLE || f.box.style.facts.overflowY != Overflow.VISIBLE);
    }

    /**
     * 今の器の残り {@code first}（箱の border-box の上端から）と器の高さ {@code next} で分けた行。{@code atStart} は箱が器の先頭にあるか。
     */
    Rows rows(float first, float next, boolean atStart) {
        Fragmentainer fr = new Fragmentainer(LayoutUnit.snap(Math.max(0, first)), LayoutUnit.snap(Math.max(next, 1)), atStart);
        for (Rows r : memo) if (r != null && r.fr.equals(fr)) return r;
        LayoutFragment stacked = s.cache().layout(whole.box, whole.space.withFragmentainer(fr), whole, s);
        Rows r = new Rows(fr, whole, stacked, bounds(stacked, fr));
        memo[memoNext] = r;
        memoNext = (memoNext + 1) % MEMO;
        return r;
    }

    /**
     * 行の境（border-box の上端から。先頭は 0、末尾は箱の高さ）。中身を置き終えた後の箱の下端が最後の器を超える分（指定した高さ・
     * {@code min-height} の余り・下の辺。M8-7 ⑤）も器の切れ目で次の器へ続ける（WPT multicol-breaking-000）。
     */
    private static float[] bounds(LayoutFragment stacked, Fragmentainer fr) {
        float[] br = stacked.fragmentBreaks();
        int n = br == null ? 0 : br.length;
        float end = n == 0 ? fr.first() : br[n - 1] + fr.next();
        int extra = 0;
        for (float e = end; stacked.height > e + ColumnPacking.EPS && n + extra < MAX_ROWS; e += fr.next()) extra++;
        float[] b = new float[n + extra + 2];
        for (int i = 0; i < n; i++) b[i + 1] = br[i];
        for (int i = 0; i < extra; i++) b[n + i + 1] = end + i * fr.next();
        b[n + extra + 1] = Math.max(stacked.height, b[n + extra]);
        return b;
    }

    /**
     * 高さ auto の {@code column-fill: auto} の段組か（断片化の器の中では列を器の残りまで順に埋めるので、全体を 1 回組んだ形〔釣り合わせる〕と
     * 置き方が違う。WPT multicol-nested-020）。
     */
    boolean fillsAuto() {
        Style st = whole.box.style;
        return st.rare != null && st.rare.columnFill == PropertyKeywords.ColumnFill.AUTO && !ColumnAtoms.specifiedHeight(whole, s);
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
