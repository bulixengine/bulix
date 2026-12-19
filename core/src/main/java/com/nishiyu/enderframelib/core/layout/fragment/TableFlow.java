package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.BorderSpacing;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/**
 * 表の整形（Engine v3 M2b-4・M8-22。CSS 2.2 §17）: 部品の並び（{@link TableRows}）、行の帯の要約（{@link TableBand}）・列幅
 * （{@link TableColumns}）・枠線の重ね（{@link TableBorders}）・帯の整形（{@link TableBandLayout}）・キャプションをつなぐ。
 *
 * <p><b>帯ごとに使い回す</b>（M8-22。決定 DO）: 行グループの子は箱の塊ごとの帯（{@link FlowChunk}）に並ぶ。帯の鍵は
 * {@code (箱の塊 ==, 全体の結果 TableBand.Input 値等価)} で、全体の結果は帯の外で決まる値（列の線の位置・間隔・% の基準・表の高さが確定したか、
 * 枠線を重ねる表のセルの使う枠線、余った高さを配った行の高さ）だけ。列幅は帯の要約（前回の帯の断片が持つ）の足し合わせだけで決めるので、
 * 1 件の文字の変更は変わった帯のセルだけを整形し、他の帯の断片を同じ参照のまま置く（位置だけがずれる帯は帯の位置 {@code chunkY} だけが替わる）。
 * 列の幅が変わる・余った高さを配るなど、全体の結果が変わる変更は全ての帯を組み直す。枠線を重ねる表は帯の要約（寄与がセルの使う枠線に依る）と
 * 使う枠線を毎回全体から求める（帯の断片は鍵が同じなら使い回す）。</p>
 *
 * <p>行グループと行は自分では整形されず、表が大きさと子の位置を決めた断片になる。表の高さの指定は行の部分の下限で、キャプションは
 * その外に足す（CSS 2.2 §17.4）。表の幅は列の最小幅の和より狭くならない（§17.5.2）。表の断片の子は、最初の塊がキャプションと行グループ
 * （文書の順）、続く塊が表の直下の行の帯。</p>
 */
final class TableFlow implements FormattingEngine {
    static final TableFlow INSTANCE = new TableFlow();

    private TableFlow() { }

    /** 1 回の整形の作業域: 部品・帯・枠線・間隔・縁。 */
    private static final class Work {
        final TableRows parts;
        final List<TableStructure.RowBand> slices;
        final List<TableBand> bands;
        /** 枠線を重ねる表の帯ごとのセルの使う枠線（分離した表は null）。 */
        final TableBorders.Edges[][] borders;
        final boolean collapse;
        final float hs, vs;
        final int columnCount;
        final boolean[] collapsedColumns;
        /**
         * 表の外枠の縁（枠線を重ねる表は表が重ねて決めた枠線の半分を持ち、padding を持たない。CSS 2.2 §17.6.2）。幅・高さは他の箱と同じ式
         * （{@link BoxGeometry#specifiedWidth}・{@link BoxGeometry#clampWidth} ほか。M8-1）をこの縁で解く。
         */
        final BoxGeometry edges;

