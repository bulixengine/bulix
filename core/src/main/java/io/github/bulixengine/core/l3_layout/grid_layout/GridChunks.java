package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridAreas;
import io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition;

import io.github.bulixengine.core.l3_layout.fieldset_and_marker.FieldsetLegend;
import io.github.bulixengine.core.l3_layout.flex_layout.ChunkPriors;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.SubgridTracks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * grid の容器の項目を塊ごとに組む手順と、その 1 回の整形の作業域（BX-354。決定 DO）: 箱の塊ごとの項目の要約（{@link GridRun}）→ 塊の配置
 * （{@link GridPlaced}）→ 塊の列の寄与（{@link GridCols}）の足し合わせで列の寸法 → 行の帯（{@link GridBand}）を測り、帯の高さの足し合わせで
 * 内容の高さ → 帯を置く。要約・配置・寄与・帯は前回の容器の断片のものを鍵で使い回し、変わった塊と全体の結果が変わった帯だけを組む。
 *
 * <p>帯を塊ごとに分けるのは、配置に鍵がある（{@link GridPlaced}）行の向きの容器で、行が帯の中だけで決まるとき（高さが不定・fr と % の行が無い・
 * サブグリッドと直交する項目が無い・内容の高さが高さの上限と下限で挟まれない）。それ以外は帯を 1 つにして全ての行を 1 度に解く
 * （全体に効く値で、以前の 1 つの流れと同じ）。</p>
 */
final class GridChunks extends ChunkPriors<GridCols, GridBand.Input> {
    private static final int BAND = 5;

    private final LayoutSession s;
    private final Style st;
    private final SubgridTracks sub;
    private final float cw, ch;
    /** 容器の作業域（トラックの並び・定義・間隔・暗黙のトラックの数。項目は持たない）。 */
    final GridFlow.Grid grid;
    private GridRun[] runs;
    private GridCols[] cols;
    private boolean keyed, columnFlow, anySub, anyOrth;
    private List<BoxNode> outOfFlow = Collections.emptyList();

    // 帯の表: 帯 j は cols[band[5j]] の band[5j+1] から cols[band[5j+2]] の band[5j+3] の前まで、行は band[5j+4] から次の帯の始まりまで
    private int[] band;
    private int nb;
    private GridBand[] work;

    // 結果
    private FlowChunk[] chunks;
    private float[] chunkY;
    private float contentH, innerH;
    private GridBand one;

