package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChunk;
import io.github.bulixengine.core.box.BoxNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * flex の容器の項目を塊ごとに組む手順と、その 1 回の整形の作業域（M8-22。決定 DO）: 箱の塊ごとの項目の要約（{@link FlexRun}）→ 行の区画
 * （{@link FlexSegment}。折り返す容器は塊から始まる行、折り返さない容器は塊の全ての項目）→ 区画の要約の足し合わせで容器全体の結果（主軸の大きさ・
 * 柔軟な長さ・行の交差軸の大きさ・揃えの余り）→ 区画を置く。要約も区画も前回の容器の断片のものを鍵で使い回し、変わった塊と全体の結果が変わった
 * 区画だけを組む。
 *
 * <p>全体で項目ごとに数えるのは、折り返す容器の行の分け目（要約の値の足し算）と、柔軟な長さを解く余りがある折り返さない容器の解決だけ。
 * どちらも確保は塊の数に比例する（後者は全体に効く変更として全ての項目を解く）。</p>
 *
 * <p>前回の要約・区画と項目の前回の候補は {@link ChunkPriors} が引く。</p>
 *
 * <p>小さな容器（塊が 1 つ）を組み直すたびに物を増やさないよう、作業域は 1 つの物に持ち、塊・区画が 1 つなら配列を作らない。</p>
 */
final class FlexChunks extends ChunkPriors {
    /** 区画の表の 1 区画の欄の数（{@link #seg}）。 */
    private static final int SEG = 4;

    private final FlexLines fl;

    /** この整形で要約を作った塊の項目（区画がそのまま測る。塊が 1 つなら {@code fresh0}）。 */
    private FlexItem[][] fresh;
    private FlexItem[] fresh0;
    private boolean anyFresh;

    /**
     * 行の区画の表: 区画 j は {@code runs[seg[4j]]} の {@code seg[4j+1]} から {@code runs[seg[4j+2]]} の {@code seg[4j+3]} の前まで。null なら
     * 区画 j は要約 j の全て（空の要約の無い、折り返さない容器。表を作らない）。
     */
    private int[] seg;
    private int ns;
    private FlexRun[] runs;
    /** 測った区画（使い回す区画は null。区画が 1 つなら {@code work0}）。 */
    private FlexSegment work0;
    private FlexSegment[] work;

    // 結果
    private FlowChunk[] chunks;
    private float[] chunkY;
    private List<BoxNode> outOfFlow = Collections.emptyList(); // 空の並びをたどっても確保しない
    private float contentH, baseline = Float.NaN;

    private FlexChunks(BoxNode node, FlexLines fl, LayoutFragment prior) {
        super(node, prior);
        this.fl = fl;
    }

    @Override
    int runCount(Object input) {
        return input instanceof FlexSegment.Input in ? in.runCount() : -1;
    }

    @Override
    Object run(Object input, int q) {
        return ((FlexSegment.Input) input).run(q);
    }

    @Override
    BoxChunk source(Object run) {
        return ((FlexRun) run).source;
    }

    FlowChunk[] chunks() { return chunks; }

    float[] chunkY() { return chunkY; }

    /** 流れの外の子（文書の順）。 */
    List<BoxNode> outOfFlow() { return outOfFlow; }

    /** 内容の高さ（内容ボックス）。 */
    float contentH() { return contentH; }

    /** 容器の最初のベースライン（内容ボックスの上端から。項目が無ければ NaN）。 */
    float baseline() { return baseline; }

    static FlexChunks layout(BoxNode node, FlexLines fl, BoxNode legend, float minCH, float maxCH, LayoutFragment prior, LayoutSession s) {
        FlexChunks w = new FlexChunks(node, fl, prior);
        w.run(legend, minCH, maxCH, s);
        return w;
    }

    // ---- 前回の区画 ----

    /** 前回の最初の区画の鍵（無ければ null。容器の値・置く値が同じなら作り直さずに使う）。 */
    private FlexSegment.Input prevInput() {
        return prevSegs.length > 0 && prevSegs[0].input instanceof FlexSegment.Input in ? in : null;
    }

    /** 塊 {@code k} の項目の候補を引く範囲にした作業域（{@link #range}）。 */
    private FlexChunks at(int k) {
        range(k);
        return this;
    }

    /** この整形で要約 {@code k} を作ったときの項目（無ければ null）。 */
    FlexItem[] fresh(int k) {
        if (!anyFresh) return null;
        return fresh != null ? fresh[k] : fresh0;
    }

