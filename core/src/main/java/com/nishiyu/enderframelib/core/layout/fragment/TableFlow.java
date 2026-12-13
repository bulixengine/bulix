package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.BorderSpacing;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/**
 * 表の整形（Engine v3 M2b-4。CSS 2.2 §17）。旧 {@code TableLayoutEngine} の計算（格子 {@link TableStructure}・列幅 {@link TableColumns}・
 * 枠線の重ね {@link TableBorders}・行の高さ・縦揃え・キャプション）を移植し、セルを測るつなぎ目だけを {@link LayoutCache}（{@code minMax}・
 * {@code layout}）へ差し替えた（計画書 §3.4.2-2）。
 *
 * <p>旧経路は表が決めた列幅・行の高さ・枠線の分担・縦揃えのずれを行とセルの箱へ書き込んだ（{@code overrideWidth}・{@code collapsedBorders}・
 * {@code contentOffsetY}）。ここでは結果を断片で返し、親が決めた値はトップダウンの引数で渡す: セルは列幅を {@link ConstraintSpace#fixedWidth}、
 * 重ねた枠線を {@link ConstraintSpace#borders} で受け取って中身の高さで整形され、行の高さと縦揃えは表が作る新しい断片（行の高さ・内容の
 * 原点のずれ {@code insetTop}）に表す（中身の断片は同じ参照のまま。元の断片は {@link FlowChunk#slots} に残り、次のフレームで当たる）。</p>
 *
 * <p>行グループと行は自分では整形されず、表が大きさと子の位置を決めた断片になる。表の高さの指定は行の部分の下限で、キャプションは
 * その外に足す（CSS 2.2 §17.4。旧経路と同じく余りの高さは行へ配らない）。表の幅は列の最小幅の和より狭くならない（§17.5.2）。</p>
 */
final class TableFlow implements FormattingEngine {
    static final TableFlow INSTANCE = new TableFlow();

    private TableFlow() { }

    /** 1 回の整形の作業域: 格子・枠線・間隔・縁。 */
    private static final class Work {
        final TableStructure t;
        final boolean collapse;
        final float hs, vs;
        /**
         * 表の外枠の縁（枠線を重ねる表は表が重ねて決めた枠線の半分を持ち、padding を持たない。CSS 2.2 §17.6.2）。幅・高さは他の箱と同じ式
         * （{@link BoxGeometry#specifiedWidth}・{@link BoxGeometry#clampWidth} ほか。M8-1）をこの縁で解く。
         */
        final BoxGeometry edges;
        /** 行ごとのベースラインより上の最大（ベースラインに揃えたセル。{@link #rowHeights} が置く）。 */
        float[] above;

        Work(BoxNode node, float cbw, LayoutSession s) {
            Style st = node.style;
            t = TableStructure.of(node);
            collapse = st.inherited.borderCollapse == CssKeywords.BorderCollapse.COLLAPSE;
            TableBorders.Edges e = collapse ? TableBorders.collapse(node, t, s.writingMode(), s) : null;
            float[] spacing = collapse ? new float[2] : borderSpacing(st, s);
            hs = spacing[0];
            vs = spacing[1];
            edges = new BoxGeometry(st, cbw, e, collapse, s); // 枠線を重ねる表は padding を持たない（CSS 2.2 §17.6.2）
        }

        float hdec() { return edges.hdec(); }

        float vdec() { return edges.vdec(); }

        float spacingW() { return t.columnCount > 0 ? hs * (t.columnCount + 1) : 0; }
    }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        BoxGeometry g = new BoxGeometry(st, space.edgeBase(), s);
        Work w = new Work(node, space.edgeBase(), s);
        TableStructure t = w.t;
        int n = t.columnCount;
        float spacingW = w.spacingW(), hdec = w.hdec();
        cellContributions(w, s);
        float[] min = new float[n], max = new float[n], percent = TableColumns.percents(t, n, s);
        boolean[] specified = new boolean[n];
        TableColumns.contributions(t, w.hs, min, max, specified, s);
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
        float target = Math.max(0, W - hdec - spacingW);
        float[] widths = fixedLayout ? TableColumns.fixed(t, target, w.hs, c -> cellSpecifiedOuter(c, s), s)
                : TableColumns.distributePercent(min, max, specified, percent, definite ? Math.max(TableColumns.sum(min), target) : target);
        for (int c = 0; c < n; c++) if (t.collapsedColumns[c]) widths[c] = 0;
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