        Work(BoxNode node, float cbw, TablePriors priors, LayoutSession s) {
            Style st = node.style;
            parts = TableRows.of(node);
            collapse = st.inherited.borderCollapse == CssKeywords.BorderCollapse.COLLAPSE;
            // 分離した表は前回の帯の要約を使い回す（枠線を重ねる表の寄与は隣の帯の行で決まる使う枠線に依る）
            slices = TableStructure.slices(parts, (b, clamp) -> collapse ? null : priorBand(priors, b, clamp, s));
            TableBorders.Edges e = null;
            borders = collapse ? new TableBorders.Edges[slices.size()][] : null;
            if (collapse) {
                TableStructure t = TableStructure.of(parts, slices);
                e = TableBorders.collapse(node, t, s.writingMode(), s);
                int k = 0;
                for (int i = 0; i < slices.size(); i++) {
                    TableBorders.Edges[] be = new TableBorders.Edges[slices.get(i).band().cells.length];
                    for (int j = 0; j < be.length; j++) be[j] = t.cells.get(k++).borders;
                    borders[i] = be;
                }
            }
            bands = new ArrayList<>(slices.size());
            int cols = parts.columns.size();
            for (int i = 0; i < slices.size(); i++) {
                TableBand b = slices.get(i).band();
                if (b.cellMin == null) b = b.measured(collapse ? borders[i] : null, s);
                bands.add(b);
                cols = Math.max(cols, b.columns);
            }
            columnCount = cols;
            collapsedColumns = new boolean[cols];
            for (int c = 0; c < parts.columns.size() && c < cols; c++) {
                collapsedColumns[c] = parts.columns.get(c).style.inherited.visibility == com.nishiyu.enderframelib.core.css.model.Visibility.COLLAPSE;
            }
            float[] spacing = collapse ? new float[2] : borderSpacing(st, s);
            hs = spacing[0];
            vs = spacing[1];
            edges = new BoxGeometry(st, cbw, e, collapse, s); // 枠線を重ねる表は padding を持たない（CSS 2.2 §17.6.2）
        }

        float hdec() { return edges.hdec(); }

        float vdec() { return edges.vdec(); }

        float spacingW() { return columnCount > 0 ? hs * (columnCount + 1) : 0; }

        /** 1 行目を持つ帯（無ければ -1）。 */
        int firstRowBand() {
            for (int i = 0; i < bands.size(); i++) if (bands.get(i).rows.length > 0) return i;
            return -1;
        }
    }

    /** 帯 {@code b} の前回の要約（同じ塊・切り方で寄与を求めたもの。無ければ null）。 */
    private static TableBand priorBand(TablePriors priors, TableRows.Band b, boolean clamp, LayoutSession s) {
        if (!b.reusable()) return null;
        int i = priors.find(b.chunk());
        if (i < 0 || !(priors.band(i).facts instanceof TableBand.Out o)) return null;
        return o.band().reusableFor(b.chunk(), clamp, s) ? o.band() : null;
    }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        BoxGeometry g = new BoxGeometry(st, space.edgeBase(), s);
        TablePriors priors = TablePriors.of(prior);
        Work w = new Work(node, space.edgeBase(), priors, s);
        int n = w.columnCount;
        float spacingW = w.spacingW(), hdec = w.hdec();
        float[] min = new float[n], max = new float[n], percent = TableColumns.percents(w.parts.columns, w.bands, n, s);
        boolean[] specified = new boolean[n];
        TableColumns.contributions(w.parts.columns, w.bands, w.collapsedColumns, w.hs, min, max, specified, s);
        float minContentW = TableColumns.sum(min) + spacingW + hdec;