    /** 要約 {@code k} を作った項目を置く（{@link FlexRun#build}）。 */
    void setFresh(int k, FlexItem[] items) {
        anyFresh = true;
        if (nc > 1) {
            if (fresh == null) fresh = new FlexItem[nc][];
            fresh[k] = items;
        } else {
            fresh0 = items;
        }
    }

    // ---- 区画の表 ----

    /** 区画 {@code ns} を要約 {@code k} の項目 {@code i} から始める（終わりは次の区画を始めるときか {@link #closeLast}）。 */
    private void open(int k, int i) {
        if (SEG * (ns + 1) > seg.length) seg = Arrays.copyOf(seg, seg.length * 2);
        seg[SEG * ns] = k;
        seg[SEG * ns + 1] = i;
        seg[SEG * ns + 2] = k;
        seg[SEG * ns + 3] = i;
        ns++;
    }

    /** 最後の区画を要約 {@code k} の項目 {@code i} の前で終える（要約の先頭で終わるなら前の要約の終わりにして、触れない要約を鍵に入れない）。 */
    private void closeLast(int k, int i) {
        while (i == 0 && k > seg[SEG * (ns - 1)]) i = runs[--k].size();
        seg[SEG * (ns - 1) + 2] = k;
        seg[SEG * (ns - 1) + 3] = i;
    }

    private int segRun(int j) { return seg == null ? j : seg[SEG * j]; }

    private int segFrom(int j) { return seg == null ? 0 : seg[SEG * j + 1]; }

    private int segEnd(int j) { return seg == null ? j : seg[SEG * j + 2]; }

    private int segTo(int j) { return seg == null ? runs[j].size() : seg[SEG * j + 3]; }

    // ---- 手順 ----