        // セルを列幅で整形する（高さは中身から）
        TablePriors pr = TablePriors.of(prior);
        LayoutCache cache = s.cache();
        float pct = space.percentHeightBase;
        for (TableStructure.Cell c : t.cells) {
            float cw = cellWidth(colX, c, w.hs, n);
            ConstraintSpace sp = s.childSpace(c.box, cw, cw, Float.NaN, pct, CELL_FLAGS).withBorders(c.borders);
            c.slots = pr.slots(c.box);
            c.natural = c.content = cache.layout(c.box, sp, c.slots, s);
            BoxGeometry cg = new BoxGeometry(c.box.style, sp.edgeBase(), sp, s);
            c.specified = BoxSizing.blockSize(c.box, sp, cg, cw, false, s).fixed();
            c.measured = Float.isNaN(c.specified) ? c.natural.height : Math.max(c.natural.height, c.specified);
        }
        List<LayoutFragment> caps = new ArrayList<>();
        float captionTop = 0, captionBottom = 0;
        for (BoxNode cap : t.captions) {
            LayoutFragment f = cache.layout(cap, s.space(contentW, Float.NaN, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT),
                    pr.single(cap), s);
            caps.add(f);
            BoxGeometry cg = new BoxGeometry(cap.style, contentW, s);
            float outer = f.height + cg.mT + cg.mB;
            if (bottomCaption(cap)) captionBottom += outer;
            else captionTop += outer;
        }

