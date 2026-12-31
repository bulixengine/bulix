package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.ColumnOutput;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 外側の列の器で分けた入れ子の段組の容器（BX-309 ①・⑧。CSS Multicol 1 §8.1）。外側の歩き手（{@link Fragmenter}）は、列に丸ごと収まらない入れ子の
 * 段組に当たると、今の列の残りと列の高さを断片化の器（{@link Fragmentainer}）にして段組の容器を組み直させ（{@link #of}）、返った列の並び（行）を
 * 1 つずつ外側の列へ置く。行 {@code j} は border-box の {@code [b[j], b[j+1])} を持つ。最初の行は上の辺を、最後の行は下の辺を持つ
 * （{@link BreakToken} の印で描画が切り口を描き分ける）。
 *
 * <p>組み直しは段組の容器の箱を器つきの制約で整形するだけで、中身の子は全体の断片（{@code whole}）から引くので組み直さない。</p>
 */
final class NestedRows {
    private static final float EPS = Fragmentainer.EPS;

    final Fragmentainer fr;
    private final LayoutFragment whole, stacked;
    private final float[] b;
    private final LayoutFragment[] built;

    private NestedRows(Fragmentainer fr, LayoutFragment whole, LayoutFragment stacked, float[] b) {
        this.fr = fr;
        this.whole = whole;
        this.stacked = stacked;
        this.b = b;
        this.built = new LayoutFragment[b.length - 1];
    }

    /**
     * 入れ子の段組 {@code c}（列の座標の上端 {@code top}、列の下端 {@code limit}）を器で行に分けた形を返す。全体の断片のまま置くなら null:
     * 収まる（{@code fits}）{@code column-fill: auto} の段組は、行が全体の断片と同じ高さか、次の列へ進んで器の残りを使い切った行のときだけ器を
     * 受けた形で置く（WPT multicol-nested-020。LIMITATION(制約): 行が全体の断片より高く列の下端に届かなければ、後ろの中身を下げられないので
     * 全体の断片のまま置く）。分けた最初の行に中身が入らず列の先頭でなければ、丸ごと次の列へ送る（WPT multicol-nested-009）。
     */
    static NestedRows choose(LayoutFragment c, float top, float limit, boolean atStart, boolean fits, List<NestedRows> memo, LayoutSession s) {
        NestedRows r = of(c, limit - top, limit, atStart, memo, s);
        if (r.count() < 2) {
            float h0 = r.height(0);
            boolean full = fits && h0 > c.height + EPS && top + h0 >= limit - EPS;
            return fits && (full || Math.abs(h0 - c.height) <= EPS) ? r : null;
        }
        return !r.startsWithContent() && !atStart && top + c.height > limit + EPS ? null : r;
    }

    /**
     * 入れ子の段組 {@code whole} を、今の器の残り {@code first}（箱の border-box の上端から）と器の高さ {@code next} で分けた行。{@code atStart} は
     * 箱が器の先頭にあるか。{@code memo} は同じ箱の前に問うた器の結果（釣り合わせで同じ器を何度も問う。null なら覚えない）。
     */
    static NestedRows of(LayoutFragment whole, float first, float next, boolean atStart, List<NestedRows> memo, LayoutSession s) {
        Fragmentainer fr = new Fragmentainer(LayoutUnit.snap(Math.max(0, first)), LayoutUnit.snap(Math.max(next, 1)), atStart);
        if (memo != null) for (NestedRows r : memo) if (r.fr.equals(fr)) return r;
        LayoutFragment stacked = s.cache().layout(whole.box, whole.space.withFragmentainer(fr), whole, s);
        NestedRows r = new NestedRows(fr, whole, stacked, bounds(stacked, fr));
        if (memo != null) {
            if (memo.size() >= 8) memo.remove(0);
            memo.add(r);
        }
        return r;
    }

    /**
     * 行の境（border-box の上端から。先頭は 0、末尾は箱の高さ）。中身を置き終えた後の箱の下端が最後の器を超える分（指定した高さ・
     * {@code min-height} の余り・下の辺）も器の切れ目で次の器へ続ける（WPT multicol-breaking-000）。
     */
    private static float[] bounds(LayoutFragment stacked, Fragmentainer fr) {
        float[] br = stacked.fragmentBreaks();
        int n = br == null ? 0 : br.length;
        float end = n == 0 ? fr.first() : br[n - 1] + fr.next();
        int extra = 0;
        for (float e = end; stacked.height > e + Fragmentainer.EPS && n + extra < Fragmentainer.MAX_ROWS; e += fr.next()) extra++;
        float[] b = new float[n + extra + 2];
        for (int i = 0; i < n; i++) b[i + 1] = br[i];
        for (int i = 0; i < extra; i++) b[n + i + 1] = end + i * fr.next();
        b[n + extra + 1] = Math.max(stacked.height, b[n + extra]);
        return b;
    }

    /**
     * 高さ auto の {@code column-fill: auto} の段組か（器の中では列を器の残りまで順に埋めるので、全体を 1 回組んだ形〔釣り合わせる〕と置き方が
     * 違う。WPT multicol-nested-020）。
     */
    static boolean fillsAuto(LayoutFragment whole, LayoutSession s) {
        Style st = whole.box.style;
        return st.rare != null && st.rare.columnFill == PropertyKeywords.ColumnFill.AUTO && !BreakRules.specifiedHeight(whole, s);
    }

    int count() {
        return b.length - 1;
    }

    /** 器の高さをどれだけ伸ばせば行の数が変わり得るか（{@link LayoutFragment#fragmentShortage}。分からなければ NaN）。 */
    float shortage() {
        return stacked.fragmentShortage();
    }

    /** 最初の行に中身（子の断片か行）が入るか。 */
    boolean startsWithContent() {
        LayoutFragment f = stacked;
        if (f.flow != null && f.flow.chunks.length > 0 && f.flow.chunks[0].frags.length > 0) return true;
        if (f.lines == null) return false;
        float bottom = count() > 1 ? b[1] - f.insetTop : Float.POSITIVE_INFINITY;
        for (LineFragment l : f.lines) if (l.y() < bottom - Fragmentainer.EPS) return true;
        return false;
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
            flow = new ChunkedFlow(new FlowChunk[]{f.flow.chunks[j]}, new float[]{0});
        }
        LineFragment[] lines = null;
        if (f.lines != null) {
            List<LineFragment> ls = new ArrayList<>();
            for (LineFragment l : f.lines) {
                if (l.y() >= contentTop - Fragmentainer.EPS && l.y() < contentBottom - Fragmentainer.EPS) ls.add(l.at(l.x(), l.y() - contentTop));
            }
            if (!ls.isEmpty()) lines = ls.toArray(new LineFragment[0]);
        }
        float[] rules = rules(f.columnRules(), top, j == last ? Float.POSITIVE_INFINITY : bottom);
        BreakToken token = new BreakToken(j > 0, j < last);
        // 流れの外の子・外側の ::marker は上端の入る行が持つ
        PlacedFragment[] oof = OofSplit.placedIn(f.oof, 0, j == 0 ? Float.NEGATIVE_INFINITY : top, j == last ? Float.POSITIVE_INFINITY : bottom, top);
        // 制約は器を受けて組んだ形の制約に印を足す（Extras の器と印を両方持つ）
        return LayoutFragment.slice(f, token, LayoutUnit.snap(bottom - top)).inset(f.insetLeft, inset).flow(flow).lines(lines).placed(oof)
                .columns(ColumnOutput.of(rules, null, null, null, Float.POSITIVE_INFINITY)).build();
    }

    /** 線のうち上端が {@code [top, bottom)} にあるものを、行の上端からの座標へ移す。 */
    private static float[] rules(float[] all, float top, float bottom) {
        if (all == null) return null;
        float[] out = new float[all.length];
        int n = 0;
        for (int i = 0; i < all.length; i += 4) {
            if (all[i + 1] < top - Fragmentainer.EPS || all[i + 1] >= bottom - Fragmentainer.EPS) continue;
            out[n] = all[i];
            out[n + 1] = all[i + 1] - top;
            out[n + 2] = all[i + 2];
            out[n + 3] = all[i + 3];
            n += 4;
        }
        return n == 0 ? null : Arrays.copyOf(out, n);
    }
}
