package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;

import io.github.bulixengine.core.l3_layout.flex_layout.ChunkPriors;
import io.github.bulixengine.core.l3_layout.flex_layout.PlacedItems;
import io.github.bulixengine.core.l3_layout.flex_layout.RunInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * grid の行の帯（BX-354）: 塊から始まる行（帯の外へまたがる項目は次の帯とまとめる）の項目を、決まった列の寸法で測り、帯の行の寸法を解き、
 * 領域の中で揃えて置く。断片は {@link FlowChunk}（{@code source} = 帯が始まる塊・鍵と要約は {@link Input}）で、帯の位置は流れの {@code chunkY}
 * が持つ（前の帯の行が伸びた帯は組み直さない）。
 *
 * <p>行を全体で解く容器（{@link GridChunks} が決める）は帯を 1 つにし、全ての行を 1 度に解く（高さが決まった後の 2 度目の解決・
 * {@code align-content} の配り・サブグリッドへ渡す寸法を含む。以前の 1 つの流れと同じ）。</p>
 */
final class GridBand {
    /**
     * 帯を組む容器の値（帯の全てで 1 つ。値を比べるのは {@link #of} だけで、鍵の中では {@code ==} で比べる）。
     *
     * <p>ここから必ず決まる値は入れない（BX-399E。以前は 11 欄）: 行と列の間隔・列の位置は寸法とスタイルから解いた値（{@link GridFlow.Grid} が持つ）、
     * 項目の揃えの既定と {@code direction} はスタイル、書字方向は子の箱（{@code BoxNode} の文脈の符号。要約を {@code ==} で比べる）が決める。
     * 間隔と列の位置を親から受け取るサブグリッドは、帯を使い回さない（{@link GridChunks}）。スタイルは帯が読まない欄が変わっても外れるが、
     * 読む欄を数え上げて比べ忘れるより、漏れの無い 1 欄を選ぶ（描く値だけの変化では、レイアウトの入力の箱が前回のままなので外れない）。</p>
     */
    record Frame(float[] colSizes, float cw, float ch, Style style) {
        /** 前回の値 {@code prior}（無ければ null）と同じならそれを使う（容器のスタイルは同じ物か）。 */
        static Frame of(float[] colSizes, float cw, float ch, Style st, Frame prior) {
            if (prior != null && Arrays.equals(prior.colSizes, colSizes) && Float.compare(prior.cw, cw) == 0 && Float.compare(prior.ch, ch) == 0
                    && prior.style == st) {
                return prior;
            }
            return new Frame(colSizes, cw, ch, st);
        }
    }

    /**
     * 帯の断片の鍵と要約: 容器の値・帯が触れる塊の列の寄与の並び（{@link RunInput}。寄与は配置と要約を持つ）・帯の終わりの行の番号と行の定義・
     * 帯の内側の高さ（全体で解く 1 つの帯だけ。それ以外は NaN）。要約は行の寸法・高さ・最初と最後のベースライン（帯の上端から）。
     *
     * <p>帯の最初の行は入れない（BX-399E）: 最初の要約の {@code from} 番目の項目の行と同じで、項目の無い帯は 0（帯は項目の行で始め、行の方向の明示の位置を
     * 持つ容器は帯に分けない）。終わりの行 {@code r1} は、最後の帯では定義の行の数で（項目より多いことがある）、項目からは決まらない。行の定義 {@code rows} は列の寄与の鍵（{@link GridCols.Key}）も
     * 持つが、項目の塊が 1 つも無い容器には寄与が無いので、帯の鍵にも要る。</p>
     *
     * <p>将来の鍵: 明示の位置の行を持つ容器も帯に分けるなら、先頭の空の行が項目から決まらなくなるので、始まりの行を戻す。</p>
     */
    static final class Input extends RunInput<GridCols> {
        final Frame frame;
        final int r1;
        final GridTracks.Defs rows;
        final float inner;
        // 要約
        final float[] rowSizes;
        /** 帯の高さ・内側の高さを決めた内容の高さ（全体で解く帯）・最初と最後のベースライン。 */
        final float height, contentH0, baseFirst, baseLast;

