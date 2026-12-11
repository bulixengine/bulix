package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.GridTrackList;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords.Alignment;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * グリッドのトラック（Engine v3 M2b-3）: {@code grid-template-columns / -rows}・{@code grid-auto-*} の型付きの値
 * {@link GridTrackList}（M8-9 ①。字句はスタイルを組むときに読む）の展開と、トラックの寸法の解決（CSS Grid §11 の簡略版）。純粋な
 * static 関数。
 */
final class GridTracks {
    private GridTracks() { }

    enum Kind { FIXED, FR, AUTO, MIN_CONTENT, MAX_CONTENT, FIT_CONTENT }

    /** トラックの寸法の関数の片側（min または max）。 */
    record Size(Kind kind, float value) {
        static final Size AUTO = new Size(Kind.AUTO, 0);

        boolean intrinsic() {
            return kind == Kind.AUTO || kind == Kind.MIN_CONTENT || kind == Kind.MAX_CONTENT || kind == Kind.FIT_CONTENT;
        }
    }

    /** 1 本のトラックの寸法の関数（min と max）。 */
    record Def(Size min, Size max) {
        static final Def AUTO = new Def(Size.AUTO, Size.AUTO);

        boolean intrinsic() {
            return min.intrinsic() || max.intrinsic();
        }
    }

    /** トラックの並びと各線の名前（{@code lineNames.get(i)} は i 番目の線）。1 回の整形の間だけの作業域。 */
    static final class Template {
        final List<Def> tracks = new ArrayList<>();
        final List<List<String>> lineNames = new ArrayList<>();
        /** {@code repeat(auto-fit)} が作ったトラックの位置。項目が入らなければ潰す。 */
        final BitSet autoFit = new BitSet();

        private void addNames(List<String> names) {
            while (lineNames.size() <= tracks.size()) lineNames.add(new ArrayList<>());
            lineNames.get(tracks.size()).addAll(names);
        }

        private void addTrack(Def d) {
            while (lineNames.size() <= tracks.size()) lineNames.add(new ArrayList<>());
            tracks.add(d);
        }

        void nameLine(int line, String name) {
            while (lineNames.size() <= line) lineNames.add(new ArrayList<>());
            lineNames.get(line).add(name);
        }

        /** {@code name} を持つ {@code nth} 番目（1 始まり）の線の番号。無ければ null。 */
        Integer findLine(String name, int nth) {
            int seen = 0;
            for (int i = 0; i < lineNames.size(); i++) {
                if (lineNames.get(i).contains(name) && ++seen == nth) return i;
            }
            return null;
        }
    }

    /**
     * 型付きの並び {@code list}（M8-9 ①。宣言が無い・{@code none}・{@code subgrid} なら空）をトラックへ展開する。{@code available} は %
     * と {@code repeat(auto-fill)} の基準（不定なら NaN）。
     */
    static Template expand(GridTrackList list, float available, float gap, Style st, LayoutSession s) {
        Template t = new Template();
        if (list == null || list.subgrid()) return t;
        expandInto(t, list.entries(), available, gap, st, s);
        while (t.lineNames.size() <= t.tracks.size()) t.lineNames.add(new ArrayList<>());
        return t;
    }

    /** {@code grid-auto-*} のトラックの並び（宣言が無ければ auto 1 本）。 */
    static List<Def> autoTracks(GridTrackList list, float available, Style st, LayoutSession s) {
        if (list == null || list.entries().isEmpty()) return List.of(Def.AUTO);
        return expand(list, available, 0, st, s).tracks;
    }

    private static void expandInto(Template list, List<GridTrackList.Entry> entries, float available, float gap, Style st, LayoutSession s) {
        for (GridTrackList.Entry e : entries) {
            switch (e) {
                case GridTrackList.Names n -> list.addNames(n.names());
                case GridTrackList.Track tr -> list.addTrack(new Def(size(tr.min(), available, st, s), size(tr.max(), available, st, s)));
                case GridTrackList.Repeat r -> {
                    int count = r.auto() != 0 ? autoRepeatCount(r.body(), available, gap, st, s) : r.count();
                    int from = list.tracks.size();
                    for (int i = 0; i < count; i++) expandInto(list, r.body(), available, gap, st, s);
                    if (r.auto() == GridTrackList.Repeat.AUTO_FIT) list.autoFit.set(from, list.tracks.size());
                }
            }
        }
    }

    /** {@code repeat(auto-fill / auto-fit, ...)} の繰り返し数: 確定した大きさ（max、無ければ min）で使える幅に入るだけ。不定なら 1。 */
    private static int autoRepeatCount(List<GridTrackList.Entry> body, float available, float gap, Style st, LayoutSession s) {
        if (Float.isNaN(available)) return 1;
        Template one = new Template();
        expandInto(one, body, available, gap, st, s);
        float size = 0;
        for (Def d : one.tracks) size += d.max.kind == Kind.FIXED ? d.max.value : d.min.kind == Kind.FIXED ? d.min.value : 0;
        float unit = size + gap * one.tracks.size();
        if (unit <= 0) return 1;
        return Math.max(1, (int) Math.floor((available + gap) / unit + 1e-4));
    }

