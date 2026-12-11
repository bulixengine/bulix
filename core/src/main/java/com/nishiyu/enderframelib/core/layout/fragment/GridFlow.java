package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.FlexGridStyle;
import com.nishiyu.enderframelib.core.css.GridAreas;
import com.nishiyu.enderframelib.core.css.GridTrackList;
import com.nishiyu.enderframelib.core.css.GridLines;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords.Alignment;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/**
 * グリッドレイアウト（Engine v3 M2b-3。CSS Grid 1）。旧 {@code GridLayoutEngine} の計算（配置 {@link GridPlacement}・トラックの寸法
 * {@link GridTracks}）を移植し、子を測るつなぎ目だけを {@link LayoutCache}（{@code minMax}・{@code layout}）へ差し替えた
 * （計画書 §3.4.2-2）。結果は断片で返し、箱へ書き込まない。
 *
 * <ol>
 *   <li>トラックの定義を読み、項目を置く（自動配置・空の {@code auto-fit} を潰す）</li>
 *   <li>列の寸法（内容依存のトラックは項目の内在サイズの寄与から）→ 項目を列の領域の幅で測る</li>
 *   <li>行の寸法（項目の高さの寄与から）→ 高さが決まったら行を確定し直す</li>
 *   <li>{@code *-content} でトラックを寄せ、項目を領域の中で揃える（stretch は確定した大きさで測り直す・auto 余白・{@code *-self}）</li>
 * </ol>
 *
 * <p>サブグリッドは {@link GridSubgrid}（G2）。範囲外: ベースライン揃え・縦書き・明示的なグリッドより前の暗黙のトラック（旧経路と同じ）。</p>
 */
final class GridFlow implements FormattingEngine {
    static final GridFlow INSTANCE = new GridFlow();

    private GridFlow() { }

    /** 1 回の整形の作業域: 項目・トラックの定義・寸法。 */
    static final class Grid {
        final List<GridItem> items;
        final GridTracks.Template cols, rows;
        final List<GridTracks.Def> colDefs;
        /** 行の定義（高さが不定の間は % を auto として、高さが決まった後に解き直す。{@link #resolveRowPercents}）。 */
        List<GridTracks.Def> rowDefs;
        final float colGap, rowGap;
        /** 親と共有する軸（サブグリッドとして測られているとき。無ければ null）。 */
        GridSubgrid.Tracks sub;
        /** グリッドの容器のスタイル（項目の揃えの既定）。 */
        Style style;
        /** 明示的なグリッドの前に足した暗黙の列・行の数（線の番号はこの分ずれる）。 */
        int leadC, leadR;
        /** 決まったトラックの寸法（サブグリッドの項目へ渡す。決まる前は null）。 */
        float[] colSizes, rowSizes;