        Input(Frame frame, GridCols[] all, int run, int end, int from, int to, int r1, GridTracks.Defs rows, float inner,
              float[] rowSizes, float height, float contentH0, float baseFirst, float baseLast) {
            super(all, run, end, from, to);
            this.frame = frame;
            this.r1 = r1;
            this.rows = rows;
            this.inner = inner;
            this.rowSizes = rowSizes;
            this.height = height;
            this.contentH0 = contentH0;
            this.baseFirst = baseFirst;
            this.baseLast = baseLast;
        }

        /** 帯の鍵が今の値と同じか。 */
        boolean same(Frame frame, GridCols[] all, int run, int end, int from, int to, int r1, GridTracks.Defs rows, float inner) {
            return Float.compare(this.inner, inner) == 0 && sameButInner(frame, all, run, end, from, to, r1, rows);
        }

        /** 帯の鍵が内側の高さのほかは今の値と同じか（全体で解く帯は、前回の内容の高さから決めた内側の高さを比べる）。 */
        boolean sameButInner(Frame frame, GridCols[] all, int run, int end, int from, int to, int r1, GridTracks.Defs rows) {
            return this.frame == frame && this.r1 == r1 && sameRuns(all, run, end, from, to) && this.rows.samePattern(rows);
        }
    }

    private final GridFlow.Grid grid;
    private final Frame frame;
    private final GridCols[] all;
    private final int run, end, from, to, r1;
    private final GridTracks.Defs rows;
    private float[] rowSizes, rowOff;
    private float contentH;

    private GridBand(GridFlow.Grid grid, Frame frame, GridCols[] all, int run, int end, int from, int to, int r1, GridTracks.Defs rows) {
        this.grid = grid;
        this.frame = frame;
        this.all = all;
        this.run = run;
        this.end = end;
        this.from = from;
        this.to = to;
        this.r1 = r1;
        this.rows = rows;
    }

    /** 帯の内容の高さ（行と間隔の和）。 */
    float contentH() {
        return contentH;
    }

    /**
     * 帯の項目を作り（行の番号は帯の始まりから）、列の寸法で測り、帯の行の寸法を解く。項目は要約 {@code all[run]} の {@code from} から
     * {@code all[end]} の {@code to} の前まで、行は {@code r0}〜{@code r1}。{@code base} は帯の外の値を持つ容器の作業域（トラックの並び・
     * 暗黙のトラックの数・サブグリッドの軸）。
     */
    static GridBand measure(GridFlow.Grid base, Frame frame, GridCols[] all, int run, int end, int from, int to, int r0, int r1,
                            GridTracks.Defs rows, ChunkPriors<?, ?> priors, LayoutSession s) {
        List<GridItem> items = new ArrayList<>();
        for (int k = run; k <= end && k < all.length; k++) {
            GridPlaced p = all[k].placed;
            int a = k == run ? from : 0, b = k == end ? to : p.run.size();
            for (int i = a; i < b; i++) {
                BoxNode box = p.run.items[i];
                GridItem it = new GridItem(box, new BoxGeometry(box.style, Float.NaN, s), priors.slots(box));
                it.colStart = p.col(i);
                it.colSpan = p.colSpan(i);
                it.rowStart = p.row(i) - r0;
                it.rowSpan = p.rowSpan(i);
                it.colSub = p.run.subgridded(i, true);
                it.rowSub = p.run.subgridded(i, false);
                items.add(it);
            }
        }
        List<GridTracks.Def> bandRows = r0 == 0 && r1 == rows.size() ? rows : rows.subList(r0, r1);
        GridFlow.Grid g = new GridFlow.Grid(items, base.cols, base.rows, base.colDefs, bandRows, base.colGap, base.rowGap);
        g.sub = base.sub;
        g.style = base.style;
        g.leadC = base.leadC;
        g.leadR = base.leadR;
        g.explicitC = base.explicitC;
        g.explicitR = base.explicitR;
        g.colSizes = base.colSizes;
        g.colOff = base.colOff;
        GridBand band = new GridBand(g, frame, all, run, end, from, to, r1, rows);
        band.layoutItems(frame.ch(), s);
        band.rowSizes = GridFlow.sizeRows(g, g.style.flexGrid, frame.ch(), s);
        band.contentH = GridTracks.sum(band.rowSizes) + g.rowGap * Math.max(0, band.rowSizes.length - 1);
        return band;
    }