    /** 片側の寸法を px へ解く。不定の空間の % （式の中も）は auto（CSS Grid 2 §7.2.1）。 */
    private static Size size(GridTrackList.Size z, float available, Style st, LayoutSession s) {
        boolean indefinite = Float.isNaN(available);
        return switch (z.kind()) {
            case AUTO -> Size.AUTO;
            case MIN_CONTENT -> new Size(Kind.MIN_CONTENT, 0);
            case MAX_CONTENT -> new Size(Kind.MAX_CONTENT, 0);
            case FR -> new Size(Kind.FR, z.fr());
            case FIT_CONTENT -> z.percent() && indefinite ? new Size(Kind.MAX_CONTENT, 0) : new Size(Kind.FIT_CONTENT, px(z, available, st, s));
            case LENGTH -> z.percent() && indefinite ? Size.AUTO : new Size(Kind.FIXED, px(z, available, st, s));
        };
    }

    private static float px(GridTrackList.Size z, float available, Style st, LayoutSession s) {
        return z.length().resolve(Float.isNaN(available) ? 0 : available, s.viewportW(), s.viewportH(), st.facts.fontStyle.fontSizePx(),
                st.inherited.rootFontSizePx);
    }

    // ---- 寸法の解決 ----

    /**
     * トラックの寸法を解く: 固定長 → 内容依存のトラックを 1 本だけにまたがる項目で決め、複数にまたがる項目の不足を内容依存の
     * トラックに等分 → 上限まで伸ばす（不定なら上限そのもの）→ fr に残りを配る → {@code *-content} が normal / stretch なら
     * auto トラックを伸ばす。{@code minOnly} なら min-content の制約で解く（内在サイズの min）。
     */
    static float[] size(List<Def> defs, List<GridItem> items, boolean columns, float available, float gap, Alignment distribution,
                        boolean minOnly) {
        int n = defs.size();
        float[] base = new float[n], limit = new float[n];
        for (int i = 0; i < n; i++) {
            Def d = defs.get(i);
            base[i] = d.min.kind == Kind.FIXED ? d.min.value : 0;
            limit[i] = switch (d.max.kind) {
                case FIXED -> d.max.value;
                case FR -> Float.POSITIVE_INFINITY;
                default -> 0;
            };
        }
        for (GridItem it : items) { // 1 本だけにまたがる項目
            if (it.span(columns) != 1) continue;
            int i = it.start(columns);
            Def d = defs.get(i);
            float minC = it.minContribution(columns), maxC = minOnly ? minC : it.maxContribution(columns);
            if (d.min.intrinsic()) base[i] = Math.max(base[i], d.min.kind == Kind.MAX_CONTENT ? maxC : minC);
            if (d.max.intrinsic()) {
                float c = d.max.kind == Kind.MIN_CONTENT ? minC : maxC;
                if (d.max.kind == Kind.FIT_CONTENT) c = Math.min(c, Math.max(base[i], d.max.value));
                limit[i] = Math.max(limit[i], c);
            }
        }
        for (GridItem it : items) { // 複数にまたがる項目: 足りない分を、またがる内容依存のトラックに等分する
            int start = it.start(columns), span = it.span(columns);
            if (span < 2) continue;
            List<Integer> intrinsic = new ArrayList<>();
            boolean flexible = false;
            float covered = gap * (span - 1);
            for (int i = start; i < start + span; i++) {
                covered += base[i];
                if (defs.get(i).max.kind == Kind.FR) flexible = true;
                else if (defs.get(i).intrinsic()) intrinsic.add(i);
            }
            if (flexible || intrinsic.isEmpty()) continue;
            float minC = it.minContribution(columns), maxC = minOnly ? minC : it.maxContribution(columns);
            float deficit = minC - covered;
            if (deficit > 0) for (int i : intrinsic) base[i] += deficit / intrinsic.size();
            float growth = maxC - covered;
            if (growth > 0) for (int i : intrinsic) limit[i] = Math.max(limit[i], base[i] + growth / intrinsic.size());
        }
        for (int i = 0; i < n; i++) if (limit[i] < base[i]) limit[i] = base[i];

        float gaps = gap * Math.max(0, n - 1);
        boolean definite = !Float.isNaN(available);
        if (!definite) {
            for (int i = 0; i < n; i++) if (!Float.isInfinite(limit[i])) base[i] = limit[i];
        } else {
            distributeUpToLimits(base, limit, available - gaps - sum(base));
        }
        float frSum = 0;
        for (Def d : defs) if (d.max.kind == Kind.FR) frSum += d.max.value;
        if (frSum > 0) {
            float fraction;
            if (definite) {
                fraction = flexFraction(defs, base, available - gaps);
            } else { // 不定の空間では、各トラックの内容を収める最大の 1fr（§11.7.1）
                fraction = 0;
                for (int i = 0; i < n; i++) {
                    Def d = defs.get(i);
                    if (d.max.kind == Kind.FR && d.max.value > 0) fraction = Math.max(fraction, (d.max.value >= 1 ? base[i] : 0) / Math.max(1, d.max.value));
                }
                for (GridItem it : items) {
                    int i = it.start(columns);
                    if (it.span(columns) == 1 && defs.get(i).max.kind == Kind.FR) {
                        float c = minOnly ? it.minContribution(columns) : it.maxContribution(columns);
                        fraction = Math.max(fraction, c / Math.max(1, defs.get(i).max.value));
                    }
                }
            }
            for (int i = 0; i < n; i++) if (defs.get(i).max.kind == Kind.FR) base[i] = Math.max(base[i], fraction * defs.get(i).max.value);
        } else if (definite && (distribution == null || distribution == Alignment.NORMAL || distribution == Alignment.STRETCH)) {
            List<Integer> autos = new ArrayList<>(); // auto トラックの stretch: 残りを等分する（§11.8）
            for (int i = 0; i < n; i++) if (defs.get(i).max.kind == Kind.AUTO) autos.add(i);
            float free = available - gaps - sum(base);
            if (free > 0 && !autos.isEmpty()) for (int i : autos) base[i] += free / autos.size();
        }
        return base;
    }

