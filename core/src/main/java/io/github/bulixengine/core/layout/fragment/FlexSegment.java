package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChunk;
import io.github.bulixengine.core.css.FlexGridStyle;
import io.github.bulixengine.core.css.model.CssKeywords.Alignment;
import io.github.bulixengine.core.css.model.OverflowPosition;
import io.github.bulixengine.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * flex の行の区画 1 つ（M8-22）: 箱の塊から始まる行（折り返さない容器は塊の全ての項目。1 つの行の一部）の項目を測り、置いて
 * {@link FlowChunk} にする。区画の断片は {@code (source = 塊 ==, input = Input 値等価)} で使い回す。
 *
 * <p>位置: 縦に積む向き（column の主軸、折り返す row の交差軸）は区画の中の位置で持ち、区画の位置は流れの {@link ChunkedFlow#chunkY} で
 * 足す（前の項目が伸びても区画を組み直さない）。横の位置は内容ボックスの位置（{@link Input#at} が鍵に入る）。</p>
 *
 * <p>手順は 2 段: {@link #measure}（解いた主軸の大きさで測り、行の自然な交差軸の大きさ・主軸の和を数える）と {@link #finish}（容器全体で
 * 決めた行の大きさ・揃えの余りで置く）。測る段の結果（{@link FlexStats}）は区画の鍵（{@link Input}）にも残し、鍵のうち測る段の入力（{@link Input#sameBase}）が同じなら
 * 前回の値を使う。鍵と要約は置いた区画の分だけ作る（測る段は作業域の欄に持つ。小さな容器を組み直すたびに物を増やさない）。</p>
 */
final class FlexSegment implements FlexStats {
    /**
     * 容器の値（値等価）: 区画の手順が読む容器のスタイルのうち、要約の文脈（{@link FlexRun.Context}。内容ボックスの大きさ・向き・折り返し・
     * 書字方向。鍵は要約を {@code ==} で比べるので文脈も同じ）に無いもの。容器の大きさを持たないので、2 パスで測る容器の前回の値が別のパスの
     * 断片でも同じ値になり、作り直さない。
     */
    record Frame(boolean reverse, boolean wrapReverse, boolean rtl, float mainGap, float crossGap, Alignment justify,
                 OverflowPosition justifyOverflow) {
        /** 容器の値。前回の値 {@code prior}（無ければ null）と同じならそれを使う。 */
        static Frame of(FlexLines fl, Frame prior) {
            FlexGridStyle fg = fl.style().flexGrid;
            if (prior != null && prior.reverse == fl.reverse() && prior.wrapReverse == fl.wrapReverse() && prior.rtl == fl.rtl()
                    && Float.compare(prior.mainGap, fl.mainGap()) == 0 && Float.compare(prior.crossGap, fl.crossGap()) == 0
                    && prior.justify == fg.justifyContent && prior.justifyOverflow == fg.justifyContentOverflow) {
                return prior;
            }
            return new Frame(fl.reverse(), fl.wrapReverse(), fl.rtl(), fl.mainGap(), fl.crossGap(), fg.justifyContent, fg.justifyContentOverflow);
        }
    }

    /**
     * 区画を置く値のうち容器全体で 1 つのもの（値等価。容器ごとに 1 つ作る）: 折り返さない容器は行の交差軸の大きさとベースライン・主軸の余り
     * （{@code autoMargins} なら auto 余白へ、でなければ項目の間へ配る）、折り返す容器は内容の交差軸の大きさ（column の wrap-reverse の基準）・行へ足す
     * 余り・行の間の余り。
     */
    record Place(float innerCross, float lineCross, float lineBase, FreeSpace main, boolean autoMargins, FreeSpace stretch, FreeSpace between) {
        /** この値。前回の値 {@code prior}（無ければ null）と同じならそれを使う。 */
        static Place of(float innerCross, float lineCross, float lineBase, FreeSpace main, boolean autoMargins, FreeSpace stretch, FreeSpace between,
                        Place prior) {
            if (prior != null && Float.compare(prior.innerCross, innerCross) == 0 && Float.compare(prior.lineCross, lineCross) == 0
                    && Float.compare(prior.lineBase, lineBase) == 0 && prior.main.equals(main) && prior.autoMargins == autoMargins
                    && prior.stretch.equals(stretch) && prior.between.equals(between)) {
                return prior;
            }
            return new Place(innerCross, lineCross, lineBase, main, autoMargins, stretch, between);
        }

        /** 容器の {@code i} 番目の行の前に入る余り。 */
        float beforeLine(int i) {
            return stretch.before(i) + between.before(i);
        }

        /** 区画の最初の物の番号（主軸の項目か auto 余白・行）が、区画の中の位置に効くか（割り切れない余りを配るとき）。 */
        boolean uneven() {
            return main.uneven() || stretch.uneven() || between.uneven();
        }
    }

    /**
     * 区画の鍵（{@link FlowChunk#input}。値等価）と要約（{@link FlowChunk#facts}。同じ物。鍵の比べ合いに入らない欄）。鍵は区画の全体の結果。項目は触れた要約
     * （1 つなら {@code first}、複数なら {@code rest} の全て。要約は {@code ==} で比べる）の最初の {@code from} から最後の {@code to} の前まで。
     * 容器の要約の並びは持たない（使い回す区画が古い並びと古い箱を残さない）。
     * 測る段の入力は容器・項目・主軸の大きさ（区画が読むときだけ）・柔軟な長さを解いた主軸の大きさ（解く余りが無ければ null）、置く段の入力は
     * 容器で 1 つの {@link Place}・区画の横の位置 {@code at}（折り返さない row は主軸の始まり、折り返す column は交差軸の始まり。他は 0）・区画の最初の物の
     * 番号 {@code nth}（余りの取り分が番号で違うときだけ。{@link Place#uneven}。他は 0 なので、前に物が増えても区画を使い回せる）。
     * 前回の鍵との比べ合いは値を渡して行い（{@link #sameBase}・{@link #samePlace}）、鍵は組み直す区画の分だけ作る（確保を塊の数に比例させない）。
     */
    static final class Input implements FlexStats, ChunkInput {
        final Frame frame;
        private final FlexRun first;
        private final FlexRun[] rest;
        final int from, to;
        final float innerMain;
        final float[] targets;
        final Place place;
        final float at;
        final int nth;
        // 区画の要約（鍵に入らない。測る段の値と、最初の行のベースライン〈区画の中の位置。ベースラインで揃える項目のもの、最初の項目のもの。
        // 無ければ NaN〉）
        private final int lines, autos, count;
        private final float natural, above, below, used;
        final float baseAligned, baseFirst;

        Input(Frame frame, FlexRun[] all, int run, int end, int from, int to, float innerMain, float[] targets, Place place, float at, int nth,
              FlexStats stats, float baseAligned, float baseFirst) {
            this.frame = frame;
            this.first = all[run];
            this.rest = run == end ? null : Arrays.copyOfRange(all, run, end + 1);
            this.from = from;
            this.to = to;
            this.innerMain = innerMain;
            this.targets = targets;
            this.place = place;
            this.at = at;
            this.nth = nth;
            this.lines = stats.lines();
            this.autos = stats.autos();
            this.count = stats.count();
            this.natural = stats.natural();
            this.above = stats.above();
            this.below = stats.below();
            this.used = stats.used();
            this.baseAligned = baseAligned;
            this.baseFirst = baseFirst;
        }

        @Override public int lines() { return lines; }

        @Override public float natural() { return natural; }

        @Override public float above() { return above; }

        @Override public float below() { return below; }

        @Override public float used() { return used; }

        @Override public int autos() { return autos; }

        @Override public int count() { return count; }

        @Override public BoxChunk source(int i) { return run(i).source; }

        /** 区画が触れる要約の数と、その {@code i} 番目。 */
        @Override public int runCount() {
            return rest == null ? 1 : rest.length;
        }

        FlexRun run(int i) {
            return rest == null ? first : rest[i];
        }


        /** 測る段の入力が、区画 {@code all[run]} の {@code from} から {@code all[end]} の {@code to} の前までと同じか。 */
        boolean sameBase(Frame frame, FlexRun[] all, int run, int end, int from, int to, float innerMain, float[] targets) {
            if (this.from != from || this.to != to || runCount() != end - run + 1 || Float.compare(this.innerMain, innerMain) != 0) return false;
            for (int i = 0, n = runCount(); i < n; i++) if (run(i) != all[run + i]) return false;
            return this.frame.equals(frame) && Arrays.equals(this.targets, targets);
        }

        /** 置く段の入力が同じか。 */
        boolean samePlace(Place place, float at, int nth) {
            return Float.compare(this.at, at) == 0 && this.nth == nth && Objects.equals(this.place, place);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Input i) || i.runCount() != runCount()) return false;
            for (int k = 0, n = runCount(); k < n; k++) if (i.run(k) != run(k)) return false;
            return i.from == from && i.to == to && Float.compare(i.innerMain, innerMain) == 0 && i.frame.equals(frame)
                    && Arrays.equals(i.targets, targets) && i.samePlace(place, at, nth);
        }

        @Override
        public int hashCode() {
            int h = (frame.hashCode() * 31 + from) * 31 + to;
            h = h * 31 + Float.floatToIntBits(innerMain);
            for (int i = 0, n = runCount(); i < n; i++) h = h * 31 + System.identityHashCode(run(i));
            return (h * 31 + Arrays.hashCode(targets)) * 31 + Objects.hashCode(place) + Float.floatToIntBits(at) + nth;
        }
    }


    private final FlexLines fl;
    private final List<FlexItem> items;
    /** 折り返す容器の行（折り返さない容器は {@link #items} が 1 つの行。null）。 */
    private List<List<FlexItem>> lines;
    /** 行ごとの自然な交差軸の大きさとベースラインより上（折り返す容器は {@code 2 * 行}、折り返さない容器は 1 行分）。 */
    private float[] lineVals;
    private float line0Natural, line0Above;
    private int nLines, autos;
    private float natural, above, below, used;

    private FlexSegment(FlexLines fl, List<FlexItem> items) {
        this.fl = fl;
        this.items = items;
    }

    @Override public int lines() { return nLines; }

    @Override public float natural() { return natural; }

    @Override public float above() { return above; }

    @Override public float below() { return below; }

    @Override public float used() { return used; }

    @Override public int autos() { return autos; }

    @Override public int count() { return items.size(); }

    private List<FlexItem> line(int i) {
        return lines != null ? lines.get(i) : items;
    }

    private float lineNatural(int i) {
        return lineVals != null ? lineVals[2 * i] : line0Natural;
    }

    private float lineAbove(int i) {
        return lineVals != null ? lineVals[2 * i + 1] : line0Above;
    }

    /**
     * 測る段: 項目を作り（同じ整形で要約を作った塊は {@code fresh[塊の位置]} の項目をそのまま使う。{@code fresh} は無ければ null）、行に分け（折り返す容器）、
     * 柔軟な長さを解いて測る。区画は要約 {@code all[run]} の {@code from} から {@code all[end]} の {@code to} の前まで（{@link Input} と同じ）。
     */
    static FlexSegment measure(FlexLines fl, FlexRun[] all, int run, int end, int from, int to, float innerMain, float[] targets,
                               FlexChunks priors) {
        // 1 つの塊の全ての項目で、この整形で値を決めた項目があれば、その並びをそのまま区画の項目にする
        FlexItem[] whole = run == end && from == 0 && to == all[run].size() ? priors.fresh(run) : null;
        int count = 0;
        for (int ri = run; ri <= end; ri++) count += (ri == end ? to : all[ri].size()) - (ri == run ? from : 0);
        FlexSegment g = new FlexSegment(fl, whole != null ? Arrays.asList(whole) : new ArrayList<>(count));
        int k = 0;
        for (int ri = run; ri <= end; ri++) {
            FlexRun r = all[ri];
            FlexItem[] made = priors.fresh(ri);
            int stop = ri == end ? to : r.size();
            for (int i = ri == run ? from : 0; i < stop; i++, k++) {
                FlexItem it = made != null ? made[i] : fl.item(r.items[i], priors.slots(r.items[i]));
                if (made == null) FlexLines.restore(it, r, i);
                if (it.frag != null) it.slots.keep(it.frag); // pass 1 の断片を次のフレームの候補に残す
                if (!fl.wrap()) it.target = targets != null ? targets[k] : LayoutUnit.snap(it.hyp);
                if (whole == null) g.items.add(it);
            }
        }
        float limit = fl.breakLimit();
        if (fl.wrap()) { // 区画は行の始まりで切れているので、区画の中で行に分ける（FlexFlow と同じ規則）
            g.lines = new ArrayList<>();
            List<FlexItem> line = new ArrayList<>();
            float used = 0;
            for (FlexItem it : g.items) {
                float outer = it.hyp + it.outerMain();
                if (!line.isEmpty() && !Float.isNaN(limit) && used + fl.mainGap() + outer > limit + 0.01f) {
                    g.lines.add(line);
                    line = new ArrayList<>();
                    used = 0;
                }
                used += (line.isEmpty() ? 0 : fl.mainGap()) + outer;
                line.add(it);
            }
            if (!line.isEmpty()) g.lines.add(line);
            for (List<FlexItem> l : g.lines) fl.resolveFlexible(l, innerMain);
            g.nLines = g.lines.size();
            g.lineVals = new float[2 * g.nLines];
        } else {
            g.nLines = g.items.isEmpty() ? 0 : 1;
        }
        for (FlexItem it : g.items) fl.measureMain(it);
        for (int i = 0; i < g.nLines; i++) {
            float[] p = fl.crossParts(g.line(i));
            float ln = Math.max(p[0], p[1] + p[2]);
            if (g.lineVals != null) {
                g.lineVals[2 * i] = ln;
                g.lineVals[2 * i + 1] = p[1];
                g.natural += ln;
            } else {
                g.line0Natural = ln;
                g.line0Above = p[1];
                g.natural = p[0];
                g.above = p[1];
                g.below = p[2];
            }
        }
        for (FlexItem it : g.items) g.used += it.mainSize(fl.row()) + it.outerMain();
        g.autos = FlexLines.autos(g.items);
        return g;
    }

    /**
     * 置く段: 容器全体の結果（{@code place}・区画の横の位置 {@code at}・最初の物の番号 {@code nth}）で項目を置き、区画の断片にする。鍵（{@link Input}）は測る段の入力
     * （{@link #measure} に渡したものと同じ値）と置く段の入力。
     */
    FlowChunk finish(Frame frame, FlexRun[] all, int run, int end, int from, int to, float innerMain, float[] targets, Place place, float at, int nth,
                     BoxChunk source, LayoutSession s) {
        boolean row = fl.row();
        if (fl.wrap()) {
            // 折り返す容器: 行を交差軸に積む。row は区画の中の位置（区画の位置は流れが足す）、column は内容ボックスの横の位置
            float start = (row ? 0 : at) - place.beforeLine(nth);
            for (int i = 0; i < nLines; i++) {
                List<FlexItem> line = lines.get(i);
                float p = start + place.beforeLine(nth + i);
                float cross = lineNatural(i) + place.stretch().before(nth + i + 1) - place.stretch().before(nth + i);
                float lineStart = !fl.wrapReverse() ? p : row ? -p - cross : place.innerCross() - p - cross;
                fl.stretch(line, cross);
                int margins = FlexLines.autos(line);
                fl.placeMain(line, 0, fl.mainSpacing(fl.used(line), margins, line.size(), innerMain), margins > 0, 0, innerMain);
                for (FlexItem it : line) fl.placeCross(it, lineStart, cross, lineAbove(i));
                start += lineNatural(i) + fl.crossGap();
            }
        } else if (!items.isEmpty()) {
            // 折り返さない容器: 1 つの行の一部。column は区画の中の位置（裏返しの基準も区画の始まり）、row は内容ボックスの横の位置
            fl.stretch(items, place.lineCross());
            fl.placeMain(items, (row ? at : 0) - place.main().before(nth), place.main(), place.autoMargins(), nth, row ? innerMain : 0);
            for (FlexItem it : items) fl.placeCross(it, 0, place.lineCross(), place.lineBase());
        }
        fl.mirror(items);
        int n = items.size();
        LayoutFragment[] frags = new LayoutFragment[n];
        float[] xs = new float[n], ys = new float[n];
        LayoutFragment[][] slots = null;
        List<OutOfFlow.Pending> pend = null;
        float baseAligned = Float.NaN, baseFirst = Float.NaN, extent = 0;
        for (int i = 0; i < n; i++) {
            FlexItem it = items.get(i);
            LayoutFragment f = it.frag;
            frags[i] = f;
            float[] rel = OutOfFlow.relativeOffset(f, s);
            xs[i] = LayoutUnit.snap((row ? it.mainPos : it.crossPos) + (rel != null ? rel[0] : 0));
            ys[i] = LayoutUnit.snap((row ? it.crossPos : it.mainPos) + (rel != null ? rel[1] : 0));
            extent = Math.max(extent, ys[i] + f.height);
            if (f.pending != null) {
                if (pend == null) pend = new ArrayList<>();
                for (OutOfFlow.Pending q : f.pending) pend.add(q.lift(xs[i], ys[i], f.box));
            }
            LayoutFragment[] used = it.slots.used(f);
            if (used != null) {
                if (slots == null) slots = new LayoutFragment[n][];
                slots[i] = used;
            }
        }
        if (nLines > 0) { // 最初の行のベースライン（ベースラインで揃える最初の項目、無ければ最初の項目。§8.5）
            List<FlexItem> first = line(0);
            baseFirst = fl.itemBaseline(first.get(0));
            if (row) {
                for (FlexItem it : first) {
                    if (!Float.isNaN(it.baseline)) {
                        baseAligned = fl.itemBaseline(it);
                        break;
                    }
                }
            }
        }
        Input in = new Input(frame, all, run, end, from, to, innerMain, targets, place, at, nth, this, baseAligned, baseFirst);
        return new FlowChunk(source, null, frags, xs, ys, extent, 0, 0, 0, 0, false, slots,
                pend == null ? null : pend.toArray(new OutOfFlow.Pending[0]), 0, in, in);
    }
}