        float[] heights = rowHeights(w, pct, s);
        int rows = t.rows.size();
        int visible = 0;
        for (int r = 0; r < rows; r++) if (!t.collapsedRows[r]) visible++; // 潰れた行は高さも前後の border-spacing も持たない
        float gridH = visible > 0 ? TableColumns.sum(heights) + w.vs * (visible + 1) : 0;
        float h = captionTop + gridH + captionBottom + w.vdec();
        // 確定した高さ・指定の高さ・幅を aspect-ratio で移した高さ（共通のサイジング核。M8-5 ④。表の箱に比が効く: CSS Sizing 4 §5.1）。
        // CONTENT_BLOCK_SIZE（column flex の内容基準の大きさ・自動の最小サイズ）は自分の height を掛けずに内容で測る
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, w.edges, W, true, s);
        float specH = bs.auto() ? bs.ratio() : bs.fixed();
        // 表の高さの指定は行の部分（表の格子の箱）の下限で、キャプションはその外に足す。内容より低くはならない（CSS 2.2 §17.4・§17.5.3）
        if (!Float.isNaN(specH)) h = Math.max(h, specH + (Float.isNaN(space.fixedHeight) ? captionTop + captionBottom : 0));
        if (!space.contentBlockSize()) h = Math.max(h, w.edges.clampHeight(st, 0, space.percentHeightBase, s)); // min-height だけが効く
        h = LayoutUnit.snap(h);
        float extra = h - w.vdec() - captionTop - captionBottom - gridH;
        if (extra > 0 && visible > 0) { // 余った高さは行へ高さの比で配る（全て 0 なら等分。CSS Tables 3 §3.10.3）
            distributeExtraHeight(heights, t.collapsedRows, extra);
            gridH += extra;
        }
        float[] rowY = new float[rows];
        float y = captionTop + w.vs;
        for (int r = 0; r < rows; r++) {
            rowY[r] = LayoutUnit.snap(y);
            if (!t.collapsedRows[r]) y += heights[r] + w.vs;
        }
        relayoutCells(w, colX, heights, !Float.isNaN(specH) || !Float.isNaN(space.fixedHeight), pct, s);

        return assemble(node, space, g, w, W, h, ml, contentW, colX, heights, rowY, caps, captionTop, gridH, prior, s);
    }

    /** 行グループ・行・セル・キャプションの断片を組み、表の断片にする。 */
    private static LayoutFragment assemble(BoxNode node, ConstraintSpace space, BoxGeometry g, Work w, float W, float h, float ml,
                                           float contentW, float[] colX, float[] heights, float[] rowY, List<LayoutFragment> caps,
                                           float captionTop, float gridH, LayoutFragment prior, LayoutSession s) {
        TableStructure t = w.t;
        int rows = t.rows.size();
        float insetL = w.edges.bL + w.edges.pL, insetT = w.edges.bT + w.edges.pT;
        float rowW = Math.max(0, contentW - 2 * w.hs);
        // direction: rtl の表は列を行の右から並べる（M8-2。CSS 2.2 §17.5。列の番号は文書の順のまま、置く位置だけを鏡に写す）
        boolean rtl = node.style.facts.rtl;
        int n = colX.length - 1;
        List<OutOfFlow.Pending> pend = new ArrayList<>();
        // 行ごとのセル（縦揃えのずれを内容の原点に表した断片）
        List<List<TableStructure.Cell>> byRow = new ArrayList<>(rows);
        for (int r = 0; r < rows; r++) byRow.add(new ArrayList<>());
        for (TableStructure.Cell c : t.cells) byRow.get(c.row).add(c);
        LayoutFragment[] rowFrags = new LayoutFragment[rows];
        float baseline = Float.NaN;
        for (int r = 0; r < rows; r++) {
            List<TableStructure.Cell> cs = byRow.get(r);
            int k = cs.size();
            LayoutFragment[] frags = new LayoutFragment[k];
            float[] xs = new float[k], ys = new float[k];
            LayoutFragment[][] slots = null;
            for (int i = 0; i < k; i++) {
                TableStructure.Cell c = cs.get(i);
                float ch = cellHeight(c, heights, w.vs);
                float off = LayoutUnit.snap(alignOffset(c, ch, w, r, s));
                frags[i] = stretched(c.content, ch, off);
                float[] rel = OutOfFlow.relativeOffset(frags[i], s);
                float cx = colX[c.col] - w.hs;
                if (rtl) cx = rowW - cx - cellWidth(colX, c, w.hs, n);
                xs[i] = cx + (rel != null ? rel[0] : 0);
                ys[i] = rel != null ? rel[1] : 0;
                LayoutFragment[] used = cellSlots(c, frags[i]);
                if (used != null) {
                    if (slots == null) slots = new LayoutFragment[k][];
                    slots[i] = used;
                }
                if (frags[i].pending != null) {
                    float ox = insetL + w.hs + xs[i], oy = insetT + rowY[r] + ys[i];
                    BoxNode group = t.rowGroupOf.get(r); // 表の流れの子は行グループか直下の行。道はセル・行・行グループを通る
                    for (OutOfFlow.Pending p : frags[i].pending) {
                        OutOfFlow.Pending q = p.lift(ox, oy, frags[i].box).through(t.rows.get(r));
                        pend.add(group != null ? q.through(group) : q);
                    }
                }
            }
            if (r == firstVisibleRow(t)) baseline = LayoutUnit.snap(insetT + rowY[r] + rowBaseline(cs, frags, w, heights[r], r));
            FlowChunk fc = new FlowChunk(null, null, frags, xs, ys, heights[r], 0, 0, 0, 0, false, slots, null, 0);
            rowFrags[r] = new LayoutFragment(t.rows.get(r), s.space(rowW, rowW, heights[r], Float.NaN, ConstraintSpace.FORMATTING_ROOT),
                    rowW, heights[r], 0, 0, 0, 0, 0, 0, 0, false, single(fc), null, null, null);
        }

        // 表の直下: キャプション → 行グループ（文書順）→ 直下の行（旧経路の並び。描画の順もこの順）
        List<LayoutFragment> top = new ArrayList<>();
        List<float[]> pos = new ArrayList<>();
        float topY = 0, bottomY = captionTop + gridH;
        for (int i = 0; i < caps.size(); i++) {
            LayoutFragment f = caps.get(i);
            BoxGeometry cg = new BoxGeometry(f.box.style, contentW, s);
            boolean bottom = bottomCaption(f.box);
            float cy = (bottom ? bottomY : topY) + cg.mT;
            if (bottom) bottomY += f.height + cg.mT + cg.mB;
            else topY += f.height + cg.mT + cg.mB;
            top.add(f);
            pos.add(new float[]{f.marginLeft, LayoutUnit.snap(cy)});
            if (f.pending != null) for (OutOfFlow.Pending p : f.pending) pend.add(p.lift(insetL + f.marginLeft, insetT + cy, f.box));
        }
        for (BoxNode group : t.groups) {
            int first = t.rowGroupOf.indexOf(group), last = t.rowGroupOf.lastIndexOf(group);
            List<LayoutFragment> members = new ArrayList<>();
            List<Float> ry = new ArrayList<>();
            float gy = captionTop, gh = 0;
            if (first >= 0) {
                gy = rowY[first];
                gh = LayoutUnit.snap(rowY[last] + heights[last] - rowY[first]);
                for (int r = first; r <= last; r++) {
                    members.add(rowFrags[r]);
                    ry.add(rowY[r] - rowY[first]);
                }
            }
            LayoutFragment[] fs = members.toArray(new LayoutFragment[0]);
            float[] xs = new float[fs.length], ys = new float[fs.length];
            for (int i = 0; i < fs.length; i++) ys[i] = ry.get(i);
            FlowChunk fc = new FlowChunk(null, null, fs, xs, ys, gh, 0, 0, 0, 0, false, null, null, 0);
            top.add(new LayoutFragment(group, s.space(rowW, rowW, gh, Float.NaN, ConstraintSpace.FORMATTING_ROOT), rowW, gh, 0, 0, 0, 0, 0,
                    0, 0, false, single(fc), null, null, null));
            pos.add(new float[]{w.hs, gy});
        }
        for (int r = 0; r < rows; r++) {
            if (t.rowGroupOf.get(r) != null) continue;
            top.add(rowFrags[r]);
            pos.add(new float[]{w.hs, rowY[r]});
        }
        int m = top.size();
        float[] xs = new float[m], ys = new float[m];
        for (int i = 0; i < m; i++) {
            xs[i] = pos.get(i)[0];
            ys[i] = pos.get(i)[1];
        }
        FlowChunk fc = new FlowChunk(null, null, top.toArray(new LayoutFragment[0]), xs, ys, LayoutUnit.snap(h - w.vdec()), 0, 0, 0, 0, false,
                null, null, 0);

        OutOfFlow.Pending[] up = null;
        PlacedFragment[] oof = null;
        if (!pend.isEmpty()) {
            OutOfFlow.Split sp = OutOfFlow.route(pend, node.style); // 位置指定の箱は absolute だけを置き、fixed は上へ渡す
            if (!sp.here().isEmpty()) {
                oof = OutOfFlow.layout(sp.here(), w.edges.bL, w.edges.bT, Math.max(0, W - w.edges.bL - w.edges.bR), Math.max(0, h - w.edges.bT - w.edges.bB),
                        PriorChildren.oof(prior, s),
                        Anchors.of(single(fc), null, insetL, insetT, node.style.facts.rtl), s);
            }
            up = OutOfFlow.withEscaped(sp.up(), oof); // 置いた箱の中の fixed も上へ渡す
        }
        return new LayoutFragment(node, space, W, h, LayoutUnit.snap(ml), Math.max(0, g.mT), Math.min(0, g.mT), Math.max(0, g.mB),
                Math.min(0, g.mB), insetL, insetT, false, single(fc), null, up, oof, baseline);
    }

    /**
     * 表の断片のキャプションの外側の高さの和（余白を含む）。表の {@code height} は表の格子の箱に掛かり、親が外枠の箱の大きさを決めるとき
     * （column flex の基準の大きさ）はこれを足す。親が決めた高さ（{@link ConstraintSpace#fixedHeight}）はキャプションを含む外枠の高さ。
     */
    static float captionExtent(LayoutFragment table, LayoutSession s) {
        if (table.flow == null || table.box == null || !table.box.kind.tableContainer()) return 0;
        float sum = 0;
        for (FlowChunk c : table.flow.chunks) {
            for (LayoutFragment f : c.frags) {
                if (f.box == null || f.box.kind != com.nishiyu.enderframelib.core.box.BoxKind.TABLE_CAPTION) continue;
                BoxGeometry g = new BoxGeometry(f.box.style, f.space.edgeBase(), s); // キャプションは表の内容の幅で整形した
                sum += f.height + g.mT + g.mB;
            }
        }
        return sum;
    }

    private static ChunkedFlow single(FlowChunk fc) {
        return new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0}, 0, false);
    }

    private static int firstVisibleRow(TableStructure t) {
        for (int r = 0; r < t.rows.size(); r++) if (!t.collapsedRows[r]) return r;
        return -1;
    }

    /**
     * セルの寄与（border-box。内在サイズの 1 層メモから）。枠線を重ねる表では、内容の内在サイズに含まれるスタイルの枠線を使う枠線へ
     * 差し替える。幅の指定（px）があれば最小・最大はそれを下回らない。
     */
    private static void cellContributions(Work w, LayoutSession s) {
        for (TableStructure.Cell c : w.t.cells) {
            Style cs = c.box.style;
            BoxGeometry g = new BoxGeometry(cs, Float.NaN, s);
            MinMaxSizes mm = s.cache().minMax(c.box, MinMaxContext.NONE, s);
            float delta = c.borders == null ? 0 : c.borders.left() + c.borders.right() - g.bL - g.bR;
            float min = mm.min + delta, max = mm.max + delta;
            float spec = cellSpecifiedOuter(c, s);
            if (!Float.isNaN(spec)) {
                min = Math.max(min, spec);
                max = spec;
            }
            c.minW = min;
            c.maxW = Math.max(min, max);
        }
    }

    /** セルの px の {@code width} を border-box にした値（使う枠線で。無ければ NaN）。 */
    private static float cellSpecifiedOuter(TableStructure.Cell c, LayoutSession s) {
        Style cs = c.box.style;
        float spec = TableColumns.fixedWidth(cs, s);
        if (Float.isNaN(spec)) return Float.NaN;
        BoxGeometry g = new BoxGeometry(cs, Float.NaN, s);
        float bl = c.borders != null ? c.borders.left() : g.bL, br = c.borders != null ? c.borders.right() : g.bR;
        float dec = g.pL + g.pR + bl + br;
        return cs.box.boxSizing == CssKeywords.BoxSizing.BORDER_BOX ? Math.max(spec, dec) : spec + dec;
    }

    private static float cellWidth(float[] colX, TableStructure.Cell c, float hs, int n) {
        int end = Math.min(n, c.col + c.colSpan);
        return Math.max(0, colX[end] - hs - colX[c.col]);
    }

    /** 行の高さ: 行の {@code height}・1 行のセルの高さ・ベースライン揃えの上下、複数行のセルが入らなければ最後の行を高くする。 */
    private static float[] rowHeights(Work w, float pct, LayoutSession s) {
        TableStructure t = w.t;
        int rows = t.rows.size();
        float[] heights = new float[rows], above = new float[rows], below = new float[rows];
        for (int r = 0; r < rows; r++) {
            Style rs = t.rows.get(r).style;
            if (!t.collapsedRows[r] && BoxGeometry.definite(rs, LogicalBox.height(rs, s.writingMode()), pct)) heights[r] = BoxGeometry.len(rs, LogicalBox.height(rs, s.writingMode()), pct, s);
        }
        for (TableStructure.Cell c : t.cells) {
            if (c.rowSpan != 1 || t.collapsedRows[c.row]) continue;
            heights[c.row] = Math.max(heights[c.row], c.measured);
            if (baselineAligned(c)) {
                c.baseline = cellBaseline(c, c.natural, s);
                above[c.row] = Math.max(above[c.row], c.baseline);
                below[c.row] = Math.max(below[c.row], c.measured - c.baseline);
                heights[c.row] = Math.max(heights[c.row], above[c.row] + below[c.row]);
            }
        }
        for (TableStructure.Cell c : t.cells) {
            if (c.rowSpan == 1 || t.collapsedRows[c.row]) continue;
            float have = w.vs * (c.rowSpan - 1);
            for (int r = c.row; r < c.row + c.rowSpan; r++) have += heights[r];
            if (c.measured > have) heights[c.row + c.rowSpan - 1] += c.measured - have;
        }
        for (int r = 0; r < rows; r++) heights[r] = LayoutUnit.snap(heights[r]);
        w.above = above;
        return heights;
    }

    private static void distributeExtraHeight(float[] heights, boolean[] collapsed, float extra) {
        float total = 0;
        int count = 0;
        for (int r = 0; r < heights.length; r++) {
            if (collapsed[r]) continue;
            total += heights[r];
            count++;
        }
        float given = 0;
        int last = -1;
        for (int r = 0; r < heights.length; r++) {
            if (collapsed[r]) continue;
            float add = LayoutUnit.snap(total > 0 ? extra * heights[r] / total : extra / count);
            heights[r] += add;
            given += add;
            last = r;
        }
        if (last >= 0) heights[last] += extra - given; // 丸めの残りは最後の行へ
    }

    private static final int ALIGN_BASELINE = 0, ALIGN_TOP = 1, ALIGN_MIDDLE = 2, ALIGN_BOTTOM = 3;

    /** セルの {@code vertical-align}（top / middle / bottom、それ以外は baseline）。 */
    private static int align(TableStructure.Cell c) {
        long va = c.box.style.box.verticalAlign;
        if (CssLength.isKeyword(va, CssLength.KW_TOP)) return ALIGN_TOP;
        if (CssLength.isKeyword(va, CssLength.KW_MIDDLE)) return ALIGN_MIDDLE;
        if (CssLength.isKeyword(va, CssLength.KW_BOTTOM)) return ALIGN_BOTTOM;
        return ALIGN_BASELINE;
    }

    /**
     * 中身のずれ（行の高さに伸ばしたセルの中で、{@code vertical-align} で中身を下げる量）。中身の高さ（{@link TableStructure.Cell#content}）で
     * 揃える（指定の高さは含めない）。ベースラインに揃えたセルは整形し直した中身のベースラインを行のベースラインへ。
     */
    private static float alignOffset(TableStructure.Cell c, float h, Work w, int r, LayoutSession s) {
        float free = h - c.content.height;
        return switch (align(c)) {
            case ALIGN_MIDDLE -> free / 2;
            case ALIGN_BOTTOM -> free;
            case ALIGN_BASELINE -> c.rowSpan == 1 && w.above != null && baselineAligned(c)
                    ? w.above[r] - (c.content == c.natural ? c.baseline : cellBaseline(c, c.content, s)) : 0;
            default -> 0;
        };
    }

    /**
     * 行のベースラインに加わるセルか: {@code vertical-align: baseline}（既定）で、空でない（流れの中身を持つ）セル。空のセルは上に揃える
     * （CSS Tables 3 の行のベースライン。WPT css-tables/baseline-empty-cell-001。以前は空のセルの内容ボックスの下端をベースラインにして行を高くした）。
     */
    private static boolean baselineAligned(TableStructure.Cell c) {
        return align(c) == ALIGN_BASELINE && !c.natural.hasNoContent();
    }

    /** セルの行に置く高さ（またがる行の高さと間の間隔の和）。 */
    private static float cellHeight(TableStructure.Cell c, float[] heights, float vs) {
        float ch = vs * (c.rowSpan - 1);
        for (int rr = c.row; rr < c.row + c.rowSpan; rr++) ch += heights[rr];
        return LayoutUnit.snap(ch);
    }

    /**
     * 行の高さが決まった後、高さを決められた表・行の中のセルを、行で決まった高さを中身の % の基準にして整形し直す（CSS Tables 3 の行の整形）。
     * 基準が測ったときと同じなら測った断片を使う。表・行に確定した高さが無ければ、中身の % は測ったときの基準（セルの指定の高さ、無ければ
     * auto）のまま（隣のセルで伸びても、置換要素の % を伸びた高さで解き直さない。WPT css-tables/percent-height-replaced-in-percent-cell-003）。
     * 流れの外の子孫を自分で置いたセルは、伸びた箱で置き直す。直交フローの根のセルは測ったまま。以前は測った断片を伸ばすだけで、行・表の
     * 高さで伸びたセルの中身の {@code height: %} が 0 で解け、流れの外の子孫は中身の高さの箱で置かれていた。
     */
    private static void relayoutCells(Work w, float[] colX, float[] heights, boolean tableDefinite, float pct, LayoutSession s) {
        TableStructure t = w.t;
        int n = colX.length - 1;
        for (TableStructure.Cell c : t.cells) {
            if (t.collapsedRows[c.row] || OrthogonalFlow.readsAvailableBlockSize(c.box, s.writingMode())) continue;
            boolean definite = tableDefinite;
            for (int r = c.row; !definite && r < c.row + c.rowSpan; r++) {
                Style rs = t.rows.get(r).style;
                definite = BoxGeometry.definite(rs, LogicalBox.height(rs, s.writingMode()), pct);
            }
            float ch = cellHeight(c, heights, w.vs);
            if (!(definite && ch != c.specified) && (c.natural.oof == null || ch == c.measured)) continue;
            float cw = cellWidth(colX, c, w.hs, n);
            ConstraintSpace sp = s.childSpace(c.box, cw, cw, ch, pct, CELL_FLAGS).withBorders(c.borders);
            c.content = s.cache().layout(c.box, sp, c.slots, s);
        }
    }

    /** セルを整形する制約の印（独立した整形コンテキスト・中身の高さで返す）。 */
    private static final int CELL_FLAGS = ConstraintSpace.FORMATTING_ROOT | ConstraintSpace.CELL_CONTENT;

    /**
     * セルのベースライン（border-box の上端から）。組を持たなければ内容ボックスから合成する: 下端（CSS 2.2 §17.5.3。測った断片は指定の高さを
     * 含めた {@link TableStructure.Cell#measured} の箱）、主なベースラインが中央なら真ん中（CSS Box Alignment 3 §9.1。{@link Baselines}）。
     */
    private static float cellBaseline(TableStructure.Cell c, LayoutFragment f, LayoutSession s) {
        boolean central = Baselines.central(c.box.style, s.writingMode());
        float b = Baselines.of(f, true, central);
        if (!Float.isNaN(b)) return b;
        BoxGeometry g = new BoxGeometry(c.box.style, f.space.edgeBase(), f.space, s);
        return Baselines.synthesize(g.bT + g.pT, (f == c.natural ? c.measured : f.height) - g.pB - g.bB, central);
    }

    /** 行のベースライン（行の上端から）: ベースラインに揃えたセルがあればそれ、無ければ最も下のセルの内容ボックスの下端。 */
    private static float rowBaseline(List<TableStructure.Cell> cs, LayoutFragment[] frags, Work w, float rowH, int r) {
        if (w.above != null && w.above[r] > 0) return w.above[r];
        float b = Float.NaN;
        for (int i = 0; i < cs.size(); i++) {
            float cb = frags[i].firstBaseline;
            if (!Float.isNaN(cb)) b = Float.isNaN(b) ? cb : Math.max(b, cb);
        }
        return Float.isNaN(b) ? rowH : b;
    }

    /**
     * 行の高さ {@code h} に伸ばし、中身を {@code off} だけ下げたセルの断片（中身・行・子の断片は同じ参照。中身の原点 {@code insetTop}
     * だけが変わる）。制約は整形したときのまま手を加えた印（{@link ConstraintSpace#ADJUSTED}）を付け、中身の高さで整形した元の断片と
     * キャッシュの上で取り違えない（M8-5 ②。以前は伸ばした高さを {@code fixedHeight} に載せて鍵を分けていた）。
     */
    private static LayoutFragment stretched(LayoutFragment f, float h, float off) {
        if (h == f.height && off == 0) return f;
        ConstraintSpace fixed = f.space.asAdjusted();
        OutOfFlow.Pending[] pending = f.pending;
        if (pending != null && off != 0) {
            pending = new OutOfFlow.Pending[f.pending.length];
            for (int i = 0; i < pending.length; i++) pending[i] = f.pending[i].shift(0, off);
        }
        return new LayoutFragment(f.box, fixed, f.width, h, f.marginLeft, f.topPos, f.topNeg, f.bottomPos, f.bottomNeg, f.insetLeft,
                f.insetTop + off, false, f.flow, f.lines, pending, f.oof, f.firstBaseline + off, f.lastBaseline + off, f.baselineKinds,
                f.floatsOut, f.columns);
    }

    /** セルの断片の候補として次のフレームへ残すもの（中身の高さで整形した元の断片と、その他に使った断片）。 */
    private static LayoutFragment[] cellSlots(TableStructure.Cell c, LayoutFragment placed) {
        LayoutFragment[] used = c.slots.used(c.natural);
        if (placed == c.natural) return used;
        int k = used == null ? 0 : used.length;
        LayoutFragment[] out = new LayoutFragment[k + 1];
        out[0] = c.natural;
        if (used != null) System.arraycopy(used, 0, out, 1, k);
        return out;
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
        Work w = new Work(node, Float.NaN, s);
        int n = w.t.columnCount;
        cellContributions(w, s);
        float[] min = new float[n], max = new float[n], percent = TableColumns.percents(w.t, n, s);
        TableColumns.contributions(w.t, w.hs, min, max, new boolean[n], s);
        float extra = w.spacingW() + w.hdec();
        float lo = TableColumns.sum(min) + extra;
        float hi = Math.max(TableColumns.sum(max), TableColumns.percentRequiredWidth(percent, max)) + extra;
        for (BoxNode cap : w.t.captions) {
            lo = Math.max(lo, BoxSizing.outerContribution(cap, MinMaxContext.NONE, s).min + w.hdec());
        }
        return new MinMaxSizes(LayoutUnit.snap(lo), LayoutUnit.snap(Math.max(lo, hi)));
    }
}