    private void run(BoxNode legend, float minCH, float maxCH, LayoutSession s) {
        FlexRun.Context ctx = FlexRun.Context.of(fl, node.style.flexGrid.alignItems, legend, s, prevCount() > 0 ? ((FlexRun) prevRun(0)).ctx : null);
        FlexRun[] runs = new FlexRun[nc];
        boolean ordered = false;
        for (int k = 0; k < nc; k++) {
            BoxChunk c = node.flow.chunk(k);
            int i = priorRun(k);
            FlexRun r = i >= 0 && ((FlexRun) prevRun(i)).reusableFor(c, ctx) ? (FlexRun) prevRun(i) : FlexRun.build(c, ctx, fl, range(k), this, k);
            runs[k] = r;
            ordered |= r.ordered;
        }
        boolean keyed = !ordered;
        if (ordered) {
            runs = FlexRun.reorder(runs);
            anyFresh = false; // 並べ替えた要約は塊と対応しない
        }
        for (FlexRun r : runs) {
            if (r.oof == null) continue;
            if (outOfFlow.isEmpty()) outOfFlow = new ArrayList<>();
            for (BoxNode b : r.oof) outOfFlow.add(b);
        }

        // 行の区画と、最も長い行
        this.runs = runs;
        int total = 0;
        float longest = 0, gap = fl.mainGap();
        if (!fl.wrap()) {
            boolean anyEmpty = false;
            for (FlexRun r : runs) anyEmpty |= r.size() == 0;
            if (anyEmpty) seg = new int[SEG * runs.length];
            float sum = 0;
            for (int k = 0; k < runs.length; k++) {
                if (runs[k].size() == 0) continue;
                if (seg != null) {
                    open(k, 0);
                    closeLast(k, runs[k].size());
                } else {
                    ns++;
                }
                sum += runs[k].sumOuter;
                total += runs[k].size();
            }
            longest = total > 0 ? sum + gap * (total - 1) : 0;
        } else {
            seg = new int[SEG * Math.max(1, runs.length)];
            float limit = fl.breakLimit(), used = 0;
            boolean empty = true;
            for (int k = 0; k < runs.length; k++) {
                FlexRun r = runs[k];
                for (int i = 0; i < r.size(); i++) {
                    float outer = r.outer(i);
                    if (empty || (!Float.isNaN(limit) && used + gap + outer > limit + 0.01f)) { // 行の始まり
                        if (!empty) longest = Math.max(longest, used);
                        if (ns == 0 || segRun(ns - 1) != k) { // 区画は塊から始まる最初の行で始める
                            if (ns > 0) closeLast(k, i);
                            open(k, i);
                        }
                        used = outer;
                        empty = false;
                    } else {
                        used += gap + outer;
                    }
                    total++;
                }
            }
            if (ns > 0) {
                closeLast(runs.length - 1, runs[runs.length - 1].size());
                longest = Math.max(longest, used);
            }
        }
        float innerMain = fl.row() ? fl.cw() : !Float.isNaN(fl.ch()) ? fl.ch() : FlexLines.clamp(longest, minCH, maxCH);
        float[][] targets = fl.wrap() ? null : targets(longest, innerMain);

        // 測る段: 測る段の入力が前回の区画と同じなら前回の要約、違えば測る（前回の区画は chunks に置いておき、置く段で使い回すか比べる）
        FlexSegment.Input prevIn = prevInput();
        FlexSegment.Frame frame = FlexSegment.Frame.of(fl, prevIn != null ? prevIn.frame : null);
        if (ns > 1) work = new FlexSegment[ns];
        chunks = new FlowChunk[ns];
        // 区画が読む主軸の大きさ: 折り返す容器は行に分けて解く大きさ、折り返さない row は裏返しの基準。折り返さない column は読まない（区画の中の
        // 位置で置き、裏返しは流れの位置が持つ）ので鍵に入れない（内容の高さで決まる容器で、1 項目が伸びても他の区画を組み直さない）
        float keyMain = fl.wrap() || fl.row() ? innerMain : 0;
        for (int j = 0; j < ns; j++) {
            float[] tj = targets == null ? null : targets[j];
            int m = keyed ? priorAt(segRun(j)) : -1; // 並べ替えない容器の要約の並びは箱の塊の並び
            FlowChunk pc = m >= 0 ? prevSegs[m] : null;
            if (pc != null && pc.input instanceof FlexSegment.Input pin && pin.sameBase(frame, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj)) {
                chunks[j] = pc;
            } else {
                setWork(j, FlexSegment.measure(fl, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, at(keyed ? segRun(j) : -1)));
            }
        }

        // 容器全体の結果（容器で 1 つの置く値）を決め、区画の位置・横の位置の順に置く（全体の結果が同じ区画は前回の断片をそのまま使う）
        chunkY = new float[ns];
        boolean row = fl.row();
        FlexSegment.Place prevPlace = prevIn != null ? prevIn.place : null;
        float innerCross;
        if (!fl.wrap()) {
            float used = total > 0 ? gap * (total - 1) : 0, crossNB = 0, above = 0, below = 0;
            int autos = 0;
            for (int j = 0; j < ns; j++) {
                FlexStats o = stats(j);
                used += o.used();
                autos += o.autos();
                crossNB = Math.max(crossNB, o.natural());
                above = Math.max(above, o.above());
                below = Math.max(below, o.below());
            }
            float natural = Math.max(crossNB, above + below);
            innerCross = !row ? fl.cw() : !Float.isNaN(fl.ch()) ? fl.ch() : FlexLines.clamp(natural, minCH, maxCH);
            FreeSpace spare = fl.mainSpacing(used, autos, total, innerMain);
            FlexSegment.Place place = FlexSegment.Place.of(0, innerCross, above, spare.shared(), autos > 0, FreeSpace.NONE, FreeSpace.NONE, prevPlace);
            float natural0 = 0; // 余りを除いた位置
            for (int j = 0, nth = 0; j < ns; j++) {
                FlexStats o = stats(j);
                float pos = natural0 + spare.before(nth);
                chunkY[j] = row ? 0 : fl.reverse() ? innerMain - pos : pos;
                place(j, keyed, frame, keyMain, targets, place, row ? pos : 0, place.uneven() ? nth : 0, s);
                natural0 += o.used() + gap * o.count();
                nth += autos > 0 ? o.autos() : o.count();
            }
        } else {
            int lines = 0;
            float sum = 0;
            for (int j = 0; j < ns; j++) {
                FlexStats o = stats(j);
                lines += o.lines();
                sum += o.natural();
            }
            sum += fl.crossGap() * Math.max(0, lines - 1);
            innerCross = !row ? fl.cw() : !Float.isNaN(fl.ch()) ? fl.ch() : FlexLines.clamp(sum, minCH, maxCH);
            FreeSpace[] ca = fl.contentAlign(lines, sum, innerCross);
            FlexSegment.Place place = FlexSegment.Place.of(row ? 0 : innerCross, 0, 0, FreeSpace.NONE, false, ca[0].shared(), ca[1].shared(), prevPlace);
            float natural0 = 0;
            for (int j = 0, nth = 0; j < ns; j++) {
                FlexStats o = stats(j);
                float p = natural0 + ca[0].before(nth) + ca[1].before(nth);
                chunkY[j] = !row ? 0 : fl.wrapReverse() ? innerCross - p : p;
                place(j, keyed, frame, keyMain, targets, place, row ? 0 : p, place.uneven() ? nth : 0, s);
                natural0 += o.natural() + fl.crossGap() * o.lines();
                nth += o.lines();
            }
        }
        if (ns > 0) { // 最初の行のベースライン（折り返さない容器の行は全ての区画にまたがる）
            for (int j = 0; j < (fl.wrap() ? 1 : ns) && Float.isNaN(baseline); j++) {
                FlexSegment.Input o = (FlexSegment.Input) chunks[j].input;
                if (!Float.isNaN(o.baseAligned)) baseline = chunkY[j] + o.baseAligned;
            }
            if (Float.isNaN(baseline)) baseline = chunkY[0] + ((FlexSegment.Input) chunks[0].input).baseFirst;
        }
        contentH = row ? innerCross : innerMain;
    }

