package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;
import io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.fieldset_and_marker.ContainerBox;
import io.github.bulixengine.core.l3_layout.fieldset_and_marker.FieldsetLegend;
import io.github.bulixengine.core.l3_layout.flex_layout.FlexLines;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.FormattingEngine;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import io.github.bulixengine.core.l3_layout.constraint_space.SubgridTracks;
import java.util.ArrayList;
import java.util.List;

/**
 * グリッドレイアウト（Engine v3 BX-178。CSS Grid 1）。結果は断片で返し、箱へ書き込まない。BX-354 から項目は箱の塊ごとに組む
 * （{@link GridChunks}: 要約 {@link GridRun}・配置 {@link GridPlaced}・列の寄与 {@link GridCols}・行の帯 {@link GridBand}）。
 *
 * <ol>
 *   <li>トラックの定義を読み、項目を置く（自動配置・空の {@code auto-fit} を潰す）</li>
 *   <li>列の寸法（内容依存のトラックは項目の内在サイズの寄与から）→ 項目を列の領域の幅で測る</li>
 *   <li>行の寸法（項目の高さの寄与から）→ 高さが決まったら行を確定し直す</li>
 *   <li>{@code *-content} でトラックを寄せ、項目を領域の中で揃える（stretch は確定した大きさで測り直す・auto 余白・{@code *-self}）</li>
 * </ol>
 *
 * <p>サブグリッドは {@link GridSubgrid}（G2）。範囲外: 縦書き・明示的なグリッドより前の暗黙のトラック（旧経路と同じ）。</p>
 */
public final class GridFlow implements FormattingEngine {
    public static final GridFlow INSTANCE = new GridFlow();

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
        SubgridTracks sub;
        /** グリッドの容器のスタイル（項目の揃えの既定）。 */
        Style style;
        /** 明示的なグリッドの前に足した暗黙の列・行の数（線の番号はこの分ずれる）。 */
        int leadC, leadR;
        /** 明示的なグリッドの列・行の数（{@code auto-fit} で潰す前。負の線の番号の基準）。 */
        int explicitC, explicitR;
        /** 決まったトラックの寸法（サブグリッドの項目へ渡す。決まる前は null）と、列の位置（内容ボックスから）。 */
        float[] colSizes, rowSizes, colOff;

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
        ContainerBox cb = ContainerBox.of(node, space, prior, s); // 幅・ブロックの大きさ・legend（flex と共有。BX-357 C4）
        BoxGeometry g = cb.g;
        float cw = cb.cw(), spill = cb.spill(), ch = cb.ch();

        SubgridTracks sub = space.subgrid();
        GridChunks gc = new GridChunks(node, prior, cw, ch, space.percentHeightBase, sub, MinMaxContext.of(ch), true, s);
        Grid grid = gc.grid;
        FlexGridStyle fg = st.flexGrid;
        boolean subCols = sub != null && sub.cols() != null && sub.cols().sizes() != null;
        float[] colSizes = subCols ? GridSubgrid.sizes(sub.cols(), grid.colGap)
                : GridTrackSizing.size(grid.colDefs, gc.columnItems(), true, cw, grid.colGap, fg.justifyContent, false);
        // 共有する列の線は端の余白・枠線・padding の分だけ外へはみ出す（項目の領域は内容ボックスで切る）
        float[] colOff = subCols ? GridSubgrid.offsets(colSizes, grid.colGap, g.mL + g.bL + g.pL)
                : GridTracks.offsets(colSizes, grid.colGap, cw, fg.justifyContent, fg.justifyContentOverflow == OverflowPosition.SAFE);
        float edgeT = g.mT + g.bT + g.pT;
        gc.layout(colSizes, colOff, c -> Math.max(0, cb.height((float) c) - g.vdec() - spill),
                edgeT, edgeT + g.mB + g.bB + g.pB);
        float h = cb.height(gc.contentH());