    /**
     * 項目を集めて置き、列の寄与を求める。{@code cw} / {@code ch} は % と {@code auto-fill} の基準（不定なら NaN）、{@code colCtx} は列の寄与の
     * 文脈、{@code sub} は親と共有する軸（サブグリッドとして測るとき。無ければ null）、{@code oof} なら流れの外の子を集める。
     */
    GridChunks(BoxNode node, LayoutFragment prior, float cw, float ch, float pctH, SubgridTracks sub, MinMaxContext colCtx, boolean oof,
               LayoutSession s) {
        super(GridBand.Input.class, node, prior);
        this.s = s;
        this.st = node.style;
        this.sub = sub;
        this.cw = cw;
        this.ch = ch;
        FlexGridStyle fg = st.flexGrid;
        // 大きさの不定な軸の repeat(auto-fill) は min-* / max-* を基準にする（§7.2.3.2。行の % は pctH が基準）。列は置くときの幅が
        // 決まっていて、内在サイズを測る間（cw が不定）だけ min-width / max-width を読む（% は内在サイズの問い合わせに基準が無く読まない）
        BoxGeometry lg = Float.isNaN(cw) || Float.isNaN(ch) ? new BoxGeometry(st, Float.NaN, s) : null;
        float[] rowLim = Float.isNaN(ch) ? lg.contentLimits(st, false, pctH, s) : null;
        float[] colLim = Float.isNaN(cw) ? lg.contentLimits(st, true, Float.NaN, s) : null;
        SubgridTracks.Axis subC = sub != null ? sub.cols() : null, subR = sub != null ? sub.rows() : null;
        float colGap = subC != null && GridSubgrid.normalGap(fg.columnGap) ? subC.parentGap() : BoxGeometry.gap(st, fg.columnGap, cw, s);
        float rowGap = subR != null && GridSubgrid.normalGap(fg.rowGap) ? subR.parentGap() : BoxGeometry.gap(st, fg.rowGap, ch, s);
        GridTracks.Template colT = subC != null ? GridSubgrid.template(fg.gridTemplateColumns, subC)
                : GridTracks.expand(fg.gridTemplateColumns, cw, colLim, colGap);
        GridTracks.Template rowT = subR != null ? GridSubgrid.template(fg.gridTemplateRows, subR)
                : GridTracks.expand(fg.gridTemplateRows, ch, rowLim, rowGap);
        List<GridTracks.Def> autoCols = GridTracks.autoTracks(fg.gridAutoColumns, cw);
        List<GridTracks.Def> autoRows = GridTracks.autoTracks(fg.gridAutoRows, ch);
        GridAreas areas = fg.gridTemplateAreas;
        GridPlacement.addLineNames(areas, colT, rowT);
        int explicitC = Math.max(colT.tracks.size(), areas == null ? 0 : areas.columns());
        int explicitR = Math.max(rowT.tracks.size(), areas == null ? 0 : areas.rows());

        // 要約: 同じ塊・同じ文脈なら前回のもの
        GridBand.Input prevIn = prevKey();
        GridRun.Context ctx = GridRun.Context.of(colT, rowT, explicitC, explicitR, FieldsetLegend.of(node),
                prevCount() > 0 ? prevRun(0).placed.run.ctx : null);
        GridRun[] rs = new GridRun[nc];
        boolean ordered = false, colDef = false, rowDef = false;
        int leadC = 0, leadR = 0, defColEnd = 0, defRowEnd = 0, autoColSpan = 0, autoRowSpan = 0;
        for (int k = 0; k < nc; k++) {
            BoxChunk c = node.flow.chunk(k);
            int i = priorRun(k);
            GridRun pr = i >= 0 ? prevRun(i).placed.run : null;
            GridRun r = pr != null && pr.reusableFor(c, ctx) ? pr : GridRun.build(c, ctx, colT, rowT, s.writingMode());
            rs[k] = r;
            ordered |= r.ordered;
            if (r.colDefinite) {
                colDef = true;
                leadC = Math.max(leadC, r.leadC);
                defColEnd = Math.max(defColEnd, r.defColEnd);
            }
            if (r.rowDefinite) {
                rowDef = true;
                leadR = Math.max(leadR, r.leadR);
                defRowEnd = Math.max(defRowEnd, r.defRowEnd);
            }
            autoColSpan = Math.max(autoColSpan, r.autoColSpan);
            autoRowSpan = Math.max(autoRowSpan, r.autoRowSpan);
            anySub |= r.sub != null;
            anyOrth |= r.orth;
        }
        if (ordered) rs = GridRun.reorder(rs);
        runs = rs;
        if (oof) {
            for (GridRun r : rs) {
                if (r.oof == null) continue;
                if (outOfFlow.isEmpty()) outOfFlow = new ArrayList<>();
                outOfFlow.addAll(Arrays.asList(r.oof));
            }
        }

        // 配置: 鍵のある容器は塊ごとに前回の配置を使い、それ以外は全てを 1 つの占有表で置く（§8.5）
        if (subC != null) leadC = 0; // 共有する軸は暗黙のトラックを持たない
        if (subR != null) leadR = 0;
        columnFlow = fg.gridAutoFlow != null && fg.gridAutoFlow.column();
        boolean dense = fg.gridAutoFlow != null && fg.gridAutoFlow.dense();
        int fixedCount = columnFlow ? Math.max(Math.max(leadR + explicitR, rowDef ? defRowEnd + leadR : 0), autoRowSpan)
                : Math.max(Math.max(leadC + explicitC, colDef ? defColEnd + leadC : 0), autoColSpan);
        keyed = !ordered && !dense && !(columnFlow ? colDef : rowDef) && colT.autoFit.isEmpty() && rowT.autoFit.isEmpty() && sub == null;
        GridPlaced[] placed;
        if (keyed) {
            placed = new GridPlaced[nc];
            GridPlaced.Key key = GridPlaced.first(columnFlow ? leadR : leadC, Math.max(1, fixedCount), columnFlow);
            for (int k = 0; k < nc; k++) {
                int i = priorRun(k);
                GridPlaced pp = i >= 0 ? prevRun(i).placed : null;
                placed[k] = pp != null && pp.run == rs[k] && key.equals(pp.key) ? pp : GridPlaced.place(rs[k], key);
                key = placed[k].next();
            }
        } else {
            placed = GridPlaced.placeAll(rs, leadC, leadR, fixedCount, columnFlow, dense);
        }
        int colCount = leadC + explicitC, rowCount = leadR + explicitR;
        for (GridPlaced p : placed) {
            colCount = Math.max(colCount, p.maxColEnd);
            rowCount = Math.max(rowCount, p.maxRowEnd);
        }
        if (!keyed) {
            colCount = Math.max(0, colCount - GridPlaced.collapseEmptyAutoFit(placed, colT, true, leadC)); // 全て潰れれば 0 本
            rowCount = Math.max(0, rowCount - GridPlaced.collapseEmptyAutoFit(placed, rowT, false, leadR));
            if (subC != null) { // 共有する軸はまたがる数だけ（暗黙のトラックを作らない）
                GridPlaced.clamp(placed, true, subC.span());
                colCount = subC.span();
            }
            if (subR != null) {
                GridPlaced.clamp(placed, false, subR.span());
                rowCount = subR.span();
            }
        }
        GridFlow.Grid g = new GridFlow.Grid(null, colT, rowT, new GridTracks.Defs(colT.tracks, autoCols, colCount, leadC),
                new GridTracks.Defs(rowT.tracks, autoRows, rowCount, leadR), colGap, rowGap);
        g.leadC = leadC;
        g.leadR = leadR;
        g.explicitC = explicitC;
        g.explicitR = explicitR;
        g.sub = sub;
        g.style = st;
        grid = g;

        // 列の寄与: 同じ配置・同じ文脈なら前回の値
        GridTracks.Defs rowDefs = (GridTracks.Defs) g.rowDefs;
        boolean contribute = subC == null || subC.sizes() == null;
        boolean allFixed = rowDefs.all(GridTracks.Kind.FIXED, true);
        float effGap = allFixed ? GridTracks.distributedGap(rowDefs, rowGap, colCtx != null ? colCtx.availableBlockSize : Float.NaN, fg.alignContent,
                fg.alignContentOverflow == OverflowPosition.SAFE) : rowGap;
        GridCols.Key ck = GridCols.Key.of(contribute ? colCtx : null, rowDefs, effGap, prevIn != null && prevIn.runCount() > 0 ? prevIn.run(0).key : null);
        GridCols.RowArea area = null;
        cols = new GridCols[placed.length];
        for (int k = 0; k < placed.length; k++) {
            int i = keyed ? priorRun(k) : -1;
            GridCols pc = i >= 0 ? prevRun(i) : null;
            if (pc != null && pc.placed == placed[k] && pc.key == ck) {
                cols[k] = pc;
                continue;
            }
            if (area == null) area = new GridCols.RowArea(rowDefs, effGap);
            cols[k] = GridCols.build(placed[k], ck, area, s);
        }
    }