        // 表の幅（border-box）: 親が決めた幅・指定の幅（min/max で挟む）・内容に合わせた幅（使える幅まで）。列の最小幅の和を下回らない
        float given = space.fixedWidth, spec = w.edges.specifiedWidth(node, cbw, cbw - g.mL - g.mR, MinMaxContext.of(space.percentHeightBase), s);
        boolean definite = !Float.isNaN(given) || !Float.isNaN(spec);
        boolean fixedLayout = !Float.isNaN(spec) && st.table.tableLayout == CssKeywords.TableLayout.FIXED;
        float W;
        if (!Float.isNaN(given)) {
            W = given;
        } else if (!Float.isNaN(spec)) {
            W = w.edges.clampWidth(st, spec, cbw, s);
        } else {
            float avail = Float.isFinite(cbw) ? Math.max(0, cbw - g.mL - g.mR) : Float.POSITIVE_INFINITY;
            float wanted = Math.max(TableColumns.sum(max), TableColumns.percentRequiredWidth(percent, max)) + spacingW + hdec;
            W = w.edges.clampWidth(st, Math.min(wanted, avail), cbw, s);
        }
        if (!fixedLayout) W = Math.max(W, minContentW);
        // キャプションの最小内容幅の寄与（CAPMIN）を下回らない（CSS Tables 3 §3.9.3。固定の表も。M8-16 ⑦。以前は内在サイズだけが数え、
        // 中身の無い表の caption は幅 0 に詰まった）
        for (BoxNode cap : w.parts.captions) W = Math.max(W, BoxSizing.outerContribution(cap, MinMaxContext.NONE, s).min + hdec);
        float target = Math.max(0, W - hdec - spacingW);
        float[] widths;
        if (fixedLayout) {
            int fr = w.firstRowBand();
            widths = TableColumns.fixed(n, w.parts.columns, fr >= 0 ? w.bands.get(fr) : null, fr >= 0 && w.collapse ? w.borders[fr] : null,
                    target, w.hs, s);
        } else {
            widths = TableColumns.distributePercent(min, max, specified, percent, definite ? Math.max(TableColumns.sum(min), target) : target);
        }
        for (int c = 0; c < n; c++) if (w.collapsedColumns[c]) widths[c] = 0;
        float contentW = LayoutUnit.snap(Math.max(TableColumns.sum(widths) + spacingW, W - hdec));
        W = LayoutUnit.snap(contentW + hdec);
        float ml = Float.isNaN(given) ? BoxSizing.marginLeft(g, cbw, W, space.containerRtl()) : g.mL;
        float[] colX = new float[n + 1];
        float x = w.hs;
        for (int c = 0; c < n; c++) {
            colX[c] = LayoutUnit.snap(x);
            x += widths[c] + w.hs;
        }
        colX[n] = LayoutUnit.snap(x);

        LayoutCache cache = s.cache();
        List<LayoutFragment> caps = new ArrayList<>();
        float captionTop = 0, captionBottom = 0;
        for (BoxNode cap : w.parts.captions) {
            LayoutFragment f = cache.layout(cap, s.space(contentW, Float.NaN, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT),
                    priors.single(cap), s);
            caps.add(f);
            BoxGeometry cg = new BoxGeometry(cap.style, contentW, s);
            float outer = f.height + cg.mT + cg.mB;
            if (bottomCaption(cap)) captionBottom += outer;
            else captionTop += outer;
        }

