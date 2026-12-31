package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * グリッドのトラックの寸法の解決（CSS Grid 2 §11.4〜§11.8。BX-310 ②）。純粋な static 関数で、1 回の整形の間だけの配列を使う。
 *
 * <ol>
 *   <li>初期化（§11.4）: 固定長の min は基準の大きさ、固定長の max は伸びの上限、それ以外の上限は無限</li>
 *   <li>1 本だけにまたがる項目（§11.5 の 2）。{@code fr} のトラックの項目は 4 で扱う</li>
 *   <li>{@code fr} をまたがない複数の項目を、またがる数の小さい組から（§11.5 の 3）: 内在の下限・内容の下限・max-content の下限・内在の上限・
 *       max-content の上限の 5 段で、足りない分を §11.5.1 の配り方で配る</li>
 *   <li>{@code fr} をまたがる項目を 1 組で（§11.5 の 4）: 下限の 3 段だけを、{@code fr} のトラックへ係数の比で配る</li>
 *   <li>無限の上限を基準の大きさへ（§11.5 の 5）→ 上限まで伸ばす（§11.6）→ {@code fr} を広げる（§11.7）→ auto を伸ばす（§11.8）</li>
 * </ol>
 *
 * <p>何が壊れていたか（直す前の {@code GridTracks#size}）: 複数にまたがる項目を項目の順に 1 回だけ見て、足りない分を内在のトラックに等分し、
 * {@code fr} をまたぐ項目は捨てていた。またがる数の順に解かないので、2 本の項目の後に 3 本の項目が来る並びで結果が項目の順に依り、
 * {@code min-content} と {@code max-content} の下限の区別も無かった。min-content の制約で解くと max-content の寄与を min-content へ
 * 置き換え、{@code max-content} のトラックが縮んでいた。不定の空間の 1fr は 1 本だけの項目からしか求めていなかった。</p>
 */
final class GridTrackSizing {
    private GridTrackSizing() { }

    private static final float INF = Float.POSITIVE_INFINITY;
    private static final float EPS = 0.001f;

    /** 寸法を解く制約: 確定・不定（max-content の制約）・min-content の制約。 */
    private enum Constraint { DEFINITE, MAX_CONTENT, MIN_CONTENT }

    /** 配る先の寸法（基準の大きさ / 伸びの上限）と、寄与の種類。 */
    private enum Step { INTRINSIC_MIN, CONTENT_MIN, MAX_CONTENT_MIN, INTRINSIC_MAX, MAX_CONTENT_MAX }

    /**
     * トラックの寸法を解く。{@code available} は内容ボックスの長さ（不定なら NaN）、{@code minOnly} なら min-content の制約で解く
     * （内在サイズの min）。
     */
    static float[] size(List<GridTracks.Def> defs, List<GridItem> items, boolean columns, float available, float gap, Alignment distribution,
                        boolean minOnly) {
        int n = defs.size();
        Constraint c = minOnly ? Constraint.MIN_CONTENT : Float.isNaN(available) ? Constraint.MAX_CONTENT : Constraint.DEFINITE;
        Tracks t = new Tracks(defs, gap);
        for (int i = 0; i < n; i++) { // §11.4
            GridTracks.Def d = defs.get(i);
            t.base[i] = d.min().kind() == GridTracks.Kind.FIXED ? d.min().value() : 0;
            t.limit[i] = d.max().kind() == GridTracks.Kind.FIXED ? Math.max(t.base[i], d.max().value()) : INF;
        }
        List<GridItem> spanning = new ArrayList<>(), flexible = new ArrayList<>();
        for (GridItem it : items) {
            int start = it.start(columns), span = it.span(columns);
            if (start < 0 || start + span > n) continue;
            if (t.crossesFlexible(start, span)) flexible.add(it);
            else if (span == 1) single(t, it, columns, c);
            else spanning.add(it);
        }
        spanning.sort((a, b) -> Integer.compare(a.span(columns), b.span(columns)));
        for (int from = 0; from < spanning.size(); ) { // §11.5 の 3: またがる数の小さい組から
            int to = from, span = spanning.get(from).span(columns);
            while (to < spanning.size() && spanning.get(to).span(columns) == span) to++;
            List<GridItem> group = spanning.subList(from, to);
            for (Step step : Step.values()) distribute(t, group, columns, c, step, false);
            from = to;
        }
        if (!flexible.isEmpty()) { // §11.5 の 4: fr をまたがる項目は下限だけを fr のトラックへ
            distribute(t, flexible, columns, c, Step.INTRINSIC_MIN, true);
            distribute(t, flexible, columns, c, Step.CONTENT_MIN, true);
            distribute(t, flexible, columns, c, Step.MAX_CONTENT_MIN, true);
        }
        for (int i = 0; i < n; i++) if (t.limit[i] == INF) t.limit[i] = t.base[i]; // §11.5 の 5
        for (int i = 0; i < n; i++) if (t.limit[i] < t.base[i]) t.limit[i] = t.base[i];

        float gaps = gap * Math.max(0, n - 1);
        if (c == Constraint.MAX_CONTENT) { // §11.6: 不定の空間は無限に伸ばせる（上限まで）
            System.arraycopy(t.limit, 0, t.base, 0, n);
        } else if (c == Constraint.DEFINITE) {
            upToLimits(t.base, t.limit, available - gaps - GridTracks.sum(t.base));
        }
        expandFlexible(t, items, columns, c, available - gaps);
        if (c == Constraint.DEFINITE && (distribution == null || distribution == Alignment.NORMAL || distribution == Alignment.STRETCH)) {
            List<Integer> autos = new ArrayList<>(); // §11.8: auto のトラックへ残りを等分する
            for (int i = 0; i < n; i++) if (defs.get(i).max().kind() == GridTracks.Kind.AUTO) autos.add(i);
            float free = available - gaps - GridTracks.sum(t.base);
            if (free > 0 && !autos.isEmpty()) for (int i : autos) t.base[i] += free / autos.size();
        }
        return t.base;
    }

    /** 1 本だけにまたがる項目（§11.5 の 2）。 */
    private static void single(Tracks t, GridItem it, boolean columns, Constraint c) {
        int i = it.start(columns);
        GridTracks.Def d = t.defs.get(i);
        float minC = it.minContribution(columns), maxC = it.maxContribution(columns);
        switch (d.min().kind()) {
            case MIN_CONTENT -> t.base[i] = Math.max(t.base[i], minC);
            case MAX_CONTENT -> t.base[i] = Math.max(t.base[i], maxC);
            case AUTO -> t.base[i] = Math.max(t.base[i], minimum(t, it, columns, c, i, 1));
            default -> { }
        }
        float g = switch (d.max().kind()) {
            case MIN_CONTENT -> minC;
            case MAX_CONTENT, AUTO -> maxC;
            case FIT_CONTENT -> Math.min(maxC, Math.max(t.base[i], d.max().value()));
            default -> Float.NaN;
        };
        if (!Float.isNaN(g)) t.limit[i] = t.limit[i] == INF ? g : Math.max(t.limit[i], g);
        if (t.limit[i] < t.base[i]) t.limit[i] = t.base[i];
    }

    /**
     * auto の下限のトラックへ入れる寄与（§11.5 の 2・3）: 確定した空間では最小の寄与、min-content の制約では限った min-content、
     * max-content の制約では限った max-content（またがるトラックの max が全て固定長ならその和で限り、最小の寄与より小さくしない）。
     * 最小の寄与は、{@code min-*} の指定・スクロールコンテナの値があればそれ、無ければ自動の最小（§6.6）: min が auto のトラックを
     * またがない・複数のトラックにまたがって {@code fr} のトラックを含むなら 0（余白・枠線・パディングだけ）、それ以外は内容に基づく最小
     * （min-content の寄与。またがるトラックの max が全て固定長ならその和で限る）。
     */
    private static float minimum(Tracks t, GridItem it, boolean columns, Constraint c, int start, int span) {
        float fixed = t.fixedMaxSum(start, span), minC = it.minContribution(columns);
        float explicit = it.explicitMinimum(columns);
        float floor;
        if (!Float.isNaN(explicit)) floor = explicit;
        else if (!t.spansAutoMin(start, span) || span > 1 && t.crossesFlexible(start, span)) floor = it.edges(columns); // 自動の最小は 0（§6.6）
        else floor = Float.isNaN(fixed) ? minC : Math.min(minC, fixed);
        if (c == Constraint.DEFINITE) return floor;
        float v = c == Constraint.MIN_CONTENT ? minC : it.maxContribution(columns);
        return Float.isNaN(fixed) ? Math.max(floor, v) : Math.max(floor, Math.min(v, fixed));
    }

    /**
     * §11.5.1 の配り方: 組 {@code group} の各項目の、段 {@code step} の寄与の足りない分を、またがるトラックのうち段の対象に配る
     * （上限まで等分 → 余れば上限を越えて）。各トラックの増分は項目ごとの最大で、組の全ての項目を見てから足す。{@code flexible} なら
     * 対象は fr のトラックで、係数の和が 1 以上なら係数の比で配る（§11.5 の 4）。
     */
    private static void distribute(Tracks t, List<GridItem> group, boolean columns, Constraint c, Step step, boolean flexible) {
        boolean toLimit = step == Step.INTRINSIC_MAX || step == Step.MAX_CONTENT_MAX;
        if (toLimit) for (int i = 0; i < t.n; i++) if (t.limit[i] != INF && t.limit[i] < t.base[i]) t.limit[i] = t.base[i];
        float[] planned = new float[t.n];
        boolean[] hit = new boolean[t.n];
        boolean any = false;
        for (GridItem it : group) {
            int start = it.start(columns), span = it.span(columns);
            int[] affected = affected(t, start, span, step, c, flexible);
            if (affected.length == 0) continue;
            any = true;
            for (int i : affected) hit[i] = true;
            float contribution = switch (step) {
                case INTRINSIC_MIN -> minimum(t, it, columns, c, start, span);
                case CONTENT_MIN, INTRINSIC_MAX -> it.minContribution(columns);
                case MAX_CONTENT_MIN, MAX_CONTENT_MAX -> it.maxContribution(columns);
            };
            float covered = t.gap * (span - 1);
            for (int i = start; i < start + span; i++) covered += toLimit ? (t.limit[i] == INF ? t.base[i] : t.limit[i]) : t.base[i];
            float extra = contribution - covered;
            if (extra <= EPS) continue;
            float[] inc = flexible ? byFlexFactor(t, affected, extra) : spread(t, affected, extra, step, toLimit);
            for (int k = 0; k < affected.length; k++) planned[affected[k]] = Math.max(planned[affected[k]], inc[k]);
        }
        if (!any) return;
        for (int i = 0; i < t.n; i++) { // 配る先の寸法へ足す（無限の上限は基準の大きさ＋増分。§11.5.1 の 3）
            if (!hit[i]) continue;
            if (!toLimit) {
                t.base[i] += planned[i];
                if (t.limit[i] != INF && t.limit[i] < t.base[i]) t.limit[i] = t.base[i];
            } else if (t.limit[i] == INF) {
                t.limit[i] = t.base[i] + planned[i];
                if (step == Step.INTRINSIC_MAX) t.growable[i] = true; // 次の段（max-content の上限）では上限で止めない
            } else {
                t.limit[i] += planned[i];
            }
        }
        if (step == Step.MAX_CONTENT_MAX) Arrays.fill(t.growable, false);
    }

    /** 段 {@code step} で配る先のトラック（{@code flexible} なら fr のトラック。§11.5 の 3・4）。 */
    private static int[] affected(Tracks t, int start, int span, Step step, Constraint c, boolean flexible) {
        int[] out = new int[span];
        int k = 0;
        for (int i = start; i < start + span; i++) {
            GridTracks.Def d = t.defs.get(i);
            if (flexible && d.max().kind() != GridTracks.Kind.FR) continue;
            GridTracks.Kind min = d.min().kind(), max = d.max().kind();
            boolean hit = switch (step) {
                case INTRINSIC_MIN -> min == GridTracks.Kind.AUTO || min == GridTracks.Kind.MIN_CONTENT || min == GridTracks.Kind.MAX_CONTENT;
                case CONTENT_MIN -> min == GridTracks.Kind.MIN_CONTENT || min == GridTracks.Kind.MAX_CONTENT;
                case MAX_CONTENT_MIN -> min == GridTracks.Kind.MAX_CONTENT || min == GridTracks.Kind.AUTO && c == Constraint.MAX_CONTENT;
                case INTRINSIC_MAX -> max == GridTracks.Kind.AUTO || max == GridTracks.Kind.MIN_CONTENT || max == GridTracks.Kind.MAX_CONTENT
                        || max == GridTracks.Kind.FIT_CONTENT;
                case MAX_CONTENT_MAX -> max == GridTracks.Kind.AUTO || max == GridTracks.Kind.MAX_CONTENT || max == GridTracks.Kind.FIT_CONTENT;
            };
            if (hit) out[k++] = i;
        }
        return Arrays.copyOf(out, k);
    }

    /**
     * 足りない分 {@code extra} を {@code affected} へ配った各トラックの増分（§11.5.1 の 2・3）: 上限まで等分して止め、余りは上限を
     * 越えて配る（下限の段は max が内在のトラック〈max-content の段は max-content の max〉へ、無ければ全てへ。上限の段は全てへ）。
     * {@code fit-content()} の上限は引数で止める。
     */
    private static float[] spread(Tracks t, int[] affected, float extra, Step step, boolean toLimit) {
        int m = affected.length;
        float[] inc = new float[m], cap = new float[m];
        for (int k = 0; k < m; k++) {
            int i = affected[k];
            if (toLimit) {
                float size = t.limit[i] == INF ? t.base[i] : t.limit[i];
                cap[k] = t.growable[i] ? fitCap(t, i, size) : 0;
            } else {
                float lim = Math.min(t.limit[i], fitArg(t, i));
                cap[k] = lim == INF ? INF : Math.max(0, lim - t.base[i]);
            }
        }
        extra = equally(inc, cap, extra);
        if (extra <= EPS) return inc;
        boolean[] beyond = new boolean[m];
        boolean anyBeyond = false;
        for (int k = 0; k < m; k++) {
            GridTracks.Kind max = t.defs.get(affected[k]).max().kind();
            beyond[k] = switch (step) {
                case INTRINSIC_MIN, CONTENT_MIN -> max == GridTracks.Kind.AUTO || max == GridTracks.Kind.MIN_CONTENT
                        || max == GridTracks.Kind.MAX_CONTENT || max == GridTracks.Kind.FIT_CONTENT;
                case MAX_CONTENT_MIN -> max == GridTracks.Kind.AUTO || max == GridTracks.Kind.MAX_CONTENT;
                default -> true;
            };
            anyBeyond |= beyond[k];
        }
        for (int k = 0; k < m; k++) {
            int i = affected[k];
            boolean take = !anyBeyond || beyond[k];
            float size = toLimit ? (t.limit[i] == INF ? t.base[i] : t.limit[i]) + inc[k] : 0;
            cap[k] = !take ? inc[k] : toLimit ? inc[k] + fitCap(t, i, size) : INF;
        }
        boolean open = false;
        for (int k = 0; k < m; k++) open |= cap[k] > inc[k] + EPS;
        if (!open) for (int k = 0; k < m; k++) cap[k] = (!anyBeyond || beyond[k]) ? INF : inc[k]; // fit-content の止めで配れなければ止めない
        equally(inc, cap, extra);
        return inc;
    }

    /** {@code fit-content()} の max の引数（それ以外は無限）。 */
    private static float fitArg(Tracks t, int i) {
        GridTracks.Size max = t.defs.get(i).max();
        return max.kind() == GridTracks.Kind.FIT_CONTENT ? max.value() : INF;
    }

    /** 伸びの上限を {@code size} から伸ばせる量（{@code fit-content()} は引数まで。それ以外は無限）。 */
    private static float fitCap(Tracks t, int i, float size) {
        float arg = fitArg(t, i);
        return arg == INF ? INF : Math.max(0, arg - size);
    }

    /** {@code extra} を、{@code cap} に届いたものを止めながら等分して {@code inc} へ足す。返り値は配れなかった残り。 */
    private static float equally(float[] inc, float[] cap, float extra) {
        int m = inc.length;
        for (int guard = 0; guard <= m && extra > EPS; guard++) {
            int open = 0;
            for (int k = 0; k < m; k++) if (inc[k] < cap[k] - EPS) open++;
            if (open == 0) break;
            float share = extra / open, used = 0;
            for (int k = 0; k < m; k++) {
                if (inc[k] >= cap[k] - EPS) continue;
                float add = Math.min(share, cap[k] - inc[k]);
                inc[k] += add;
                used += add;
            }
            extra -= used;
        }
        return extra;
    }

    /** fr のトラックへ係数の比で配る（係数の和が 1 未満なら等分。§11.5 の 4）。 */
    private static float[] byFlexFactor(Tracks t, int[] affected, float extra) {
        float sum = 0;
        for (int i : affected) sum += t.defs.get(i).max().value();
        float[] inc = new float[affected.length];
        for (int k = 0; k < affected.length; k++) {
            inc[k] = sum >= 1 ? extra * t.defs.get(affected[k]).max().value() / sum : extra / affected.length;
        }
        return inc;
    }

    /** {@code free} を上限に届くまで等分する（§11.6）。上限に届いたトラックの分は残りに回す。 */
    private static void upToLimits(float[] base, float[] limit, float free) {
        float[] inc = new float[base.length], cap = new float[base.length];
        for (int i = 0; i < base.length; i++) cap[i] = Math.max(0, limit[i] - base[i]);
        if (free > 0) equally(inc, cap, free);
        for (int i = 0; i < base.length; i++) base[i] += inc[i];
    }

    /** §11.7: fr のトラックを広げる。確定した空間は残りを分け、不定の空間は各トラックと fr をまたぐ項目の内容を収める最大の 1fr。 */
    private static void expandFlexible(Tracks t, List<GridItem> items, boolean columns, Constraint c, float space) {
        boolean any = false;
        for (GridTracks.Def d : t.defs) any |= d.max().kind() == GridTracks.Kind.FR;
        if (!any || c == Constraint.MIN_CONTENT) return; // min-content の制約では 1fr は 0（基準の大きさのまま）
        float fraction;
        if (c == Constraint.DEFINITE) {
            fraction = space <= 0 ? 0 : frSize(t, 0, t.n, space);
        } else {
            fraction = 0;
            for (int i = 0; i < t.n; i++) {
                GridTracks.Def d = t.defs.get(i);
                if (d.max().kind() == GridTracks.Kind.FR) fraction = Math.max(fraction, d.max().value() > 1 ? t.base[i] / d.max().value() : t.base[i]);
            }
            for (GridItem it : items) {
                int start = it.start(columns), span = it.span(columns);
                if (start < 0 || start + span > t.n || !t.crossesFlexible(start, span)) continue;
                fraction = Math.max(fraction, frSize(t, start, start + span, it.maxContribution(columns) - t.gap * (span - 1)));
            }
        }
        for (int i = 0; i < t.n; i++) {
            GridTracks.Def d = t.defs.get(i);
            if (d.max().kind() == GridTracks.Kind.FR) t.base[i] = Math.max(t.base[i], fraction * d.max().value());
        }
    }

    /**
     * §11.7.1 の 1fr の大きさ: トラック {@code [from, to)} で {@code space} を満たす。fr 分より大きな基準の大きさを持つトラックは固定扱いに
     * して解き直す。係数の和が 1 未満なら 1 で割る。
     */
    private static float frSize(Tracks t, int from, int to, float space) {
        boolean[] inflexible = new boolean[to - from];
        for (int guard = 0; guard <= to - from; guard++) {
            float leftover = space, frSum = 0;
            for (int i = from; i < to; i++) {
                GridTracks.Def d = t.defs.get(i);
                if (d.max().kind() == GridTracks.Kind.FR && !inflexible[i - from]) frSum += d.max().value();
                else leftover -= t.base[i];
            }
            if (frSum <= 0) return 0;
            float fraction = Math.max(0, leftover) / Math.max(1, frSum);
            boolean changed = false;
            for (int i = from; i < to; i++) {
                GridTracks.Def d = t.defs.get(i);
                if (d.max().kind() == GridTracks.Kind.FR && !inflexible[i - from] && fraction * d.max().value() < t.base[i]) {
                    inflexible[i - from] = true;
                    changed = true;
                }
            }
            if (!changed) return fraction;
        }
        return 0;
    }

    /** 1 回の解決の作業域: 定義・基準の大きさ・伸びの上限・上限まで止めない印。 */
    private static final class Tracks {
        final List<GridTracks.Def> defs;
        final int n;
        final float gap;
        final float[] base, limit;
        final boolean[] growable;

        Tracks(List<GridTracks.Def> defs, float gap) {
            this.defs = defs;
            this.n = defs.size();
            this.gap = gap;
            base = new float[n];
            limit = new float[n];
            growable = new boolean[n];
        }

        boolean crossesFlexible(int start, int span) {
            for (int i = start; i < start + span; i++) if (defs.get(i).max().kind() == GridTracks.Kind.FR) return true;
            return false;
        }

        boolean spansAutoMin(int start, int span) {
            for (int i = start; i < start + span; i++) if (defs.get(i).min().kind() == GridTracks.Kind.AUTO) return true;
            return false;
        }

        /** またがるトラックの max が全て固定長ならその和（間の gap を含む）。そうでなければ NaN。 */
        float fixedMaxSum(int start, int span) {
            float sum = gap * (span - 1);
            for (int i = start; i < start + span; i++) {
                GridTracks.Size max = defs.get(i).max();
                if (max.kind() != GridTracks.Kind.FIXED) return Float.NaN;
                sum += max.value();
            }
            return sum;
        }
    }
}