    /** 流れの外の子（文書の順）。 */
    List<BoxNode> outOfFlow() {
        return outOfFlow;
    }

    /** 列の寸法を解く項目（塊ごとに畳んだ寄与と、またがる項目）。 */
    List<GridItem> columnItems() {
        return GridCols.fold(cols, grid.colDefs.size(), grid, s);
    }

    /**
     * 全ての項目を作業域の項目にした容器（サブグリッドの子の寄与を親へ回すとき。{@link GridSubgrid#addProxies}）。項目は配置の順で、
     * 前回の候補を持たない。
     */
    GridFlow.Grid materialize() {
        List<GridItem> items = new ArrayList<>();
        for (GridCols c : cols) {
            GridPlaced p = c.placed;
            for (int i = 0; i < p.run.size(); i++) {
                BoxNode box = p.run.items[i];
                GridItem it = new GridItem(box, new BoxGeometry(box.style, Float.NaN, s), new LayoutCache.Slots(null, null));
                it.colStart = p.col(i);
                it.colSpan = p.colSpan(i);
                it.rowStart = p.row(i);
                it.rowSpan = p.rowSpan(i);
                it.colSub = p.run.subgridded(i, true);
                it.rowSub = p.run.subgridded(i, false);
                items.add(it);
            }
        }
        GridFlow.Grid g = new GridFlow.Grid(items, grid.cols, grid.rows, grid.colDefs, grid.rowDefs, grid.colGap, grid.rowGap);
        g.leadC = grid.leadC;
        g.leadR = grid.leadR;
        g.explicitC = grid.explicitC;
        g.explicitR = grid.explicitR;
        g.sub = grid.sub;
        g.style = grid.style;
        return g;
    }