    /** 余りを上限に届くまで等分する。上限に届いたトラックの分は残りに回す。 */
    private static void distributeUpToLimits(float[] base, float[] limit, float free) {
        for (int guard = 0; guard < base.length + 1 && free > 0.001f; guard++) {
            int growable = 0;
            for (int i = 0; i < base.length; i++) if (base[i] < limit[i] && !Float.isInfinite(limit[i])) growable++;
            if (growable == 0) return;
            float share = free / growable, used = 0;
            for (int i = 0; i < base.length; i++) {
                if (base[i] >= limit[i] || Float.isInfinite(limit[i])) continue;
                float add = Math.min(share, limit[i] - base[i]);
                base[i] += add;
                used += add;
            }
            free -= used;
        }
    }

    /** 確定した空間での 1fr の大きさ。fr 分より大きな下限を持つトラックは固定扱いにして解き直す。 */
    private static float flexFraction(List<Def> defs, float[] base, float space) {
        boolean[] inflexible = new boolean[defs.size()];
        for (int guard = 0; guard < defs.size() + 1; guard++) {
            float leftover = space, frSum = 0;
            for (int i = 0; i < defs.size(); i++) {
                if (defs.get(i).max.kind == Kind.FR && !inflexible[i]) frSum += defs.get(i).max.value;
                else leftover -= base[i];
            }
            if (frSum <= 0) return 0;
            float fraction = Math.max(0, leftover) / Math.max(1, frSum); // 係数の和が 1 未満なら空間の一部しか使わない
            boolean changed = false;
            for (int i = 0; i < defs.size(); i++) {
                Def d = defs.get(i);
                if (d.max.kind == Kind.FR && !inflexible[i] && fraction * d.max.value < base[i]) {
                    inflexible[i] = true;
                    changed = true;
                }
            }
            if (!changed) return fraction;
        }
        return 0;
    }

    /** トラックの始点の位置（末尾に終端を 1 つ足す）。トラックの合計が狭ければ {@code *-content} で寄せる・間を広げる。 */
    static float[] offsets(float[] sizes, float gap, float inner, Alignment distribution, boolean safe) {
        int n = sizes.length;
        float total = sum(sizes) + gap * Math.max(0, n - 1);
        float free = Float.isNaN(inner) ? 0 : inner - total;
        Alignment a = distribution == null ? Alignment.START : switch (distribution) {
            case NORMAL, STRETCH, START, LEFT, FLEX_START, SELF_START -> Alignment.START;
            case RIGHT, FLEX_END, SELF_END -> Alignment.END;
            default -> distribution;
        };
        if (free < -0.01f && safe) a = Alignment.START;
        float[] d = FlexLines.distribute(a, free, n, gap);
        float[] out = new float[n + 1];
        float pos = d[0];
        for (int i = 0; i < n; i++) {
            out[i] = pos;
            pos += sizes[i] + (i < n - 1 ? d[1] : 0);
        }
        out[n] = pos;
        return out;
    }

    static float sum(float[] v) {
        float s = 0;
        for (float x : v) s += x;
        return s;
    }
}
