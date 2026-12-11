package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.GridTrackList;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords.Alignment;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * グリッドのトラック（Engine v3 M2b-3）: {@code grid-template-columns / -rows}・{@code grid-auto-*} の型付きの値
 * {@link GridTrackList}（M8-9 ①。字句はスタイルを組むときに読む）の展開と、トラックの位置。寸法の解決は
 * {@link GridTrackSizing}（§11。M8-9 ②）。純粋な static 関数。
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