        // 確定した高さ・指定の高さ・幅を aspect-ratio で移した高さ（共通のサイジング核。M8-5 ④。表の箱に比が効く: CSS Sizing 4 §5.1）。
        // CONTENT_BLOCK_SIZE（column flex の内容基準の大きさ・自動の最小サイズ）は自分の height を掛けずに内容で測る
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, w.edges, W, true, s);
        float specH = bs.auto() ? bs.ratio() : bs.fixed();
        float rowW = Math.max(0, contentW - 2 * w.hs);
        TableBand.Input base = new TableBand.Input(colX, w.hs, w.vs, 0, rowW, space.percentHeightBase, st.facts.rtl,
                !Float.isNaN(specH) || !Float.isNaN(space.fixedHeight), s.writingMode(), null, null);
        Bands bands = new Bands(w, base, priors, s);
        int visible = bands.visible();
        float gridH = visible > 0 ? w.vs + bands.height() : 0; // 潰れた行は高さも前後の border-spacing も持たない
        float h = captionTop + gridH + captionBottom + w.vdec();
        // 表の高さの指定は行の部分（表の格子の箱）の下限で、キャプションはその外に足す。内容より低くはならない（CSS 2.2 §17.4・§17.5.3）
        if (!Float.isNaN(specH)) h = Math.max(h, specH + (Float.isNaN(space.fixedHeight) ? captionTop + captionBottom : 0));
        if (!space.contentBlockSize()) h = Math.max(h, w.edges.clampHeight(st, 0, space.percentHeightBase, s)); // min-height だけが効く
        h = LayoutUnit.snap(h);
        float extra = h - w.vdec() - captionTop - captionBottom - gridH;
        if (extra > 0 && visible > 0) { // 余った高さは行へ高さの比で配る（全て 0 なら等分。CSS Tables 3 §3.10.3）
            bands.distribute(extra);
            gridH += extra;
        } else {
            bands.distribute(0);
        }
        return assemble(node, space, g, w, W, h, ml, contentW, rowW, bands.out, caps, captionTop, gridH, prior, s);
    }

    /** 帯の断片の組み立て（前回の帯の断片を鍵で引き、外れた帯だけ整形する）。 */
    private static final class Bands {
        private final Work w;
        private final TableBand.Input base;
        private final TablePriors priors;
        private final LayoutSession s;
        /** 帯ごとの断片（余った高さを配る前は、前回の断片から配る前の高さだけを読む帯は null）と、その配る前の要約。 */
        final FlowChunk[] out;
        private final TableBand.Out[] natural;
        private final int[] priorAt;
        /** セルの候補を集めた前回の帯の範囲（続けて外れた帯は同じ範囲から引く）。 */
        private int cellsFrom = -2, cellsTo = -2;
        private TablePriors.Cells cells;

        Bands(Work w, TableBand.Input base, TablePriors priors, LayoutSession s) {
            this.w = w;
            this.base = base;
            this.priors = priors;
            this.s = s;
            int m = w.slices.size();
            out = new FlowChunk[m];
            natural = new TableBand.Out[m];
            priorAt = new int[m];
            for (int i = 0; i < m; i++) { // セルの候補の範囲（cellPriors）は後ろの帯の当たりも読むので先に全て引く
                TableStructure.RowBand sl = w.slices.get(i);
                priorAt[i] = sl.source() != null ? priors.find(sl.source()) : -1;
            }
            for (int i = 0; i < m; i++) {
                TableStructure.RowBand sl = w.slices.get(i);
                TableBand.Input in = input(i, null);
                FlowChunk p = priorAt[i] >= 0 ? priors.band(priorAt[i]) : null;
                if (p != null && p.reusableFor(sl.source(), in)) {
                    s.cache().chunkHit();
                    out[i] = p;
                } else if (p != null && p.input instanceof TableBand.Input pi && pi.sameBase(in) && p.facts instanceof TableBand.Out o) {
                    natural[i] = o; // 配った後の断片: 配る前の高さだけを読む（配る量が同じなら distribute で使い回す）
                    continue;
                } else {
                    out[i] = build(i, in);
                }
                natural[i] = (TableBand.Out) out[i].facts;
            }
        }

        private TableBand.Input input(int i, float[] heights) {
            TableStructure.RowBand sl = w.slices.get(i);
            boolean direct = w.parts.segments.get(sl.segment()).group() == null;
            return base.with(direct ? w.hs : 0, w.collapse ? w.borders[i] : null, heights);
        }

        private FlowChunk build(int i, TableBand.Input in) {
            s.cache().chunkComputed();
            BoxChunk source = w.slices.get(i).source();
            return TableBandLayout.layout(source, w.bands.get(i), in, cellPriors(i), s);
        }

        /** 帯 {@code i} のセルの候補: 同じ塊の前回の帯、無ければ前後の当たった帯の間の前回の帯。 */
        private TablePriors.Cells cellPriors(int i) {
            int from, to;
            if (priorAt[i] >= 0) {
                from = priorAt[i];
                to = from + 1;
            } else {
                from = 0;
                to = priors.bandCount();
                for (int j = i - 1; j >= 0; j--) if (priorAt[j] >= 0) { from = priorAt[j] + 1; break; }
                for (int j = i + 1; j < priorAt.length; j++) if (priorAt[j] >= 0) { to = priorAt[j]; break; }
            }
            if (from != cellsFrom || to != cellsTo) {
                cells = priors.cells(from, to);
                cellsFrom = from;
                cellsTo = to;
            }
            return cells;
        }

        int visible() {
            int v = 0;
            for (TableBand.Out o : natural) v += o.visible();
            return v;
        }

        /** 配る前の帯の高さの和（帯の高さは見える行の高さと後ろの間隔の和）。 */
        float height() {
            float h = 0;
            for (TableBand.Out o : natural) h += o.height();
            return h;
        }

        /**
         * 余った高さ {@code extra} を見える行へ高さの比で配り（全て 0 なら等分。丸めの残りは最後の見える行へ）、帯を配った高さで決める
         * （0 なら配らない）。配った高さが前回と同じ帯は前回の断片を使う。
         */
        void distribute(float extra) {
            int m = out.length;
            if (extra <= 0) {
                for (int i = 0; i < m; i++) if (out[i] == null) out[i] = build(i, input(i, null));
                return;
            }
            float total = 0;
            int count = 0;
            for (TableBand.Out o : natural) {
                for (int r = 0; r < o.natural().length; r++) {
                    if (o.band().collapsedRows[r]) continue;
                    total += o.natural()[r];
                    count++;
                }
            }
            float[][] heights = new float[m][];
            float given = 0;
            int lastBand = -1, lastRow = -1;
            for (int i = 0; i < m; i++) {
                TableBand.Out o = natural[i];
                float[] hs = heights[i] = o.natural().clone();
                for (int r = 0; r < hs.length; r++) {
                    if (o.band().collapsedRows[r]) continue;
                    float add = LayoutUnit.snap(total > 0 ? extra * hs[r] / total : extra / count);
                    hs[r] += add;
                    given += add;
                    lastBand = i;
                    lastRow = r;
                }
            }
            if (lastBand >= 0) heights[lastBand][lastRow] += extra - given;
            for (int i = 0; i < m; i++) {
                TableBand.Input in = input(i, heights[i]);
                FlowChunk p = priorAt[i] >= 0 ? priors.band(priorAt[i]) : null;
                if (p != null && p.reusableFor(w.slices.get(i).source(), in)) {
                    s.cache().chunkHit();
                    out[i] = p;
                } else {
                    out[i] = build(i, in);
                }
            }
        }
    }

    /** 行グループ・直下の行の帯・キャプションの断片を組み、表の断片にする。 */
    private static LayoutFragment assemble(BoxNode node, ConstraintSpace space, BoxGeometry g, Work w, float W, float h, float ml,
                                           float contentW, float rowW, FlowChunk[] bands, List<LayoutFragment> caps,
                                           float captionTop, float gridH, LayoutFragment prior, LayoutSession s) {
        float insetL = w.edges.bL + w.edges.pL, insetT = w.edges.bT + w.edges.pT;
        List<OutOfFlow.Pending> pend = new ArrayList<>();
        int segs = w.parts.segments.size();
        LayoutFragment[] groupFrag = new LayoutFragment[segs];
        float[] groupY = new float[segs];
        List<FlowChunk> direct = new ArrayList<>();
        List<Float> directY = new ArrayList<>();
        float baseline = Float.NaN;
        float y = captionTop + w.vs;
        int si = 0;
        for (int seg = 0; seg < segs; seg++) {
            BoxNode group = w.parts.segments.get(seg).group();
            int first = si;
            float segStart = y;
            while (si < bands.length && w.slices.get(si).segment() == seg) {
                FlowChunk fc = bands[si];
                TableBand.Out o = (TableBand.Out) fc.facts;
                if (Float.isNaN(baseline) && o.visible() > 0) baseline = LayoutUnit.snap(insetT + y + o.baseline());
                if (fc.pending != null) {
                    for (OutOfFlow.Pending p : fc.pending) {
                        OutOfFlow.Pending q = p.shift(insetL + w.hs, insetT + y); // 表の流れの子は行グループか直下の行。道はセル・行・行グループを通る
                        pend.add(group != null ? q.through(group) : q);
                    }
                }
                if (group == null) {
                    direct.add(fc);
                    directY.add(y);
                }
                y += fc.height;
                si++;
            }
            if (group == null) continue;
            int k = si - first;
            if (k == 0) { // 行の無い行グループ
                groupY[seg] = captionTop;
                groupFrag[seg] = groupFragment(group, rowW, 0, null, s);
                continue;
            }
            FlowChunk[] chunks = new FlowChunk[k];
            float[] chunkY = new float[k];
            float end = 0, at = segStart;
            for (int j = 0; j < k; j++) {
                FlowChunk fc = bands[first + j];
                chunks[j] = fc;
                chunkY[j] = at - segStart;
                int last = fc.frags.length - 1;
                if (last >= 0) end = chunkY[j] + fc.y[last] + fc.frags[last].height;
                at += fc.height;
            }
            groupY[seg] = segStart;
            groupFrag[seg] = groupFragment(group, rowW, LayoutUnit.snap(end), new ChunkedFlow(chunks, chunkY, 0, false), s);
        }

        // 表の直下: キャプション → 行グループ（文書順）の塊、続いて直下の行の帯（描画の順もこの順）
        List<LayoutFragment> top = new ArrayList<>();
        List<float[]> pos = new ArrayList<>();
        float topY = 0, bottomY = captionTop + gridH;
        for (LayoutFragment f : caps) {
            BoxGeometry cg = new BoxGeometry(f.box.style, contentW, s);
            boolean bottom = bottomCaption(f.box);
            float cy = (bottom ? bottomY : topY) + cg.mT;
            if (bottom) bottomY += f.height + cg.mT + cg.mB;
            else topY += f.height + cg.mT + cg.mB;
            top.add(f);
            pos.add(new float[]{f.marginLeft, LayoutUnit.snap(cy)});
            if (f.pending != null) for (OutOfFlow.Pending p : f.pending) pend.add(p.lift(insetL + f.marginLeft, insetT + cy, f.box));
        }
        for (BoxNode group : w.parts.groups) {
            int seg = segmentOf(w.parts, group);
            top.add(groupFrag[seg]);
            pos.add(new float[]{w.hs, groupY[seg]});
        }
        int m = top.size();
        float[] xs = new float[m], ys = new float[m];
        for (int i = 0; i < m; i++) {
            xs[i] = pos.get(i)[0];
            ys[i] = pos.get(i)[1];
        }
        int dn = direct.size();
        FlowChunk[] chunks = new FlowChunk[1 + dn];
        float[] chunkY = new float[1 + dn];
        chunks[0] = new FlowChunk(null, null, top.toArray(new LayoutFragment[0]), xs, ys, LayoutUnit.snap(h - w.vdec()), 0, 0, 0, 0, false,
                null, null, 0);
        for (int i = 0; i < dn; i++) {
            chunks[1 + i] = direct.get(i);
            chunkY[1 + i] = directY.get(i);
        }
        ChunkedFlow flow = new ChunkedFlow(chunks, chunkY, 0, false);

        OutOfFlow.Pending[] up = null;
        PlacedFragment[] oof = null;
        if (!pend.isEmpty()) {
            OutOfFlow.Split sp = OutOfFlow.route(pend, node.style); // 位置指定の箱は absolute だけを置き、fixed は上へ渡す
            if (!sp.here().isEmpty()) {
                oof = OutOfFlow.layout(sp.here(), w.edges.bL, w.edges.bT, Math.max(0, W - w.edges.bL - w.edges.bR), Math.max(0, h - w.edges.bT - w.edges.bB),
                        PriorChildren.oof(prior, s), Anchors.of(flow, null, insetL, insetT, node.style.facts.rtl), s);
            }
            up = OutOfFlow.withEscaped(sp.up(), oof); // 置いた箱の中の fixed も上へ渡す
        }
        return new LayoutFragment(node, space, W, h, LayoutUnit.snap(ml), Math.max(0, g.mT), Math.min(0, g.mT), Math.max(0, g.mB),
                Math.min(0, g.mB), insetL, insetT, false, flow, null, up, oof, baseline);
    }

    private static int segmentOf(TableRows parts, BoxNode group) {
        for (int i = 0; i < parts.segments.size(); i++) if (parts.segments.get(i).group() == group) return i;
        throw new IllegalStateException("行グループの区切りが無い");
    }

    private static LayoutFragment groupFragment(BoxNode group, float rowW, float gh, ChunkedFlow flow, LayoutSession s) {
        return new LayoutFragment(group, s.space(rowW, rowW, gh, Float.NaN, ConstraintSpace.FORMATTING_ROOT), rowW, gh, 0, 0, 0, 0, 0, 0, 0,
                false, flow, null, null, null);
    }

    /**
     * 表の断片のキャプションの外側の高さの和（余白を含む）。表の {@code height} は表の格子の箱に掛かり、親が外枠の箱の大きさを決めるとき
     * （column flex の基準の大きさ）はこれを足す。親が決めた高さ（{@link ConstraintSpace#fixedHeight}）はキャプションを含む外枠の高さ。
     */
    static float captionExtent(LayoutFragment table, LayoutSession s) {
        if (table.flow == null || table.box == null || !table.box.kind.tableContainer()) return 0;
        float sum = 0;
        for (LayoutFragment f : table.flow.chunks[0].frags) { // キャプションは最初の塊にだけ並ぶ
            if (f.box == null || f.box.kind != BoxKind.TABLE_CAPTION) continue;
            BoxGeometry g = new BoxGeometry(f.box.style, f.space.edgeBase(), s); // キャプションは表の内容の幅で整形した
            sum += f.height + g.mT + g.mB;
        }
        return sum;
    }

    private static boolean bottomCaption(BoxNode cap) {
        return cap.style.inherited.captionSide == CssKeywords.CaptionSide.BOTTOM;
    }

    /** {@code border-spacing} の横と縦（1 つなら両方）。 */
    private static float[] borderSpacing(Style st, LayoutSession s) {
        BorderSpacing v = st.inherited.borderSpacing;
        if (v == null) return new float[]{0, 0};
        float fs = st.inherited.fontSize, rfs = st.inherited.rootFontSizePx;
        float h = v.horizontalPx(s.viewportW(), s.viewportH(), fs, rfs), vert = v.verticalPx(s.viewportW(), s.viewportH(), fs, rfs);
        return new float[]{Math.max(0, LayoutUnit.snap(h)), Math.max(0, LayoutUnit.snap(vert))};
    }

    /** 内在サイズ: 列の最小幅の和・最大幅の和（割合の列を収める幅）に列の間隔と縁を足す。キャプションの最小幅を下回らない。 */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Work w = new Work(node, Float.NaN, TablePriors.of(null), s);
        int n = w.columnCount;
        float[] min = new float[n], max = new float[n], percent = TableColumns.percents(w.parts.columns, w.bands, n, s);
        TableColumns.contributions(w.parts.columns, w.bands, w.collapsedColumns, w.hs, min, max, new boolean[n], s);
        float extra = w.spacingW() + w.hdec();
        float lo = TableColumns.sum(min) + extra;
        float hi = Math.max(TableColumns.sum(max), TableColumns.percentRequiredWidth(percent, max)) + extra;
        for (BoxNode cap : w.parts.captions) {
            lo = Math.max(lo, BoxSizing.outerContribution(cap, MinMaxContext.NONE, s).min + w.hdec());
        }
        return new MinMaxSizes(LayoutUnit.snap(lo), LayoutUnit.snap(Math.max(lo, hi)));
    }
}