    // ---- 帯 ----

    /**
     * 帯を組んで置く。{@code colSizes}・{@code colOff} は決まった列の寸法と位置、{@code inner} は内容の高さから内側の高さを決める容器の規則
     * （高さの上限と下限・{@code aspect-ratio}）、{@code edgeT}・{@code subEdges} は行を共有するサブグリッドの端の線のはみ出し。
     */
    void layout(float[] colSizes, float[] colOff, DoubleUnaryOperator inner, float edgeT, float subEdges) {
        grid.colSizes = colSizes;
        grid.colOff = colOff;
        FlexGridStyle fg = st.flexGrid;
        GridBand.Input prevIn = prevKey();
        GridBand.Frame frame = GridBand.Frame.of(colSizes, cw, ch, st, prevIn != null ? prevIn.frame : null);
        GridTracks.Defs rowDefs = (GridTracks.Defs) grid.rowDefs;
        boolean bands = keyed && !columnFlow && Float.isNaN(ch) && !anySub && !anyOrth && !rowDefs.any(GridTracks.Kind.FR)
                && GridTrackList.blockBaseFree(fg.gridTemplateRows) && GridTrackList.blockBaseFree(fg.gridAutoRows);
        if (bands) {
            partition();
            float sum = 0;
            work = new GridBand[nb];
            chunks = new FlowChunk[nb];
            chunkY = new float[nb];
            for (int j = 0; j < nb; j++) {
                chunkY[j] = sum;
                int m = priorAt(bandRun(j));
                FlowChunk pc = m >= 0 ? prevSegs[m] : null;
                GridBand.Input pin = key(pc);
                if (pin != null && pin.same(frame, cols, bandRun(j), bandEnd(j), bandFrom(j), bandTo(j), bandRowEnd(j), rowDefs, Float.NaN)) {
                    chunks[j] = pc;
                    sum += pin.height + grid.rowGap;
                    continue;
                }
                range(bandRun(j));
                work[j] = GridBand.measure(grid, frame, cols, bandRun(j), bandEnd(j), bandFrom(j), bandTo(j), bandRow(j), bandRowEnd(j), rowDefs, this, s);
                sum += work[j].contentH() + grid.rowGap;
            }
            contentH = nb > 0 ? sum - grid.rowGap : 0;
            innerH = (float) inner.applyAsDouble(contentH);
            if (Math.abs(innerH - contentH) <= 1f / 64) { // 高さが内容で決まる: 帯を置く
                for (int j = 0; j < nb; j++) {
                    if (work[j] == null) {
                        s.cache().chunkHit();
                        continue;
                    }
                    chunks[j] = work[j].finish(Float.NaN, 0, runs[bandRun(j)].source, work[j].contentH(), s);
                    s.cache().chunkComputed();
                }
                return;
            }
        }
        // 全体で解く: 帯を 1 つにする
        nb = 1;
        band = null;
        chunks = new FlowChunk[1];
        chunkY = new float[1];
        int last = cols.length - 1;
        int to = last >= 0 ? runs[last].size() : 0;
        FlowChunk pc = prevSegs.length == 1 ? prevSegs[0] : null;
        BoxChunk source = keyed && cols.length > 0 ? runs[0].source : null;
        GridBand.Input pin = key(pc);
        if (pin != null && pc.source == source && pin.sameButInner(frame, cols, 0, last, 0, to, rowDefs.size(), rowDefs)
                && Float.compare((float) inner.applyAsDouble(pin.contentH0), pin.inner) == 0 && sub == null && !anySub) {
            chunks[0] = pc;
            contentH = pin.contentH0;
            innerH = pin.inner;
            s.cache().chunkHit();
            return;
        }
        range(-1);
        one = GridBand.measure(grid, frame, cols, 0, Math.max(0, last), 0, to, 0, rowDefs.size(), rowDefs, this, s);
        float c0 = one.contentH();
        contentH = sub != null && sub.rows() != null && sub.rows().sizes() != null ? Math.max(0, c0 - subEdges) : c0; // 端の線は外へはみ出す
        innerH = (float) inner.applyAsDouble(contentH);
        if (Float.isNaN(ch)) one.settle(innerH, s);
        chunks[0] = one.finish(innerH, edgeT, source, contentH, s);
        s.cache().chunkComputed();
    }

