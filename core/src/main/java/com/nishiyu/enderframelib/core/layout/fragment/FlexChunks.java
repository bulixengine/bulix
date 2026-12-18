package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * flex の容器の項目を塊ごとに組む手順と、その 1 回の整形の作業域（M8-22。決定 DO）: 箱の塊ごとの項目の要約（{@link FlexRun}）→ 行の区画
 * （{@link FlexSegment}。折り返す容器は塊から始まる行、折り返さない容器は塊の全ての項目）→ 区画の要約の足し合わせで容器全体の結果（主軸の大きさ・
 * 柔軟な長さ・行の交差軸の大きさ・揃えの余り）→ 区画を置く。要約も区画も前回の容器の断片のものを鍵で使い回し、変わった塊と全体の結果が変わった
 * 区画だけを組む。
 *
 * <p>全体で項目ごとに数えるのは、折り返す容器の行の分け目（要約の値の足し算）と、柔軟な長さを解く余りがある折り返さない容器の解決だけ。
 * どちらも確保は塊の数に比例する（後者は全体に効く変更として全ての項目を解く）。</p>
 *
 * <p>前回の要約と今の箱の塊の対応（{@link #align}）は、両方の並びを前から突き合わせて取る（塊は箱の子の構造の共有で前回と同じ順に並ぶ）。
 * 差し込み・取り除き・置き換えは数個先までの先読みで追い、追えなくなったとき（大きな並べ替え）だけ前回の要約の表を作って引く
 * （1 件の変更で塊の数に比例する表を作らない）。項目の前回の候補（{@link #slots}）は作り直す分だけ集める: 同じ塊の前回の区画とその前後（折り返す
 * 容器は塊の項目が前後の区画の行に入る）、無ければ前後の当たった区画の間（項目を足した・除いた所）から、箱の同一性か同じ節で引く。項目は最終の
 * 断片と 2 パス測定の他の断片（{@link FlowChunk#slots}）を候補の集まり（{@link LayoutCache.Slots}）にする。</p>
 *
 * <p>小さな容器（塊が 1 つ）を組み直すたびに物を増やさないよう、作業域は 1 つの物に持ち、塊・区画が 1 つなら配列を作らない。</p>
 */
final class FlexChunks {
    /** 区画の表の 1 区画の欄の数（{@link #seg}）。 */
    private static final int SEG = 4;
    /** 突き合わせで先を読む数。 */
    private static final int LOOKAHEAD = 4;
    private static final FlowChunk[] NO_SEGS = {};

    private final BoxNode node;
    private final FlexLines fl;
    private final int nc;

    // 前回の容器の断片
    private final FlowChunk[] prevSegs;
    /** 前回の要約（並びの順。塊の無い要約〈並べ替えた容器〉は持たない）と、その要約から始まる区画の位置（無ければ -1）。どちらも null なら要約 i は区画 i のもの。 */
    private FlexRun[] prevRuns;
    private int[] prevSegOf;
    private int prevCount;
    /** 項目の候補を引く範囲と、たどる位置・外れたときの表（{@link #range}）。 */
    private int lo = Integer.MIN_VALUE, hi = Integer.MIN_VALUE, cursorSeg, cursorAt;
    private Map<BoxNode, Object[]> byBox;
    private Map<HtmlNode, Object[]> byNode;

    /** 今の箱の塊ごとの前回の要約の位置（{@link #align}。無ければ -1。塊が 1 つなら {@code priorRun0}）。 */
    private int[] priorRun;
    private int priorRun0;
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
        this.node = node;
        this.fl = fl;
        this.nc = node.flow.chunkCount();
        this.prevSegs = prior == null || prior.flow == null ? NO_SEGS : prior.flow.chunks;
        indexPrior();
        if (nc > 1) priorRun = new int[nc];
        align();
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

    // ---- 前回の要約と区画 ----

    /**
     * 前回の要約の並び。区画 i が 1 つの要約だけに触れ、その塊から始まるなら（折り返さない容器。折り返す容器で行が塊をまたがないとき）、要約 i は
     * 区画 i のものなので表を作らない。
     */
    private void indexPrior() {
        FlowChunk[] segs = prevSegs;
        boolean direct = true;
        for (int i = 0; i < segs.length && direct; i++) {
            direct = segs[i].input instanceof FlexSegment.Input in && in.runCount() == 1 && in.run(0).source == segs[i].source;
        }
        if (direct) {
            prevCount = segs.length;
            return;
        }
        int n = 0;
        for (FlowChunk c : segs) if (c.input instanceof FlexSegment.Input in) n += in.runCount();
        prevRuns = new FlexRun[n];
        prevSegOf = new int[n];
        int at = 0;
        for (int i = 0; i < segs.length; i++) {
            if (!(segs[i].input instanceof FlexSegment.Input in)) continue;
            for (int q = 0, m = in.runCount(); q < m; q++) {
                FlexRun r = in.run(q);
                if (r.source == null) continue;
                boolean starts = q == 0 && segs[i].source == r.source;
                if (at > 0 && prevRuns[at - 1] == r) { // 行が塊をまたぐと前の区画も同じ要約を持つ
                    if (starts) prevSegOf[at - 1] = i;
                    continue;
                }
                prevRuns[at] = r;
                prevSegOf[at++] = starts ? i : -1;
            }
        }
        prevCount = at;
    }

    /** 前回の要約の位置 {@code i} の要約。 */
    private FlexRun prevRun(int i) {
        return prevRuns != null ? prevRuns[i] : ((FlexSegment.Input) prevSegs[i].input).run(0);
    }

    /** 前回の要約の位置 {@code i} の要約から始まる前回の区画の位置（無ければ -1）。 */
    private int prevSegOf(int i) {
        return i < 0 ? -1 : prevSegOf == null ? i : prevSegOf[i];
    }

    private int priorRun(int k) {
        return priorRun != null ? priorRun[k] : priorRun0;
    }

    private void setPriorRun(int k, int i) {
        if (priorRun != null) priorRun[k] = i;
        else priorRun0 = i;
    }

    /** 今の塊 {@code k} の前回の区画の位置（無ければ -1）。 */
    private int priorAt(int k) {
        return prevSegOf(priorRun(k));
    }

    /** 今の箱の塊ごとに前回の要約の位置を引く。 */
    private void align() {
        Map<BoxChunk, Integer> index = null;
        int m = 0;
        for (int k = 0; k < nc; k++) {
            BoxChunk c = node.flow.chunk(k);
            if (index != null) {
                Integer i = index.get(c);
                setPriorRun(k, i != null ? i : -1);
                continue;
            }
            int found = ahead(c, m);
            if (found >= 0) {
                setPriorRun(k, found);
                m = found + 1;
                continue;
            }
            setPriorRun(k, -1); // 新しい塊（差し込み・置き換え）か、遠くへ動いた塊
            if (k + 1 < nc && m < prevCount && ahead(node.flow.chunk(k + 1), m) < 0 && ahead(node.flow.chunk(k + 1), m + LOOKAHEAD) < 0) {
                index = new IdentityHashMap<>(prevCount); // 次の塊も近くに無い: 並びを追えないので表で引く
                for (int i = 0; i < prevCount; i++) index.put(prevRun(i).source, i);
            }
        }
    }

    /** 前回の要約の {@code m} から先読みの数の内で、塊 {@code c} の要約の位置（無ければ -1）。 */
    private int ahead(BoxChunk c, int m) {
        for (int i = Math.max(0, m), end = Math.min(prevCount, m + LOOKAHEAD + 1); i < end; i++) if (prevRun(i).source == c) return i;
        return -1;
    }

    /** 前回の最初の区画の鍵（無ければ null。容器の値・置く値が同じなら作り直さずに使う）。 */
    private FlexSegment.Input prevInput() {
        return prevSegs.length > 0 && prevSegs[0].input instanceof FlexSegment.Input in ? in : null;
    }

    /**
     * 塊 {@code k} の項目の候補を引く範囲: 同じ塊の前回の区画と前後、無ければ前後の当たった区画の間（{@code k < 0} は全て）。続く塊は同じ範囲を
     * 引くので、範囲が同じなら候補のたどる位置を続ける。
     */
    FlexChunks range(int k) {
        if (k < 0 || k >= nc) return range(0, prevSegs.length - 1);
        if (priorAt(k) >= 0) return range(priorAt(k) - 1, priorAt(k) + 1);
        int p = k - 1, q = k + 1;
        while (p >= 0 && priorAt(p) < 0) p--;
        while (q < nc && priorAt(q) < 0) q++;
        return range(p >= 0 ? priorAt(p) : 0, q < nc ? priorAt(q) : prevSegs.length - 1);
    }

    /**
     * 項目の候補を引く範囲を前回の区画 {@code from}〜{@code to}（両端を含む。範囲の外は切り詰める）にする。項目は前回と同じ順に引かれるので、
     * 範囲の区画の断片を順にたどって当て、外れたときだけ範囲の表を 1 度作って引く（小さな容器で毎回表を作らない）。
     */
    private FlexChunks range(int from, int to) {
        from = Math.max(0, from);
        to = Math.min(to, prevSegs.length - 1);
        if (from != lo || to != hi) {
            lo = from;
            hi = to;
            cursorSeg = from;
            cursorAt = 0;
            byBox = null;
            byNode = null;
        }
        return this;
    }

    /** 項目 {@code item} の前回の候補（箱の同一性、無ければ同じ節。{@link #range} の範囲から）。 */
    LayoutCache.Slots slots(BoxNode item) {
        if (byBox == null) {
            while (cursorSeg <= hi && cursorAt >= prevSegs[cursorSeg].frags.length) {
                cursorSeg++;
                cursorAt = 0;
            }
            if (cursorSeg <= hi) {
                FlowChunk c = prevSegs[cursorSeg];
                LayoutFragment f = c.frags[cursorAt];
                if (f != null && f.box != null && (f.box == item
                        || item.pseudo == BoxNode.Pseudo.NONE && f.box.pseudo == BoxNode.Pseudo.NONE && f.box.node == item.node)) {
                    LayoutFragment[] sl = c.slots != null ? c.slots[cursorAt] : null;
                    cursorAt++;
                    return new LayoutCache.Slots(f, sl);
                }
            }
            if (lo > hi) return new LayoutCache.Slots(null, null);
            index();
        }
        Object[] e = byBox.get(item);
        if (e == null && item.pseudo == BoxNode.Pseudo.NONE) e = byNode.get(item.node);
        return e == null ? new LayoutCache.Slots(null, null) : new LayoutCache.Slots((LayoutFragment) e[0], (LayoutFragment[]) e[1]);
    }

    private void index() {
        byBox = new IdentityHashMap<>();
        byNode = new IdentityHashMap<>();
        for (int k = lo; k <= hi; k++) {
            FlowChunk c = prevSegs[k];
            for (int i = 0; i < c.frags.length; i++) {
                LayoutFragment f = c.frags[i];
                if (f == null || f.box == null) continue;
                Object[] e = {f, c.slots != null ? c.slots[i] : null};
                byBox.put(f.box, e);
                if (f.box.pseudo == BoxNode.Pseudo.NONE) byNode.put(f.box.node, e);
            }
        }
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

    /** 最後の区画を要約 {@code k} の項目 {@code i} の前で終える。 */
    private void closeLast(int k, int i) {
        seg[SEG * (ns - 1) + 2] = k;
        seg[SEG * (ns - 1) + 3] = i;
    }

    private int segRun(int j) { return seg == null ? j : seg[SEG * j]; }

    private int segFrom(int j) { return seg == null ? 0 : seg[SEG * j + 1]; }

    private int segEnd(int j) { return seg == null ? j : seg[SEG * j + 2]; }

    private int segTo(int j) { return seg == null ? runs[j].size() : seg[SEG * j + 3]; }

    // ---- 手順 ----

    private void run(BoxNode legend, float minCH, float maxCH, LayoutSession s) {
        FlexRun.Context ctx = FlexRun.Context.of(fl, node.style.flexGrid.alignItems, legend, s, prevCount > 0 ? prevRun(0).ctx : null);
        FlexRun[] runs = new FlexRun[nc];
        boolean ordered = false;
        for (int k = 0; k < nc; k++) {
            BoxChunk c = node.flow.chunk(k);
            int i = priorRun(k);
            FlexRun r = i >= 0 && prevRun(i).reusableFor(c, ctx) ? prevRun(i) : FlexRun.build(c, ctx, fl, range(k), this, k);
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
                setWork(j, FlexSegment.measure(fl, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, range(keyed ? segRun(j) : -1)));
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
            float[] sp = fl.mainSpacing(used, autos, total, innerMain);
            float autoM = sp[0], start = sp[1], between = sp[2];
            FlexSegment.Place place = FlexSegment.Place.of(0, innerCross, above, between, autoM, 0, 0, prevPlace);
            float pos = start;
            for (int j = 0; j < ns; j++) {
                FlexStats o = stats(j);
                chunkY[j] = row ? 0 : fl.reverse() ? innerMain - pos : pos;
                place(j, keyed, frame, keyMain, targets, place, row ? pos : 0, s);
                pos += o.used() + autoM * o.autos() + between * o.count();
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
            float[] ca = fl.contentAlign(lines, sum, innerCross);
            FlexSegment.Place place = FlexSegment.Place.of(row ? 0 : innerCross, 0, 0, 0, 0, ca[0], ca[2], prevPlace);
            float p = ca[1];
            for (int j = 0; j < ns; j++) {
                FlexStats o = stats(j);
                chunkY[j] = !row ? 0 : fl.wrapReverse() ? innerCross - p : p;
                place(j, keyed, frame, keyMain, targets, place, row ? 0 : p, s);
                p += o.natural() + (ca[0] + ca[2]) * o.lines();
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

    /** 置く段: 区画 {@code j} を全体の結果 {@code place}・横の位置 {@code at} で置く（前回の区画が同じ鍵なら使い回す）。 */
    private void place(int j, boolean keyed, FlexSegment.Frame frame, float keyMain, float[][] targets, FlexSegment.Place place, float at,
                       LayoutSession s) {
        BoxChunk source = keyed ? runs[segRun(j)].source : null;
        FlowChunk pc = chunks[j];
        FlexSegment w = work(j);
        if (w == null && pc.source == source && ((FlexSegment.Input) pc.input).samePlace(place, at)) {
            s.cache().chunkHit();
            return;
        }
        float[] tj = targets == null ? null : targets[j];
        if (w == null) { // 測る段は前回と同じで、置く値だけが違う: 測り直す（前回と同じ値になる。要約は前回のもので、この整形で作った項目は無い）
            w = FlexSegment.measure(fl, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, range(keyed ? segRun(j) : -1));
        }
        chunks[j] = w.finish(frame, runs, segRun(j), segEnd(j), segFrom(j), segTo(j), keyMain, tj, place, at, source, s);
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
