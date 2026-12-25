package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.css.GridTrackList;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.model.CssKeywords.Alignment;
import io.github.bulixengine.core.kernel.LayoutUnit;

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

    /**
     * 暗黙のトラックを含むトラックの定義の並び（M8-22。前の暗黙のトラック {@code lead} 本・明示的なトラック・後ろの暗黙のトラックで、全部で
     * {@code count} 本）。暗黙のトラックは {@code grid-auto-*} の繰り返しで、後ろは明示的なグリッドに近い方から先頭の値を、前は近い方から
     * 末尾の値を逆の順に取る（§7.6）。トラックの数に比例する並びを毎回作らないよう、位置から定義を引く。
     */
    static final class Defs extends java.util.AbstractList<Def> {
        final List<Def> explicit, auto;
        final int count, lead;

        Defs(List<Def> explicit, List<Def> auto, int count, int lead) {
            this.explicit = explicit;
            this.auto = auto;
            this.count = count;
            this.lead = lead;
        }

        @Override
        public Def get(int i) {
            int k = i - lead, n = auto.size();
            if (k >= 0 && k < explicit.size()) return explicit.get(k);
            if (n == 0) return Def.AUTO;
            return auto.get(k < 0 ? Math.floorMod(k, n) : (k - explicit.size()) % n);
        }

        @Override
        public int size() {
            return count;
        }

        /** 全てのトラックの max（{@code max}）・min の種類が {@code kind} か（定義の型だけを見る。トラックの数に比例しない）。 */
        boolean all(Kind kind, boolean max) {
            int n = auto.size();
            if (count > explicit.size() + lead || lead > 0) { // 暗黙のトラックがある
                if (n == 0 && kind != Kind.AUTO) return false;
                for (Def d : auto) if ((max ? d.max() : d.min()).kind() != kind) return false;
            }
            for (int i = 0; i < Math.min(explicit.size(), count - lead); i++) if ((max ? explicit.get(i).max() : explicit.get(i).min()).kind() != kind) return false;
            return true;
        }

        /** どれかのトラックの max・min の種類が {@code kind} か。 */
        boolean any(Kind kind) {
            if (count > explicit.size() + lead || lead > 0) {
                if (auto.isEmpty() && kind == Kind.AUTO) return true;
                for (Def d : auto) if (d.max().kind() == kind || d.min().kind() == kind) return true;
            }
            for (int i = 0; i < Math.min(explicit.size(), count - lead); i++) if (explicit.get(i).max().kind() == kind || explicit.get(i).min().kind() == kind) return true;
            return false;
        }

        /** 同じ型の並びか（位置から引く定義が全て同じ。数は比べない）。 */
        boolean samePattern(Defs o) {
            return o != null && lead == o.lead && explicit.equals(o.explicit) && auto.equals(o.auto);
        }

        /** 同じ定義の並びか（値等価。数と前の数も）。 */
        boolean same(Defs o) {
            return o != null && count == o.count && lead == o.lead && explicit.equals(o.explicit) && auto.equals(o.auto);
        }
    }

    /** トラックの並びと各線の名前（{@code lineNames.get(i)} は i 番目の線）。1 回の整形の間だけの作業域。 */
    static final class Template {
        final List<Def> tracks = new ArrayList<>();
        final List<List<String>> lineNames = new ArrayList<>();
        /** {@code repeat(auto-fit)} が作ったトラックの位置。項目が入らなければ潰す。 */
        final BitSet autoFit = new BitSet();
        /**
         * 潰した後の線の番号（{@code lineMap[i]} は潰す前の i 番目の線。潰した {@code auto-fit} のトラックの両側の線は 1 本に重なる。§7.2.3.2）。
         * 潰していなければ null。線の名前と番号は潰す前の番号で解き、この表で写す。
         */
        int[] lineMap;

        /** 潰す前の線の番号 {@code line}（明示的なグリッドの外も）を潰した後の番号へ。 */
        int mapLine(int line) {
            if (lineMap == null || line < 0) return line;
            int last = lineMap.length - 1;
            return line <= last ? lineMap[line] : lineMap[last] + (line - last);
        }

        /** 潰した後の線 {@code line} の名前（重なった線の名前を合わせる）。 */
        List<String> namesAt(int line) {
            if (lineMap == null) return line >= 0 && line < lineNames.size() ? lineNames.get(line) : List.of();
            List<String> out = new ArrayList<>();
            for (int i = 0; i < lineMap.length && i < lineNames.size(); i++) if (lineMap[i] == line) out.addAll(lineNames.get(i));
            return out;
        }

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
        return expand(list, available, null, gap, st, s);
    }

    /**
     * {@link #expand(GridTrackList, float, float, Style, LayoutSession)} に、使える幅が不定のときの {@code repeat(auto-fill)} の基準
     * {@code limits}（内容ボックスの {最小, 最大}。無ければ null）を足した形。
     */
    static Template expand(GridTrackList list, float available, float[] limits, float gap, Style st, LayoutSession s) {
        Template t = new Template();
        if (list == null || list.subgrid()) return t;
        int autoCount = autoRepeatCount(list.entries(), available, limits, gap, st, s);
        expandInto(t, list.entries(), available, gap, autoCount, st, s);
        while (t.lineNames.size() <= t.tracks.size()) t.lineNames.add(new ArrayList<>());
        return t;
    }

    /** {@code grid-auto-*} のトラックの並び（宣言が無ければ auto 1 本）。 */
    static List<Def> autoTracks(GridTrackList list, float available, Style st, LayoutSession s) {
        if (list == null || list.entries().isEmpty()) return List.of(Def.AUTO);
        return expand(list, available, 0, st, s).tracks;
    }

    /** {@code autoCount} は {@code repeat(auto-fill / auto-fit)} の繰り返し数（{@link #autoRepeatCount}）。 */
    private static void expandInto(Template list, List<GridTrackList.Entry> entries, float available, float gap, int autoCount,
                                   Style st, LayoutSession s) {
        for (GridTrackList.Entry e : entries) {
            switch (e) {
                case GridTrackList.Names n -> list.addNames(n.names());
                case GridTrackList.Track tr -> list.addTrack(new Def(size(tr.min(), available, st, s), size(tr.max(), available, st, s)));
                case GridTrackList.Repeat r -> {
                    int count = r.auto() != 0 ? autoCount : r.count();
                    int from = list.tracks.size();
                    for (int i = 0; i < count; i++) expandInto(list, r.body(), available, gap, autoCount, st, s);
                    if (r.auto() == GridTrackList.Repeat.AUTO_FIT) list.autoFit.set(from, list.tracks.size());
                }
            }
        }
    }

    /**
     * {@code repeat(auto-fill / auto-fit, ...)} の繰り返し数（§7.2.3.2）: 全てのトラック（繰り返しの外のものと gap を含む）が使える幅
     * {@code available} を越えない最大の数（少なくとも 1）。各トラックは max が確定した長さならそれ（min も確定した長さなら min で下から
     * 抑える）、そうでなければ min が確定した長さならそれ、どちらでもなければ 0 として数える。使える幅が不定なら確定した最大
     * {@code limits[1]} を使える幅とし、それも無ければ確定した最小 {@code limits[0]} を満たす最小の数。どれも無ければ 1。
     */
    private static int autoRepeatCount(List<GridTrackList.Entry> entries, float available, float[] limits, float gap, Style st, LayoutSession s) {
        GridTrackList.Repeat auto = null;
        for (GridTrackList.Entry e : entries) if (e instanceof GridTrackList.Repeat r && r.auto() != 0) auto = r;
        if (auto == null) return 1;
        boolean floor = false;
        if (Float.isNaN(available) && limits != null) {
            available = !Float.isNaN(limits[1]) ? (Float.isNaN(limits[0]) ? limits[1] : Math.max(limits[0], limits[1])) : limits[0];
            floor = Float.isNaN(limits[1]);
        }
        if (Float.isNaN(available)) return 1;
        Template one = new Template(), rest = new Template();
        expandInto(one, auto.body(), available, gap, 1, st, s);
        expandInto(rest, entries.stream().filter(e -> !(e instanceof GridTrackList.Repeat r && r.auto() != 0)).toList(), available, gap, 1, st, s);
        float unit = counted(one.tracks) + gap * one.tracks.size();
        float room = available - counted(rest.tracks) - gap * (rest.tracks.size() - 1);
        if (unit <= 0) return 1;
        return Math.max(1, floor ? (int) Math.ceil(room / unit - 1e-4) : (int) Math.floor(room / unit + 1e-4));
    }

    private static float counted(List<Def> tracks) {
        float size = 0;
        for (Def d : tracks) {
            boolean max = d.max.kind == Kind.FIXED, min = d.min.kind == Kind.FIXED;
            size += max ? (min ? Math.max(d.min.value, d.max.value) : d.max.value) : min ? d.min.value : 0;
        }
        return size;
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
        float between = distributeBetween(a, free, n, gap);
        float[] out = new float[n + 1];
        float pos = distributeStart(a, free, n);
        for (int i = 0; i < n; i++) {
            out[i] = pos;
            pos += sizes[i] + (i < n - 1 ? between : 0);
        }
        out[n] = pos;
        return out;
    }

    /**
     * 全ての行の寸法が確定した長さのときの、行の間の間隔（{@code align-content} で配った間隔。{@link #offsets} と同じ配り方。内側の高さ
     * {@code inner} が不定なら {@code gap}）。行の数に比例するのは、確定した高さで間を広げる配り方のときだけ。
     */
    static float distributedGap(Defs rows, float gap, float inner, Alignment distribution, boolean safe) {
        if (Float.isNaN(inner) || distribution == null) return gap;
        int n = rows.size();
        float total = gap * Math.max(0, n - 1);
        for (int i = 0; i < n; i++) total += rows.get(i).max().value();
        float free = inner - total;
        Alignment a = switch (distribution) {
            case NORMAL, STRETCH, START, LEFT, FLEX_START, SELF_START -> Alignment.START;
            case RIGHT, FLEX_END, SELF_END -> Alignment.END;
            default -> distribution;
        };
        if (free < -0.01f && safe) a = Alignment.START;
        return n <= 1 ? gap : distributeBetween(a, free, n, gap);
    }

    /**
     * 余り {@code free} を {@code *-content} で配るときの先頭のずれ。既定の揃えは unsafe: はみ出しても center は両側へ・end は始点側へはみ出す。
     * {@code space-*} は余りが負なら先頭詰め。1 つ分は格子の上へ切り捨てる（{@link LayoutUnit#share}。Chrome のグリッドと同じ。割り切れない余りを
     * 進むにつれて配る flex〔{@link FreeSpace}〕とは違う）。
     */
    private static float distributeStart(Alignment a, float free, int n) {
        return switch (a) {
            case CENTER -> LayoutUnit.share(free, 2);
            case END -> free;
            case SPACE_AROUND -> free > 0 && n > 0 ? LayoutUnit.share(free, 2 * n) : 0;
            case SPACE_EVENLY -> free > 0 ? LayoutUnit.share(free, n + 1) : 0;
            default -> 0;
        };
    }

    /** {@link #distributeStart} と同じ配り方の、トラックの間の間隔。 */
    private static float distributeBetween(Alignment a, float free, int n, float gap) {
        return switch (a) {
            case SPACE_BETWEEN -> free > 0 && n > 1 ? gap + LayoutUnit.share(free, n - 1) : gap;
            case SPACE_AROUND -> free > 0 && n > 0 ? gap + LayoutUnit.share(free, n) : gap;
            case SPACE_EVENLY -> free > 0 ? gap + LayoutUnit.share(free, n + 1) : gap;
            default -> gap;
        };
    }

    static float sum(float[] v) {
        float s = 0;
        for (float x : v) s += x;
        return s;
    }
}