    /** 区画 {@code j} の測る段の要約（測った区画はその値、使い回す区画は前回の値）。 */
    private FlexStats stats(int j) {
        FlexSegment w = work(j);
        return w != null ? w : (FlexSegment.Input) chunks[j].input;
    }

    private FlexSegment work(int j) {
        return work != null ? work[j] : work0;
    }

    private void setWork(int j, FlexSegment w) {
        if (work != null) work[j] = w;
        else work0 = w;
    }

    /** 置く段: 区画 {@code j} を全体の結果 {@code place}・横の位置 {@code at}・最初の物の番号 {@code nth} で置く（前回の区画が同じ鍵なら使い回す）。 */
    private void place(int j, boolean keyed, FlexSegment.Frame frame, float keyMain, float[][] targets, FlexSegment.Place place, float at,
                       int nth, LayoutSession s) {
        BoxChunk source = keyed ? runs[segRun(j)].source : null;
        FlowChunk pc = chunks[j];
        FlexSegment w = work(j);
        if (w == null && pc.source == source && ((FlexSegment.Input) pc.input).samePlace(place, at, nth)) {
            s.cache().chunkHit();
            return;
        }
        float[] tj = targets == null ? null : targets[j];
        if (w == null) { // 測る段は前回と同じで、置く値だけが違う: 測り直す（前回と同じ値になる。要約は前回のもので、この整形で作った項目は無い）
            w = FlexSegment.measure(fl, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, at(keyed ? segRun(j) : -1));
        }
        chunks[j] = w.finish(frame, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, place, at, nth, source, s);
        s.cache().chunkComputed();
    }

    /**
     * 折り返さない容器の区画ごとの解いた主軸の大きさ（CSS Flexbox §9.7）。伸ばす・縮める余りを受ける項目が無ければ（仮の大きさの和が主軸の大きさと
     * 同じで、縮める項目の基準の大きさが仮の大きさに等しいときを含む）全て仮の大きさのままなので null。あれば全ての項目を解く（全体に効く変更）。
     */
    private float[][] targets(float used, float innerMain) {
        boolean growable = false, shrinkable = false, above = false;
        for (FlexRun r : runs) {
            growable |= r.growable;
            shrinkable |= r.shrinkable;
            above |= r.shrinkAbove;
        }
        boolean growing = used < innerMain;
        if (growing ? !growable : !shrinkable || (used == innerMain && !above)) return null;
        List<FlexItem> line = new ArrayList<>();
        for (int j = 0; j < ns; j++) {
            FlexRun r = runs[segRun(j)];
            FlexItem[] made = fresh(segRun(j)); // この整形で値を決めた項目はそのまま解く（区画が同じ項目を測る）
            for (int i = 0; i < r.size(); i++) {
                line.add(made != null ? made[i] : new FlexItem(r.get(FlexRun.BASE, i), r.get(FlexRun.HYP, i), r.get(FlexRun.MIN, i),
                        r.get(FlexRun.MAX, i), r.get(FlexRun.GROW, i), r.get(FlexRun.SHRINK, i), r.get(FlexRun.MARGINS, i)));
            }
        }
        fl.resolveFlexible(line, innerMain);
        float[][] out = new float[ns][];
        int at = 0;
        for (int j = 0; j < ns; j++) {
            float[] t = new float[runs[segRun(j)].size()];
            for (int i = 0; i < t.length; i++) t[i] = line.get(at++).target;
            out[j] = t;
        }
        return out;
    }
}