        float insetT = cb.insetTop();
        GridOutOfFlow areas = null; // 作るのは流れの外の箱があるときだけ
        boolean lifted = false;
        for (FlowChunk c : gc.chunks()) lifted |= c.pending != null;
        if (lifted || !gc.outOfFlow().isEmpty()) {
            float[][] rows = gc.rows();
            areas = new GridOutOfFlow(grid, st, g, cb.width, h, colSizes, rows[0], colOff, rows[1], st.facts.rtl);
            areas.collect(gc.outOfFlow(), gc.chunks(), gc.chunkY(), cb, Math.max(0, h - g.vdec() - spill));
        }
        float first = gc.baseline(true), last = gc.baseline(false);
        return cb.finish(h, new ChunkedFlow(gc.chunks(), gc.chunkY()), null, areas)
                .baselines(Float.isNaN(first) ? Float.NaN : LayoutUnit.snap(insetT + first),
                        Float.isNaN(last) ? Float.NaN : LayoutUnit.snap(insetT + last), Baselines.OWN_KIND).build();
    }

    /**
     * 項目を集めて置いた容器（全ての項目を作業域の項目にする。サブグリッドの子の寄与を親へ回すとき）。{@code cw} / {@code ch} は % と
     * {@code auto-fill} の基準（不定なら NaN）。{@code sub} は親と共有する軸（サブグリッドとして測るとき。無ければ null）。
     */
    static Grid build(BoxNode node, float cw, float ch, float pctH, LayoutSession s, SubgridTracks sub) {
        return new GridChunks(node, null, cw, ch, pctH, sub, null, false, s).materialize();
    }

    /**
     * 軸 {@code columns} のトラックの寸法を決める項目と寄与（余白を含む min-content / max-content。列は内在サイズの 1 層メモから、行は
     * 測った断片から）。その軸を共有するサブグリッドは自分の代わりに子の寄与を親のトラックの番号で入れる（{@link GridSubgrid#addProxies}）。
     * サブグリッドが無ければ {@code grid.items} をそのまま返す（確保しない）。列の寄与は {@link GridCols} が塊ごとに畳み、ここで求めるのは
     * サブグリッドの子の寄与だけ。
     */
    static List<GridItem> contributions(Grid grid, boolean columns, MinMaxContext ctx, LayoutSession s) {
        List<GridItem> out = null;
        GridCols.RowArea area = null;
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
                if (area == null) area = rowArea(grid, ctx.availableBlockSize);
                columnContribution(it, area.of(it.rowStart, it.rowSpan), ctx, s);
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

    /** 項目 {@code it} の列の寄与（{@code area} は領域の高さの見積もり。不定なら NaN で、寄与の文脈 {@code ctx} を使う）。 */
    static void columnContribution(GridItem it, float area, MinMaxContext ctx, LayoutSession s) {
        MinMaxSizes m = BoxSizing.outerContribution(it.box, Float.isNaN(area) ? ctx : MinMaxContext.of(area), s);
        it.colMin = m.min;
        it.colMax = m.max;
        it.colMinimum = explicitMinimum(it, true, m.min, BoxSizing.inlineMargins(it.box.style, s), s);
    }

    /** 列の寸法を決める間の項目の領域の高さの見積もり（§11.1 の 1。{@code innerH} は容器の内側の高さ、不定なら NaN）。 */
    static GridCols.RowArea rowArea(Grid grid, float innerH) {
        GridTracks.Defs rows = (GridTracks.Defs) grid.rowDefs;
        FlexGridStyle fg = grid.style.flexGrid;
        boolean allFixed = rows.all(GridTracks.Kind.FIXED, true);
        return new GridCols.RowArea(rows, allFixed ? GridTracks.distributedGap(rows, grid.rowGap, innerH, fg.alignContent,
                fg.alignContentOverflow == OverflowPosition.SAFE) : grid.rowGap);
    }

    /**
     * 高さの不定なグリッドの % の行（式の中を含む）を、決まった内側の高さ {@code innerH} で解き直す（§7.2.1: 高さを決める間は auto、
     * 決まった高さで置く）。繰り返しの数が高さに依る {@code repeat(auto-*)} の行は解き直さない（トラックの数が変わる）。
     */
    static void resolveRowPercents(Grid grid, Style st, float innerH, LayoutSession s) {
        FlexGridStyle fg = st.flexGrid;
        GridTrackList tl = fg.gridTemplateRows, al = fg.gridAutoRows;
        if (GridTrackList.blockBaseFree(tl) && GridTrackList.blockBaseFree(al)) return;
        if (tl != null && tl.entries().stream().anyMatch(e -> e instanceof GridTrackList.Repeat r && r.auto() != 0)) return;
        GridTracks.Template t = GridTracks.expand(tl, innerH, grid.rowGap);
        if (t.tracks.size() != grid.rows.tracks.size()) return;
        grid.rowDefs = new GridTracks.Defs(t.tracks, GridTracks.autoTracks(al, innerH), grid.rowDefs.size(), grid.leadR);
    }

    /** 行の寄与を測った断片から求め、行の寸法を解く（親と共有する行は親の寸法）。 */
    static float[] sizeRows(Grid grid, FlexGridStyle fg, float innerH, LayoutSession s) {
        SubgridTracks.Axis subR = grid.sub != null ? grid.sub.rows() : null;
        if (subR != null && subR.sizes() != null) return GridSubgrid.sizes(subR, grid.rowGap);
        return GridTrackSizing.size(grid.rowDefs, contributions(grid, false, MinMaxContext.NONE, s), false, innerH, grid.rowGap, fg.alignContent, false);
    }

    /**
     * 最小の寄与の明示の値（§6.6・§11.5。余白 {@code margins} を含む）: 大きさの指定が auto でも % でもなければ min-content の寄与
     * {@code content}、{@code min-*} が長さならその値（スクロールコンテナでない {@code min-height: 0} の列が確定した高さのグリッドの行を
     * 押し広げない）、スクロールコンテナは枠とパディングだけ。どれでもなければ NaN（自動の最小。寸法の解決が内容から決める）。
     */
    static float explicitMinimum(GridItem it, boolean columns, float content, float margins, LayoutSession s) {
        return explicitMinimum(it.box.style, it.g, columns, content, margins, s);
    }

    /** {@link #explicitMinimum(GridItem, boolean, float, float, LayoutSession)} を箱の型 {@code cst} と寸法 {@code g} で（項目を作らずに）。 */
    static float explicitMinimum(Style cst, BoxGeometry g, boolean columns, float content, float margins, LayoutSession s) {
        int wm = s.writingMode();
        long pref = columns ? LogicalBox.width(cst, wm) : LogicalBox.height(cst, wm);
        if (!CssLength.isAutoOrUndeclared(pref) && !CssLength.hasPercent(pref, cst.box.exprs)) return content;
        long min = columns ? LogicalBox.minWidth(cst, wm) : LogicalBox.minHeight(cst, wm);
        if (BoxGeometry.definite(cst, min, Float.NaN)) {
            return (columns ? g.clampWidth(cst, 0, Float.NaN, s) : g.clampHeight(cst, 0, Float.NaN, s)) + margins;
        }
        if (!FlexLines.overflowVisible(cst)) return (columns ? g.hdec() : g.vdec()) + margins;
        return Float.NaN;
    }

    /**
     * 項目を測る制約。領域の幅 {@code areaW} が包含ブロックの幅。{@code justify-self} が stretch なら領域いっぱい（余白を引いて
     * min/max で挟む）、それ以外で幅が auto なら内容に合わせて縮める。{@code pct} は % の高さの基準（領域の高さ。行を決める前は NaN）、
     * {@code avail} は使えるブロックの寸法（行を決める前は容器の高さの見積もり）で、どちらも読む項目にだけ載せる（BX-326 ②）。
     */
    static ConstraintSpace itemSpace(GridItem it, Style container, float areaW, float fixedH, float pct, float avail, Grid grid,
                                             LayoutSession s) {
        Style cst = it.box.style;
        BoxGeometry ig = new BoxGeometry(cst, areaW, s);
        float availW = Math.max(0, areaW - ig.mL - ig.mR);
        float itemPct = BoxGeometry.usesPercentHeight(cst, s) ? pct : Float.NaN;
        boolean orth = FormattingKind.readsAvailableBlockSize(it.box, s.writingMode());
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
    static void align(GridItem it, Style st, float[] colSizes, float[] rowSizes, float[] colOff, float[] rowOff, Grid grid,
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
                FormattingKind.readsAvailableBlockSize(it.box, s.writingMode()) ? areaH : Float.NaN)) {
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

    /** 領域の中での border-box の始点（領域の始点から）。auto 余白が先に余りを吸う。 */
    private static float within(float size, float mStart, float mEnd, boolean autoStart, boolean autoEnd, float area, Alignment a) {
        float ms = autoStart ? 0 : mStart, me = autoEnd ? 0 : mEnd;
        float free = area - size - ms - me;
        if (autoStart || autoEnd) {
            float share = LayoutUnit.share(Math.max(0, free), autoStart && autoEnd ? 2 : 1);
            return autoStart ? share : ms;
        }
        return ms + switch (a) {
            case CENTER -> LayoutUnit.share(free, 2);
            case END, FLEX_END, SELF_END, RIGHT -> free;
            default -> 0;
        };
    }

    /** 終端の線の手前にある gap の幅（最後の線の手前には無い）。 */
    static float gapAfter(float[] sizes, int line, float[] off) {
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

    /** 内在サイズ: 列を不定の空間で解いた和（max）と、min-content の制約で解いた和（min）。 */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        GridChunks gc = new GridChunks(node, null, Float.NaN, Float.NaN, Float.NaN, null, ctx.forChildren(node, g, s), false, s);
        Grid grid = gc.grid;
        List<GridItem> items = gc.columnItems();
        float gaps = grid.colGap * Math.max(0, grid.colDefs.size() - 1);
        float max = GridTracks.sum(GridTrackSizing.size(grid.colDefs, items, true, Float.NaN, grid.colGap, null, false)) + gaps;
        float min = GridTracks.sum(GridTrackSizing.size(grid.colDefs, items, true, Float.NaN, grid.colGap, null, true)) + gaps;
        return FieldsetLegend.withLegend(new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec())), node, g, s);
    }
}