    /** 項目を列の領域の幅で測る（高さは内容から。使えるブロックの寸法は {@code avail}）。 */
    private void layoutItems(float avail, LayoutSession s) {
        LayoutCache cache = s.cache();
        boolean subCols = subCols();
        for (GridItem it : grid.items) {
            float areaW = subCols ? GridSubgrid.area(grid.colOff, grid.colSizes, it.colStart, it.colSpan, frame.cw())[1]
                    : GridFlow.span(grid.colSizes, it.colStart, it.colSpan, grid.colGap);
            it.frag = cache.layout(it.box, GridFlow.itemSpace(it, grid.style, areaW, Float.NaN, Float.NaN, avail, grid, s), it.slots, s);
        }
    }

    private boolean subCols() {
        return grid.sub != null && grid.sub.cols() != null && grid.sub.cols().sizes() != null;
    }

    private boolean subRows() {
        return grid.sub != null && grid.sub.rows() != null && grid.sub.rows().sizes() != null;
    }

    /**
     * 全体で解く帯（帯が 1 つ）: 高さが決まった（内側の高さ {@code innerH}）後に、使えるブロックの寸法を読む項目を測り直し、% の行を解き直して、
     * 行を確定し直す（§12.1。容器の高さが不定のときだけ）。
     */
    void settle(float innerH, LayoutSession s) {
        LayoutCache cache = s.cache();
        boolean subCols = subCols();
        for (GridItem it : grid.items) {
            if (!FormattingKind.readsAvailableBlockSize(it.box, s.writingMode())) continue;
            float areaW = subCols ? GridSubgrid.area(grid.colOff, grid.colSizes, it.colStart, it.colSpan, frame.cw())[1]
                    : GridFlow.span(grid.colSizes, it.colStart, it.colSpan, grid.colGap);
            it.frag = cache.layout(it.box, GridFlow.itemSpace(it, grid.style, areaW, Float.NaN, Float.NaN, innerH, grid, s), it.slots, s);
        }
        if (!subRows()) GridFlow.resolveRowPercents(grid, grid.style, innerH, s);
        rowSizes = GridFlow.sizeRows(grid, grid.style.flexGrid, innerH, s);
        contentH = GridTracks.sum(rowSizes) + grid.rowGap * Math.max(0, rowSizes.length - 1);
    }

    /** 全体で解く帯の行の寸法と位置（{@link GridOutOfFlow} へ渡す）。 */
    float[] rowSizes() {
        return rowSizes;
    }

    float[] rowOffsets() {
        return rowOff;
    }

    /**
     * 項目を領域の中で揃えて置き、帯の断片にする。{@code innerH} は全体で解く帯の内側の高さ（{@code align-content} で配る。それ以外の帯は
     * NaN で、行を詰めて並べる）、{@code edgeT} は行を共有するサブグリッドの端の線のはみ出し、{@code contentH0} は内側の高さを決めた内容の高さ。
     */
    FlowChunk finish(float innerH, float edgeT, BoxChunk source, float contentH0, LayoutSession s) {
        FlexGridStyle fg = grid.style.flexGrid;
        grid.rowSizes = rowSizes;
        rowOff = subRows() ? GridSubgrid.offsets(rowSizes, grid.rowGap, edgeT)
                : GridTracks.offsets(rowSizes, grid.rowGap, innerH, fg.alignContent,
                fg.alignContentOverflow == io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.SAFE);
        for (GridItem it : grid.items) {
            GridFlow.align(it, grid.style, grid.colSizes, rowSizes, grid.colOff, rowOff, grid, frame.cw(), innerH, grid.style.facts.rtl, s);
        }
        int n = grid.items.size();
        PlacedItems placed = new PlacedItems(n);
        for (int i = 0; i < n; i++) {
            GridItem it = grid.items.get(i); // 相対位置の % の基準は項目の領域（項目の包含ブロック。CSS Grid 2 §9）
            placed.place(i, it.frag, it.x, it.y, it.slots, s);
        }
        boolean central = Baselines.central(grid.style, s.writingMode());
        float height = Float.isNaN(innerH) ? contentH : innerH;
        Input in = new Input(frame, all, run, end, from, to, r1, rows, innerH, rowSizes, height, contentH0,
                GridBaselines.raw(grid.items, true, central, s), GridBaselines.raw(grid.items, false, central, s));
        return placed.chunk(source, height, in);
    }
}