        Grid(List<GridItem> items, GridTracks.Template cols, GridTracks.Template rows, List<GridTracks.Def> colDefs,
             List<GridTracks.Def> rowDefs, float colGap, float rowGap) {
            this.items = items;
            this.cols = cols;
            this.rows = rows;
            this.colDefs = colDefs;
            this.rowDefs = rowDefs;
            this.colGap = colGap;
            this.rowGap = rowGap;
        }
    }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        BoxGeometry g = new BoxGeometry(st, space.edgeBase(), s);
        BoxSizing.Inline in = BoxSizing.inFlowWidth(node, space, g, s); // 幅と auto の余白（共通のサイジング核。M8-1）
        float w = in.width(), ml = in.marginLeft();
        float cw = Math.max(0, w - g.hdec());
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, g, w, true, s); // aspect-ratio の高さは内容の高さの下限
        float fixedH = bs.fixed();
        BoxNode legend = FieldsetLegend.of(node);
        FieldsetLegend.Placed lp = legend == null ? null : FieldsetLegend.place(legend, g, cw, prior, s);
        float spill = lp == null ? 0 : lp.spill();
        float ch = Float.isNaN(fixedH) ? Float.NaN : Math.max(0, fixedH - g.vdec() - spill);

        List<BoxNode> outOfFlow = new ArrayList<>();
        GridSubgrid.Tracks sub = space.subgrid();
        Grid grid = build(node, cw, ch, space.percentHeightBase, prior, outOfFlow, s, sub);
        FlexGridStyle fg = st.flexGrid;
        LayoutCache cache = s.cache();
        boolean subCols = sub != null && sub.cols() != null && sub.cols().sizes() != null;
        boolean subRows = sub != null && sub.rows() != null && sub.rows().sizes() != null;
        float[] colSizes = subCols ? GridSubgrid.sizes(sub.cols(), grid.colGap)
                : GridTrackSizing.size(grid.colDefs, contributions(grid, true, MinMaxContext.of(ch), s), true, cw, grid.colGap,
                fg.justifyContent, false);
        grid.colSizes = colSizes;
        // 共有する列の線は端の余白・枠線・padding の分だけ外へはみ出す（項目の領域は内容ボックスで切る）
        float[] subColOff = subCols ? GridSubgrid.offsets(colSizes, grid.colGap, g.mL + g.bL + g.pL) : null;
        // 列の領域の幅で測る（高さは内容から）。% の高さの基準は領域の高さで、行を決める間は不定＝auto（§6.5）。使えるブロックの寸法
        // （直交する項目の行の長さ）はグリッドの高さが確定していればそれで見積もる（§12.1 の見積もり。決まった行で align が測り直す）
        for (GridItem it : grid.items) {
            float areaW = subCols ? GridSubgrid.area(subColOff, colSizes, it.colStart, it.colSpan, cw)[1]
                    : span(colSizes, it.colStart, it.colSpan, grid.colGap);
            it.frag = cache.layout(it.box, itemSpace(it, st, areaW, Float.NaN, Float.NaN, ch, grid, s), it.slots, s);
        }
        float[] rowSizes = sizeRows(grid, fg, ch, s);
        float contentH = GridTracks.sum(rowSizes) + grid.rowGap * Math.max(0, rowSizes.length - 1);
        if (subRows) contentH = Math.max(0, contentH - (g.mT + g.bT + g.pT) - (g.mB + g.bB + g.pB)); // 端の線は外へはみ出す
        float h = BoxSizing.finishHeight(node, space, g, bs, contentH + g.vdec() + spill, s);
        float innerH = Math.max(0, h - g.vdec() - spill);
        if (Float.isNaN(ch)) { // 高さが決まった: 使えるブロックの寸法を読む項目をその高さで測り直し、行を確定し直す
            for (GridItem it : grid.items) {
                if (!OrthogonalFlow.readsAvailableBlockSize(it.box, s.writingMode())) continue;
                float areaW = subCols ? GridSubgrid.area(subColOff, colSizes, it.colStart, it.colSpan, cw)[1]
                        : span(colSizes, it.colStart, it.colSpan, grid.colGap);
                it.frag = cache.layout(it.box, itemSpace(it, st, areaW, Float.NaN, Float.NaN, innerH, grid, s), it.slots, s);
            }
            if (!subRows) resolveRowPercents(grid, st, innerH, s);
            rowSizes = sizeRows(grid, fg, innerH, s);
        }
        grid.rowSizes = rowSizes;
        float[] colOff = subCols ? subColOff : GridTracks.offsets(colSizes, grid.colGap, cw, fg.justifyContent, fg.justifyContentOverflow == com.nishiyu.enderframelib.core.css.model.OverflowPosition.SAFE);
        float[] rowOff = subRows ? GridSubgrid.offsets(rowSizes, grid.rowGap, g.mT + g.bT + g.pT)
                : GridTracks.offsets(rowSizes, grid.rowGap, innerH, fg.alignContent, fg.alignContentOverflow == com.nishiyu.enderframelib.core.css.model.OverflowPosition.SAFE);
        boolean rtl = st.facts.rtl;
        for (GridItem it : grid.items) align(it, st, colSizes, rowSizes, colOff, rowOff, grid, cw, innerH, rtl, s);

        float insetL = g.bL + g.pL, insetT = g.bT + g.pT + spill;
        int n = grid.items.size();
        LayoutFragment[] frags = new LayoutFragment[n];
        float[] xs = new float[n], ys = new float[n];
        LayoutFragment[][] slots = null;
        List<OutOfFlow.Pending> pend = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            GridItem it = grid.items.get(i);
            frags[i] = it.frag;
            float[] rel = OutOfFlow.relativeOffset(it.frag, s); // % の基準は項目の領域（項目の包含ブロック。CSS Grid 2 §9）
            xs[i] = LayoutUnit.snap(it.x + (rel != null ? rel[0] : 0));
            ys[i] = LayoutUnit.snap(it.y + (rel != null ? rel[1] : 0));
            if (it.frag.pending != null) for (OutOfFlow.Pending p : it.frag.pending) pend.add(p.lift(insetL + xs[i], insetT + ys[i], it.frag.box));
            LayoutFragment[] used = it.slots.used(it.frag);
            if (used != null) {
                if (slots == null) slots = new LayoutFragment[n][];
                slots[i] = used;
            }
        }
        FlowChunk fc = new FlowChunk(null, null, frags, xs, ys, LayoutUnit.snap(innerH), 0, 0, 0, 0, false, slots, null, 0);
        ChunkedFlow cf = new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0}, 0, false);
        Anchors anchors = Anchors.of(cf, null, insetL, insetT, st.facts.rtl);
        boolean containing = OutOfFlow.containsOutOfFlow(st);
        PlacedFragment[] oof = null;
        OutOfFlow.Pending[] up = null;
        List<PlacedFragment> placed = new ArrayList<>();
        for (BoxNode b : outOfFlow) {
            float fx = selfFactor(b.style, st, true, rtl), fy = selfFactor(b.style, st, false, false);
            if (containing && b.style.box.position != com.nishiyu.enderframelib.core.css.model.Position.FIXED) { // 包含ブロックはグリッドの線が示す領域（§10.1）。静的位置はその領域の中で揃える（fixed はビューポート）
                float padW = Math.max(0, w - g.bL - g.bR), padH = Math.max(0, h - g.bT - g.bB);
                GridPlacement.Placement pl = GridPlacement.Placement.of(b.style);
                float[] x = absoluteAxis(pl.colStart(), pl.colEnd(), grid.cols, grid.leadC, colSizes, colOff, rtl ? g.pR : g.pL, padW);
                float[] y = absoluteAxis(pl.rowStart(), pl.rowEnd(), grid.rows, grid.leadR, rowSizes, rowOff, g.pT, padH);
                if (rtl) x[0] = padW - x[0] - x[1]; // rtl の列は右の padding 端から数える
                float[] area = {x[0], y[0], x[1], y[1]};
                OutOfFlow.Pending p = new OutOfFlow.Pending(b, g.bL + area[0], g.bT + area[1], area[2], area[3], fx, fy);
                placed.addAll(List.of(OutOfFlow.layout(List.of(p), g.bL + area[0], g.bT + area[1], area[2], area[3], prior, anchors, s)));
            } else {
                pend.add(new OutOfFlow.Pending(b, insetL, insetT, cw, innerH, fx, fy));
            }
        }
        if (!pend.isEmpty()) {
            OutOfFlow.Split sp = OutOfFlow.route(pend, st); // 位置指定の箱は absolute だけを置き、fixed は上へ渡す
            if (!sp.here().isEmpty()) placed.addAll(List.of(OutOfFlow.layout(sp.here(), g.bL, g.bT, Math.max(0, w - g.bL - g.bR),
                    Math.max(0, h - g.bT - g.bB), prior, anchors, s)));
            up = sp.up();
        }
        if (!placed.isEmpty()) oof = placed.toArray(new PlacedFragment[0]);
        up = OutOfFlow.withEscaped(up, oof); // 置いた箱の中の fixed も上へ渡す
        if (lp != null) { // fieldset の描画される legend は置いた断片として持つ（FieldsetLegend）
            PlacedFragment[] all = new PlacedFragment[1 + (oof == null ? 0 : oof.length)];
            all[0] = lp.frag();
            if (oof != null) System.arraycopy(oof, 0, all, 1, oof.length);
            oof = all;
        }
        boolean central = Baselines.central(st, s.writingMode());
        return new LayoutFragment(node, space, w, h, LayoutUnit.snap(ml), Math.max(0, g.mT), Math.min(0, g.mT),
                Math.max(0, g.mB), Math.min(0, g.mB), insetL, insetT, false,
                cf, null, up, oof, GridBaselines.container(grid.items, true, insetT, central, s),
                GridBaselines.container(grid.items, false, insetT, central, s), Baselines.OWN_KIND, Floats.Space.EMPTY, null);
    }

    /**
     * 項目を集めて置き、トラックの定義を作る。{@code cw} / {@code ch} は % と {@code auto-fill} の基準（不定なら NaN）。{@code sub} は
     * 親と共有する軸（サブグリッドとして測るとき。無ければ null）。
     */
    static Grid build(BoxNode node, float cw, float ch, float pctH, LayoutFragment prior, List<BoxNode> outOfFlow, LayoutSession s,
                      GridSubgrid.Tracks sub) {
        Style st = node.style;
        // 高さの不定な行の repeat(auto-fill) は min-height / max-height を基準にする（§7.2.3.2。pctH は % の基準）。列は置くときの幅が
        // 決まっている。内在サイズを測る間（cw が不定）は min-width を満たす最小の数だけを読む（max-width で数えると、測った幅と
        // 置くときの回数が食い違う。WPT grid-repeat-max-width-001）
        BoxGeometry lg = Float.isNaN(cw) || Float.isNaN(ch) ? new BoxGeometry(st, Float.NaN, s) : null;
        float[] rowLim = Float.isNaN(ch) ? lg.contentLimits(st, false, pctH, s) : null;
        float[] colLim = Float.isNaN(cw) ? new float[]{lg.contentLimits(st, true, Float.NaN, s)[0], Float.NaN} : null;
        FlexGridStyle fg = st.flexGrid;
        GridSubgrid.Axis subC = sub != null ? sub.cols() : null, subR = sub != null ? sub.rows() : null;
        float colGap = subC != null && GridSubgrid.normalGap(fg.columnGap) ? subC.parentGap() : FlexLines.gap(st, fg.columnGap, cw, s);
        float rowGap = subR != null && GridSubgrid.normalGap(fg.rowGap) ? subR.parentGap() : FlexLines.gap(st, fg.rowGap, ch, s);
        FlowChunk pc = prior != null && prior.flow != null && prior.flow.chunks.length == 1 ? prior.flow.chunks[0] : null;
        List<BoxNode> kids = new ArrayList<>();
        BoxNode legend = FieldsetLegend.of(node);
        for (BoxNode k : node.flow.toList()) {
            if (k.kind == BoxKind.NONE || k.collapsibleWhitespace() || k == legend) continue;
            if (outOfFlow != null && OutOfFlow.is(k)) {
                outOfFlow.add(k);
                continue;
            }
            if (OutOfFlow.is(k)) continue;
            kids.add(k);
        }
        kids.sort((a, b) -> Float.compare(Style.num(a.style.flexGrid.order, 0), Style.num(b.style.flexGrid.order, 0)));
        List<GridItem> items = new ArrayList<>(kids.size());
        for (BoxNode k : kids) {
            int j = pc == null ? -1 : indexOf(pc, k);
            LayoutCache.Slots slots = j < 0 ? new LayoutCache.Slots(null, null)
                    : new LayoutCache.Slots(pc.frags[j], pc.slots != null ? pc.slots[j] : null);
            GridItem it = new GridItem(k, new BoxGeometry(k.style, Float.NaN, s), slots);
            it.colSub = GridSubgrid.subgridded(k, true, s.writingMode());
            it.rowSub = GridSubgrid.subgridded(k, false, s.writingMode());
            items.add(it);
        }
        GridTracks.Template cols = subC != null ? GridSubgrid.template(fg.gridTemplateColumns, subC)
                : GridTracks.expand(fg.gridTemplateColumns, cw, colLim, colGap, st, s);
        GridTracks.Template rows = subR != null ? GridSubgrid.template(fg.gridTemplateRows, subR)
                : GridTracks.expand(fg.gridTemplateRows, ch, rowLim, rowGap, st, s);
        List<GridTracks.Def> autoCols = GridTracks.autoTracks(fg.gridAutoColumns, cw, st, s);
        List<GridTracks.Def> autoRows = GridTracks.autoTracks(fg.gridAutoRows, ch, st, s);
        GridAreas areas = fg.gridTemplateAreas;
        GridPlacement.addLineNames(areas, cols, rows);
        int[] count = GridPlacement.place(items, cols, rows, Math.max(cols.tracks.size(), areas == null ? 0 : areas.columns()),
                Math.max(rows.tracks.size(), areas == null ? 0 : areas.rows()), fg.gridAutoFlow, subC == null, subR == null);
        int leadC = count[2], leadR = count[3];
        int colCount = Math.max(1, count[0] - GridPlacement.collapseEmptyAutoFit(items, cols, true, leadC));
        int rowCount = Math.max(0, count[1] - GridPlacement.collapseEmptyAutoFit(items, rows, false, leadR));
        if (subC != null) { // 共有する軸はまたがる数だけ（暗黙のトラックを作らない）
            GridSubgrid.clamp(items, true, subC.span());
            colCount = subC.span();
        }
        if (subR != null) {
            GridSubgrid.clamp(items, false, subR.span());
            rowCount = subR.span();
        }
        Grid grid = new Grid(items, cols, rows, defs(cols.tracks, autoCols, colCount, leadC), defs(rows.tracks, autoRows, rowCount, leadR),
                colGap, rowGap);
        grid.leadC = leadC;
        grid.leadR = leadR;
        grid.sub = sub;
        grid.style = st;
        return grid;
    }

    /**
     * 前の暗黙のトラック {@code lead} 本・明示的なトラック・後ろの暗黙のトラックの並び（全部で {@code count} 本）。暗黙のトラックは
     * {@code grid-auto-*} の繰り返しで、後ろは明示的なグリッドに近い方から先頭の値を、前は近い方から末尾の値を逆の順に取る（§7.6）。
     */
    private static List<GridTracks.Def> defs(List<GridTracks.Def> explicit, List<GridTracks.Def> auto, int count, int lead) {
        List<GridTracks.Def> out = new ArrayList<>(count);
        int n = auto.size();
        for (int i = 0; i < count; i++) {
            int k = i - lead;
            if (k >= 0 && k < explicit.size()) out.add(explicit.get(k));
            else if (n == 0) out.add(GridTracks.Def.AUTO);
            else out.add(auto.get(k < 0 ? Math.floorMod(k, n) : (k - explicit.size()) % n));
        }
        return out;
    }

    private static int indexOf(FlowChunk pc, BoxNode k) {
        for (int i = 0; i < pc.frags.length; i++) if (pc.frags[i].box != null && pc.frags[i].box.node == k.node && pc.frags[i].box.pseudo == k.pseudo) return i;
        return -1;
    }

    /**
     * 軸 {@code columns} のトラックの寸法を決める項目と寄与（余白を含む min-content / max-content。列は内在サイズの 1 層メモから、行は
     * 測った断片から）。その軸を共有するサブグリッドは自分の代わりに子の寄与を親のトラックの番号で入れる（{@link GridSubgrid#addProxies}）。
     * サブグリッドが無ければ {@code grid.items} をそのまま返す（確保しない）。
     */
    static List<GridItem> contributions(Grid grid, boolean columns, MinMaxContext ctx, LayoutSession s) {
        List<GridItem> out = null;
        float[] rowOff = null;
        if (!columns) GridBaselines.shim(grid.items, grid.style, s); // ベースラインで揃える量は行の寄与に入れる（§11.5 の 1）
        for (int i = 0, n = grid.items.size(); i < n; i++) {
            GridItem it = grid.items.get(i);
            if (columns ? it.colSub : it.rowSub) {
                if (out == null) out = new ArrayList<>(grid.items.subList(0, i));
                GridSubgrid.addProxies(it, grid, columns, out, s);
                continue;
            }
            Style cst = it.box.style;
            if (columns) {
                if (rowOff == null) rowOff = fixedRowOffsets(grid, ctx.availableBlockSize);
                float area = fixedRowArea(grid, it, rowOff);
                MinMaxSizes m = BoxSizing.outerContribution(it.box, Float.isNaN(area) ? ctx : MinMaxContext.of(area), s);
                it.colMin = m.min;
                it.colMax = m.max;
                it.colMinimum = explicitMinimum(it, true, m.min, BoxSizing.inlineMargins(cst, s), s);
            } else {
                float margins = BoxSizing.fixedMargin(cst, LogicalBox.margin(cst, LogicalBox.TOP, s.writingMode()), s) + BoxSizing.fixedMargin(cst, LogicalBox.margin(cst, LogicalBox.BOTTOM, s.writingMode()), s);
                float h = it.frag.height;
                it.rowMax = h + margins + it.shim;
                it.rowMin = h + margins + it.shim;
                it.rowMinimum = explicitMinimum(it, false, h + margins, margins, s);
                if (!Float.isNaN(it.rowMinimum)) it.rowMinimum += it.shim;
            }
            if (out != null) out.add(it);
        }
        return out != null ? out : grid.items;
    }

    /**
     * 列の寸法を決める間の行の位置の見積もり（§11.1 の 1）: 全ての行の max が確定した長さなら、その大きさの行を内側の高さ {@code innerH}
     * （不定なら NaN）の中で {@code align-content} で配った位置（末尾に終端）。どれかがそうでなければ空の配列（項目ごとに和を取る）。
     */
    private static float[] fixedRowOffsets(Grid grid, float innerH) {
        int n = grid.rowDefs.size();
        float[] sizes = new float[n];
        for (int r = 0; r < n; r++) {
            GridTracks.Def d = grid.rowDefs.get(r);
            if (d.max().kind() != GridTracks.Kind.FIXED) return new float[0];
            sizes[r] = d.max().value();
        }
        FlexGridStyle fg = grid.style.flexGrid;
        return GridTracks.offsets(sizes, grid.rowGap, innerH, fg.alignContent,
                fg.alignContentOverflow == com.nishiyu.enderframelib.core.css.model.OverflowPosition.SAFE);
    }

    /**
     * 列の寸法を決める間の項目の領域の高さの見積もり（§11.1 の 1）: またぐ行の max が全て確定した長さならその和（gap と、全ての行が確定して
     * いれば {@code align-content} で配った余りを含む。{@code off} は {@link #fixedRowOffsets}）、どれかがそうでなければ不定（NaN。無限と
     * みなす）。% の高さ・{@code aspect-ratio}・直交する項目の列の寄与がこれを基準にする。
     */
    private static float fixedRowArea(Grid grid, GridItem it, float[] off) {
        int end = it.rowStart + it.rowSpan;
        if (it.rowStart < 0 || end > grid.rowDefs.size()) return Float.NaN;
        float sum = grid.rowGap * (it.rowSpan - 1);
        for (int r = it.rowStart; r < end; r++) {
            GridTracks.Def d = grid.rowDefs.get(r);
            if (d.max().kind() != GridTracks.Kind.FIXED) return Float.NaN;
            sum += d.max().value();
        }
        if (off.length == 0) return sum;
        return off[end - 1] + grid.rowDefs.get(end - 1).max().value() - off[it.rowStart];
    }

    /**
     * 高さの不定なグリッドの % の行（式の中を含む）を、決まった内側の高さ {@code innerH} で解き直す（§7.2.1: 高さを決める間は auto、
     * 決まった高さで置く）。繰り返しの数が高さに依る {@code repeat(auto-*)} の行は解き直さない（トラックの数が変わる）。
     */
    private static void resolveRowPercents(Grid grid, Style st, float innerH, LayoutSession s) {
        FlexGridStyle fg = st.flexGrid;
        GridTrackList tl = fg.gridTemplateRows, al = fg.gridAutoRows;
        if (GridTrackList.blockBaseFree(tl) && GridTrackList.blockBaseFree(al)) return;
        if (tl != null && tl.entries().stream().anyMatch(e -> e instanceof GridTrackList.Repeat r && r.auto() != 0)) return;
        GridTracks.Template t = GridTracks.expand(tl, innerH, grid.rowGap, st, s);
        if (t.tracks.size() != grid.rows.tracks.size()) return;
        grid.rowDefs = defs(t.tracks, GridTracks.autoTracks(al, innerH, st, s), grid.rowDefs.size(), grid.leadR);
    }

    /** 行の寄与を測った断片から求め、行の寸法を解く（親と共有する行は親の寸法）。 */
    private static float[] sizeRows(Grid grid, FlexGridStyle fg, float innerH, LayoutSession s) {
        GridSubgrid.Axis subR = grid.sub != null ? grid.sub.rows() : null;
        if (subR != null && subR.sizes() != null) return GridSubgrid.sizes(subR, grid.rowGap);
        return GridTrackSizing.size(grid.rowDefs, contributions(grid, false, MinMaxContext.NONE, s), false, innerH, grid.rowGap, fg.alignContent, false);
    }

    /**
     * 最小の寄与の明示の値（§6.6・§11.5。余白 {@code margins} を含む）: 大きさの指定が auto でも % でもなければ min-content の寄与
     * {@code content}、{@code min-*} が長さならその値（スクロールコンテナでない {@code min-height: 0} の列が確定した高さのグリッドの行を
     * 押し広げない）、スクロールコンテナは枠とパディングだけ。どれでもなければ NaN（自動の最小。寸法の解決が内容から決める）。
     */
    private static float explicitMinimum(GridItem it, boolean columns, float content, float margins, LayoutSession s) {
        Style cst = it.box.style;
        int wm = s.writingMode();
        long pref = columns ? LogicalBox.width(cst, wm) : LogicalBox.height(cst, wm);
        if (!CssLength.isAutoOrUndeclared(pref) && !CssLength.hasPercent(pref, cst.box.exprs)) return content;
        long min = columns ? LogicalBox.minWidth(cst, wm) : LogicalBox.minHeight(cst, wm);
        if (BoxGeometry.definite(cst, min, Float.NaN)) {
            return (columns ? it.g.clampWidth(cst, 0, Float.NaN, s) : it.g.clampHeight(cst, 0, Float.NaN, s)) + margins;
        }
        if (!FlexLines.overflowVisible(cst)) return (columns ? it.g.hdec() : it.g.vdec()) + margins;
        return Float.NaN;
    }

    /**
     * 項目を測る制約。領域の幅 {@code areaW} が包含ブロックの幅。{@code justify-self} が stretch なら領域いっぱい（余白を引いて
     * min/max で挟む）、それ以外で幅が auto なら内容に合わせて縮める。{@code pct} は % の高さの基準（領域の高さ。行を決める前は NaN）、
     * {@code avail} は使えるブロックの寸法（行を決める前は容器の高さの見積もり）で、どちらも読む項目にだけ載せる（M8-5 ②）。
     */
    private static ConstraintSpace itemSpace(GridItem it, Style container, float areaW, float fixedH, float pct, float avail, Grid grid,
                                             LayoutSession s) {
        Style cst = it.box.style;
        BoxGeometry ig = new BoxGeometry(cst, areaW, s);
        float availW = Math.max(0, areaW - ig.mL - ig.mR);
        float itemPct = BoxGeometry.usesPercentHeight(cst, s) ? pct : Float.NaN;
        boolean orth = OrthogonalFlow.readsAvailableBlockSize(it.box, s.writingMode());
        float itemAvail = orth ? avail : Float.NaN;
        float fw = Float.NaN;
        if (CssLength.isAutoOrUndeclared(LogicalBox.width(cst, s.writingMode()))) { // 伸ばすなら領域いっぱい、それ以外は縮小して合わせる
            boolean autoMargin = ig.autoML || ig.autoMR;
            fw = BoxSizing.itemWidth(it.box, ig, areaW, availW, selfAlignment(cst, container, true, s.writingMode()) == Alignment.STRETCH && !autoMargin,
                    orth ? itemAvail : itemPct, s);
        }
        ConstraintSpace sp = s.space(areaW, fw, fixedH, itemPct, itemAvail, ConstraintSpace.FORMATTING_ROOT);
        return it.colSub || it.rowSub ? sp.withSubgrid(GridSubgrid.tracks(it, grid, s.writingMode())) : sp; // サブグリッドへ共有の軸（線の名前と決まった寸法）
    }

    /** 行が確定してから、項目を領域の中で揃える（stretch・% の高さの測り直し・auto 余白・{@code *-self}）。 */
    private static void align(GridItem it, Style st, float[] colSizes, float[] rowSizes, float[] colOff, float[] rowOff, Grid grid,
                              float cw, float innerH, boolean rtl, LayoutSession s) {
        float areaX = colOff[it.colStart], areaY = rowOff[it.rowStart];
        float areaW = colOff[it.colStart + it.colSpan] - areaX - gapAfter(colSizes, it.colStart + it.colSpan, colOff);
        float areaH = rowOff[it.rowStart + it.rowSpan] - areaY - gapAfter(rowSizes, it.rowStart + it.rowSpan, rowOff);
        if (grid.sub != null && grid.sub.cols() != null && grid.sub.cols().sizes() != null) { // 共有する軸の領域は内容ボックスで切る
            float[] a = GridSubgrid.area(colOff, colSizes, it.colStart, it.colSpan, cw);
            areaX = a[0];
            areaW = a[1];
        }
        if (grid.sub != null && grid.sub.rows() != null && grid.sub.rows().sizes() != null) {
            float[] a = GridSubgrid.area(rowOff, rowSizes, it.rowStart, it.rowSpan, innerH);
            areaY = a[0];
            areaH = a[1];
        }
        Style cst = it.box.style;
        BoxGeometry ig = new BoxGeometry(cst, areaW, s);
        Alignment alignSelf = selfAlignment(cst, st, false, s.writingMode());
        if (alignSelf == Alignment.BASELINE && it.baseline == 0) alignSelf = GridBaselines.fallback(cst, st); // 揃えに加われない項目
        boolean autoV = ig.autoMT || ig.autoMB;
        LayoutCache cache = s.cache();
        if (alignSelf == Alignment.STRETCH && !autoV && CssLength.isAutoOrUndeclared(LogicalBox.height(cst, s.writingMode()))) {
            float t = LayoutUnit.snap(ig.clampHeight(cst, Math.max(0, areaH - ig.mT - ig.mB), areaH, s));
            // 伸ばした高さは確定した高さ（§6.2: 子の % の高さ・相対位置の % の基準）。内容の高さと同じでも高さを確定して測り直す
            // （子のチャンクは % を使う子のほかは当たる）
            if (t != it.frag.height || Float.isNaN(it.frag.space.fixedHeight) || it.frag.space.availableWidth != areaW || it.rowSub) {
                it.frag = cache.layout(it.box, itemSpace(it, st, areaW, t, areaH, areaH, grid, s), it.slots, s);
            }
        } else if (it.rowSub || !it.frag.space.blockBasesAre(BoxGeometry.usesPercentHeight(cst, s) ? areaH : Float.NaN,
                OrthogonalFlow.readsAvailableBlockSize(it.box, s.writingMode()) ? areaH : Float.NaN)) {
            // 行を共有するサブグリッドは、決まった行の寸法を渡して測り直す。% の高さ・直交する項目は決まった領域の高さで測り直す
            it.frag = cache.layout(it.box, itemSpace(it, st, areaW, Float.NaN, areaH, areaH, grid, s), it.slots, s);
        }
        Alignment justifySelf = selfAlignment(cst, st, true, s.writingMode());
        if (rtl) justifySelf = justifySelf == Alignment.LEFT ? Alignment.RIGHT : justifySelf == Alignment.RIGHT ? Alignment.LEFT : justifySelf;
        float x = areaX + within(it.frag.width, ig.mL, ig.mR, ig.autoML, ig.autoMR, areaW, justifySelf);
        it.y = it.baseline != 0 ? GridBaselines.place(it, areaY, areaH, ig.mT, ig.mB)
                : areaY + within(it.frag.height, ig.mT, ig.mB, ig.autoMT, ig.autoMB, areaH, alignSelf);
        if (rtl) { // 左から組んだ余白の箱を内容ボックスの中で左右に裏返す
            float mbX = x - ig.mL;
            x = cw - mbX - (it.frag.width + ig.mL + ig.mR) + ig.mL;
        }
        it.x = x;
    }

    /**
     * 包含ブロックがグリッドの容器である abspos の箱の、1 軸の {始点, 長さ}（padding の箱の始点から。§10.1）: 線が示す領域で、
     * auto の側・グリッドに無い線の側は padding の箱の端。
     */
    private static float[] absoluteAxis(GridLines.Line start, GridLines.Line end, GridTracks.Template tracks, int lead, float[] sizes,
                                        float[] off, float padStart, float padLen) {
        int n = sizes.length, explicit = tracks.tracks.size();
        Integer a = GridPlacement.resolve(start, tracks, explicit, true), e = GridPlacement.resolve(end, tracks, explicit, false);
        if (a != null) a += lead; // 暗黙のグリッドの先頭からの番号
        if (e != null) e += lead;
        if (a == null && e != null && start.span() > 0) a = e - start.span();
        if (e == null && a != null && end.span() > 0) e = a + end.span();
        if (a != null && e != null && e < a) {
            Integer t = a;
            a = e;
            e = t;
        }
        if (a != null && a.equals(e)) e = null; // 始点と同じ終点は捨てる（§8.3.1）
        if (a != null && (a < 0 || a > n)) a = null;
        if (e != null && (e < 0 || e > n)) e = null;
        float from = a == null ? 0 : padStart + off[a];
        float to = e == null ? padLen : padStart + off[e] - (e > 0 ? gapAfter(sizes, e, off) : 0);
        return new float[]{from, Math.max(0, to - from)};
    }

    /** 領域の中での border-box の始点（領域の始点から）。auto 余白が先に余りを吸う。 */
    private static float within(float size, float mStart, float mEnd, boolean autoStart, boolean autoEnd, float area, Alignment a) {
        float ms = autoStart ? 0 : mStart, me = autoEnd ? 0 : mEnd;
        float free = area - size - ms - me;
        if (autoStart || autoEnd) {
            float share = Math.max(0, free) / ((autoStart ? 1 : 0) + (autoEnd ? 1 : 0));
            return autoStart ? share : ms;
        }
        return ms + switch (a) {
            case CENTER -> free / 2;
            case END, FLEX_END, SELF_END, RIGHT -> free;
            default -> 0;
        };
    }

    /** 終端の線の手前にある gap の幅（最後の線の手前には無い）。 */
    private static float gapAfter(float[] sizes, int line, float[] off) {
        if (line >= sizes.length) return 0;
        return off[line] - off[line - 1] - sizes[line - 1];
    }

    static float span(float[] sizes, int start, int count, float gap) {
        float w = 0;
        for (int i = start; i < start + count && i < sizes.length; i++) w += sizes[i];
        return w + gap * Math.max(0, count - 1);
    }

    /**
     * 項目の揃え。{@code *-self} が auto なら容器の {@code *-items}、{@code normal} / {@code legacy} は置換要素でなく大きさの指定も
     * 無ければ stretch（{@code first/last baseline} は baseline）。
     */
    static Alignment selfAlignment(Style item, Style container, boolean inline, int wm) {
        Alignment v = inline ? item.flexGrid.justifySelf : item.flexGrid.alignSelf;
        if (v == null || v == Alignment.AUTO) v = inline ? container.flexGrid.justifyItems : container.flexGrid.alignItems;
        if (v != null) v = v.positional();
        if (v == null || v == Alignment.NORMAL || v == Alignment.LEGACY || v == Alignment.AUTO) {
            boolean sized = !CssLength.isAutoOrUndeclared(inline ? LogicalBox.width(item, wm) : LogicalBox.height(item, wm));
            return sized ? Alignment.START : Alignment.STRETCH;
        }
        return v == Alignment.FIRST_BASELINE || v == Alignment.LAST_BASELINE ? Alignment.BASELINE : v;
    }

    /** abspos の子の静的位置を領域の中で揃える割合（0 / 0.5 / 1。§9.4）。 */
    private static float selfFactor(Style item, Style container, boolean inline, boolean rtl) {
        Alignment a = inline ? item.flexGrid.justifySelf : item.flexGrid.alignSelf;
        if (a == null || a == Alignment.AUTO) a = inline ? container.flexGrid.justifyItems : container.flexGrid.alignItems;
        if (a != null) a = a.positional();
        float f = switch (a == null ? Alignment.NORMAL : a) {
            case CENTER -> 0.5f;
            case END, SELF_END, FLEX_END, LAST_BASELINE -> 1;
            case RIGHT -> inline ? (rtl ? 0 : 1) : 0;
            case LEFT -> inline ? (rtl ? 1 : 0) : 0;
            default -> 0;
        };
        return inline && rtl ? 1 - f : f;
    }

    /** 内在サイズ: 列を不定の空間で解いた和（max）と、min-content の制約で解いた和（min）。 */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        Grid grid = build(node, Float.NaN, Float.NaN, Float.NaN, null, null, s, null);
        List<GridItem> items = contributions(grid, true, ctx.forChildren(node, g, s), s);
        float gaps = grid.colGap * Math.max(0, grid.colDefs.size() - 1);
        float max = GridTracks.sum(GridTrackSizing.size(grid.colDefs, items, true, Float.NaN, grid.colGap, null, false)) + gaps;
        float min = GridTracks.sum(GridTrackSizing.size(grid.colDefs, items, true, Float.NaN, grid.colGap, null, true)) + gaps;
        return FieldsetLegend.withLegend(new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec())), node, g, s);
    }
}