    /** 行の向きの容器を帯に分ける: 帯は塊から始まる最初の行で始め、それより前の項目がまたぐ行の途中では始めない。 */
    private void partition() {
        band = new int[BAND * Math.max(1, cols.length)];
        nb = 0;
        int lastRow = -1, maxEnd = 0;
        for (int k = 0; k < cols.length; k++) {
            GridPlaced p = cols[k].placed;
            for (int i = 0; i < p.run.size(); i++) {
                int r = p.row(i);
                boolean startsRow = r > lastRow;
                if (startsRow && (nb == 0 || bandRun(nb - 1) != k) && r >= maxEnd) {
                    if (nb > 0) close(k, i);
                    open(k, i, nb == 0 ? 0 : r);
                }
                if (nb == 0) open(k, i, 0);
                lastRow = Math.max(lastRow, r);
                maxEnd = Math.max(maxEnd, r + p.rowSpan(i));
            }
        }
        if (nb == 0) open(0, 0, 0);
        close(Math.max(0, cols.length - 1), cols.length > 0 ? runs[cols.length - 1].size() : 0);
    }

    private void open(int k, int i, int row) {
        if (BAND * (nb + 1) > band.length) band = Arrays.copyOf(band, band.length * 2);
        band[BAND * nb] = k;
        band[BAND * nb + 1] = i;
        band[BAND * nb + 2] = k;
        band[BAND * nb + 3] = i;
        band[BAND * nb + 4] = row;
        nb++;
    }

    /** 最後の帯を要約 {@code k} の項目 {@code i} の前で終える（要約の先頭で終わるなら前の要約の終わりにして、触れない要約を鍵に入れない）。 */
    private void close(int k, int i) {
        while (i == 0 && k > bandRun(nb - 1)) i = runs[--k].size();
        band[BAND * (nb - 1) + 2] = k;
        band[BAND * (nb - 1) + 3] = i;
    }

    private int bandRun(int j) { return band[BAND * j]; }

    private int bandFrom(int j) { return band[BAND * j + 1]; }

    private int bandEnd(int j) { return band[BAND * j + 2]; }

    private int bandTo(int j) { return band[BAND * j + 3]; }

    private int bandRow(int j) { return band[BAND * j + 4]; }

    private int bandRowEnd(int j) { return j + 1 < nb ? bandRow(j + 1) : grid.rowDefs.size(); }

    FlowChunk[] chunks() { return chunks; }

    float[] chunkY() { return chunkY; }

    /** 内容の高さ（行と間隔の和。行を共有するサブグリッドは端の線を除く）。 */
    float contentH() { return contentH; }

    /**
     * 全ての行の寸法と位置（{@link GridOutOfFlow} が読む。帯の要約から作るので、流れの外の子があるときだけ呼ぶ）。返り値は {行の寸法, 行の位置}。
     */
    float[][] rows() {
        if (one != null) {
            return new float[][]{one.rowSizes(), one.rowOffsets()};
        }
        int n = grid.rowDefs.size();
        float[] sizes = new float[n], off = new float[n + 1];
        int at = 0;
        float end = 0;
        for (int j = 0; j < chunks.length; j++) {
            GridBand.Input in = key(chunks[j]);
            float p = chunkY[j];
            for (float sz : in.rowSizes) {
                sizes[at] = sz;
                off[at++] = p;
                p += sz + grid.rowGap;
            }
            end = p - (in.rowSizes.length > 0 ? grid.rowGap : 0);
        }
        off[n] = end;
        return new float[][]{sizes, off};
    }

    /** 容器の最初（{@code first}）・最後のベースライン（内容ボックスの上端から。項目が無ければ NaN）。 */
    float baseline(boolean first) {
        for (int q = 0; q < chunks.length; q++) {
            int j = first ? q : chunks.length - 1 - q;
            GridBand.Input in = key(chunks[j]);
            float b = first ? in.baseFirst : in.baseLast;
            if (!Float.isNaN(b)) return chunkY[j] + b;
        }
        return Float.NaN;
    }

    /** 全体で解いた内側の高さ（帯に分けた容器は内容の高さ）。 */
    float innerH() { return innerH; }
}
