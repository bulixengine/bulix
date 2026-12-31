package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import java.util.ArrayList;
import java.util.List;

/**
 * 表の行の帯を整形する（BX-354。CSS 2.2 §17.5.3）: 帯のセルを列幅で整形し、行の高さ・縦揃え・行の高さで整形し直したセルを決め、行の断片を
 * 帯の上端を 0 とした位置に並べた {@link FlowChunk}（鍵は箱の塊と全体の結果 {@link TableBand.Input}）にする。帯の外の値は鍵の値だけを読む
 * ので、鍵が同じ帯は前回の断片をそのまま使える（{@link TableFlow}）。
 *
 * <p>行の高さで伸ばしたセルの断片は、中身の断片を同じ参照のまま原点 {@code insetTop} だけ替える（元の断片は行の {@link FlowChunk#slots} に
 * 残り、次のフレームで当たる）。流れの外の子孫の静的位置は、帯の上端を基準にセル・行を通る道で持つ（{@link FlowChunk#pending}）。</p>
 */
final class TableBandLayout {
    /** セルを整形する制約の印（独立した整形コンテキスト・中身の高さで返す）。 */
    private static final int CELL_FLAGS = ConstraintSpace.FORMATTING_ROOT | ConstraintSpace.CELL_CONTENT;
    private static final int ALIGN_BASELINE = 0, ALIGN_TOP = 1, ALIGN_MIDDLE = 2, ALIGN_BOTTOM = 3;

    private final TableBand band;
    private final TableBand.Input in;
    private final LayoutSession s;
    /** セルごとの整形の途中の値。 */
    private final LayoutFragment[] natural, content;
    private final LayoutCache.Slots[] slots;
    private final float[] baseline, measured, specified;
    /** 行ごとのベースラインより上の最大（ベースラインに揃えたセル）。 */
    private float[] above;

    private TableBandLayout(TableBand band, TableBand.Input in, LayoutSession s) {
        this.band = band;
        this.in = in;
        this.s = s;
        int n = band.cells.length;
        natural = new LayoutFragment[n];
        content = new LayoutFragment[n];
        slots = new LayoutCache.Slots[n];
        baseline = new float[n];
        measured = new float[n];
        specified = new float[n];
    }

    /** 帯 {@code band} を全体の結果 {@code in} で整形する（{@code source} は鍵の塊。使い回さない帯は null）。 */
    static FlowChunk layout(BoxChunk source, TableBand band, TableBand.Input in, TablePriors.Cells priors, LayoutSession s) {
        TableBandLayout l = new TableBandLayout(band, in, s);
        l.measure(priors);
        float[] heights = l.rowHeights();
        float[] natural = heights.clone();
        if (in.heights != null) heights = in.heights;
        int rows = band.rows.length;
        float[] rowY = new float[rows];
        float y = 0, naturalH = 0;
        int visible = 0;
        for (int r = 0; r < rows; r++) {
            rowY[r] = LayoutUnit.snap(y);
            if (band.collapsedRows[r]) continue;
            y += heights[r] + in.vs;
            naturalH += natural[r] + in.vs;
            visible++;
        }
        l.relayout(heights);
        return l.assemble(source, heights, rowY, LayoutUnit.snap(y), natural, naturalH, visible);
    }

    private float cellWidth(int i) {
        int n = in.colX.length - 1;
        int end = Math.min(n, band.col(i) + band.colSpan(i));
        return Math.max(0, in.colX[end] - in.hs - in.colX[Math.min(n, band.col(i))]);
    }

    private ConstraintSpace cellSpace(int i, float cw, float height) {
        ConstraintSpace sp = s.childSpace(band.cells[i], cw, cw, height, in.pct, CELL_FLAGS);
        return in.borders != null ? sp.withBorders(in.borders[i]) : sp;
    }

    /** セルを列幅で整形する（高さは中身から）。 */
    private void measure(TablePriors.Cells priors) {
        LayoutCache cache = s.cache();
        for (int i = 0; i < band.cells.length; i++) {
            BoxNode cell = band.cells[i];
            float cw = cellWidth(i);
            ConstraintSpace sp = cellSpace(i, cw, Float.NaN);
            slots[i] = priors.slots(cell);
            natural[i] = content[i] = cache.layout(cell, sp, slots[i], s);
            BoxGeometry cg = new BoxGeometry(cell.style, sp.edgeBase(), sp, s);
            specified[i] = BoxSizing.blockSize(cell, sp, cg, cw, false, s).fixed();
            measured[i] = Float.isNaN(specified[i]) ? natural[i].height : Math.max(natural[i].height, specified[i]);
        }
    }

    /** 行の高さ: 行の {@code height}・1 行のセルの高さ・ベースライン揃えの上下、複数行のセルが入らなければ最後の行を高くする。 */
    private float[] rowHeights() {
        int rows = band.rows.length;
        float[] heights = new float[rows], below = new float[rows];
        above = new float[rows];
        for (int r = 0; r < rows; r++) {
            Style rs = band.rows[r].style;
            long h = LogicalBox.height(rs, s.writingMode());
            if (!band.collapsedRows[r] && BoxGeometry.definite(rs, h, in.pct)) heights[r] = BoxGeometry.len(rs, h, in.pct, s);
        }
        for (int i = 0; i < band.cells.length; i++) {
            int r = band.row(i);
            if (band.rowSpan(i) != 1 || band.collapsedRows[r]) continue;
            heights[r] = Math.max(heights[r], measured[i]);
            if (baselineAligned(i)) {
                baseline[i] = cellBaseline(i, natural[i]);
                above[r] = Math.max(above[r], baseline[i]);
                below[r] = Math.max(below[r], measured[i] - baseline[i]);
                heights[r] = Math.max(heights[r], above[r] + below[r]);
            }
        }
        for (int i = 0; i < band.cells.length; i++) {
            int r = band.row(i), span = band.rowSpan(i);
            if (span == 1 || band.collapsedRows[r]) continue;
            float have = in.vs * (span - 1);
            for (int rr = r; rr < r + span; rr++) have += heights[rr];
            if (measured[i] > have) heights[r + span - 1] += measured[i] - have;
        }
        for (int r = 0; r < rows; r++) heights[r] = LayoutUnit.snap(heights[r]);
        return heights;
    }

    /** セルの行に置く高さ（またがる行の高さと間の間隔の和）。 */
    private float cellHeight(int i, float[] heights) {
        int r = band.row(i), span = band.rowSpan(i);
        float ch = in.vs * (span - 1);
        for (int rr = r; rr < r + span; rr++) ch += heights[rr];
        return LayoutUnit.snap(ch);
    }

    /**
     * 行の高さが決まった後、高さを決められた表・行の中のセルを、行で決まった高さを中身の % の基準にして整形し直す（CSS Tables 3 の行の整形）。
     * 基準が測ったときと同じなら測った断片を使う。表・行に確定した高さが無ければ、中身の % は測ったときの基準（セルの指定の高さ、無ければ
     * auto）のまま（WPT css-tables/percent-height-replaced-in-percent-cell-003）。流れの外の子孫を自分で置いたセルは、伸びた箱で置き直す。
     * 直交フローの根のセルは測ったまま。
     */
    private void relayout(float[] heights) {
        for (int i = 0; i < band.cells.length; i++) {
            int r = band.row(i);
            BoxNode cell = band.cells[i];
            if (band.collapsedRows[r] || FormattingKind.readsAvailableBlockSize(cell, s.writingMode())) continue;
            boolean definite = in.definite;
            for (int rr = r; !definite && rr < r + band.rowSpan(i); rr++) {
                Style rs = band.rows[rr].style;
                definite = BoxGeometry.definite(rs, LogicalBox.height(rs, s.writingMode()), in.pct);
            }
            float ch = cellHeight(i, heights);
            if (!(definite && ch != specified[i]) && (natural[i].oof == null || ch == measured[i])) continue;
            content[i] = s.cache().layout(cell, cellSpace(i, cellWidth(i), ch), slots[i], s);
        }
    }

    /** 行の断片を組み、帯の断片にする。 */
    private FlowChunk assemble(BoxChunk source, float[] heights, float[] rowY, float bandH, float[] naturalHeights, float naturalH, int visible) {
        int rows = band.rows.length;
        int n = in.colX.length - 1;
        List<PendingOof> pend = null;
        LayoutFragment[] rowFrags = new LayoutFragment[rows];
        float[] xs = new float[rows];
        float bandBaseline = Float.NaN;
        int i = 0;
        for (int r = 0; r < rows; r++) {
            int from = i;
            while (i < band.cells.length && band.row(i) == r) i++;
            int k = i - from;
            LayoutFragment[] frags = new LayoutFragment[k];
            float[] cx = new float[k], cy = new float[k];
            LayoutFragment[][] used = null;
            for (int j = 0; j < k; j++) {
                int c = from + j;
                float ch = cellHeight(c, heights);
                float off = LayoutUnit.snap(alignOffset(c, ch, r));
                frags[j] = stretched(content[c], ch, off);
                float[] rel = frags[j].relativeOffset(s);
                float x = in.colX[Math.min(n, band.col(c))] - in.hs;
                if (in.rtl) x = in.rowW - x - cellWidth(c);
                cx[j] = x + (rel != null ? rel[0] : 0);
                cy[j] = rel != null ? rel[1] : 0;
                LayoutFragment[] u = cellSlots(c, frags[j]);
                if (u != null) {
                    if (used == null) used = new LayoutFragment[k][];
                    used[j] = u;
                }
                if (frags[j].pending != null) {
                    if (pend == null) pend = new ArrayList<>();
                    for (PendingOof p : frags[j].pending) pend.add(p.lift(cx[j], rowY[r] + cy[j], frags[j].box).through(band.rows[r]));
                }
            }
            if (Float.isNaN(bandBaseline) && !band.collapsedRows[r]) bandBaseline = LayoutUnit.snap(rowY[r] + rowBaseline(from, frags, heights[r], r));
            FlowChunk fc = new FlowChunk(null, frags, cx, cy, heights[r], used);
            rowFrags[r] = s.fragment(band.rows[r], s.space(in.rowW, in.rowW, heights[r], Float.NaN, ConstraintSpace.FORMATTING_ROOT),
                    in.rowW, heights[r]).edges(UsedEdges.NONE).flow(new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0})).build();
            xs[r] = in.x0;
        }
        return new FlowChunk(source, null, rowFrags, xs, rowY, bandH, null,
                pend == null ? null : pend.toArray(PendingOof.NONE), in, new TableBand.Out(band, naturalHeights, naturalH, bandBaseline, visible));
    }

    /** セル {@code i} の {@code vertical-align}（top / middle / bottom、それ以外は baseline）。 */
    private int align(int i) {
        long va = band.cells[i].style.box.verticalAlign;
        if (CssLength.isKeyword(va, CssLength.KW_TOP)) return ALIGN_TOP;
        if (CssLength.isKeyword(va, CssLength.KW_MIDDLE)) return ALIGN_MIDDLE;
        if (CssLength.isKeyword(va, CssLength.KW_BOTTOM)) return ALIGN_BOTTOM;
        return ALIGN_BASELINE;
    }

    /**
     * 中身のずれ（行の高さに伸ばしたセルの中で、{@code vertical-align} で中身を下げる量）。中身の高さで揃える（指定の高さは含めない）。
     * ベースラインに揃えたセルは整形し直した中身のベースラインを行のベースラインへ。
     */
    private float alignOffset(int i, float h, int r) {
        float free = h - content[i].height;
        return switch (align(i)) {
            case ALIGN_MIDDLE -> LayoutUnit.share(free, 2);
            case ALIGN_BOTTOM -> free;
            case ALIGN_BASELINE -> band.rowSpan(i) == 1 && baselineAligned(i)
                    ? above[r] - (content[i] == natural[i] ? baseline[i] : cellBaseline(i, content[i])) : 0;
            default -> 0;
        };
    }

    /**
     * 行のベースラインに加わるセルか: {@code vertical-align: baseline}（既定）で、空でない（流れの中身を持つ）セル。空のセルは上に揃える
     * （CSS Tables 3 の行のベースライン。WPT css-tables/baseline-empty-cell-001）。
     */
    private boolean baselineAligned(int i) {
        return align(i) == ALIGN_BASELINE && !natural[i].hasNoContent();
    }

    /**
     * セルのベースライン（border-box の上端から）。組を持たなければ内容ボックスから合成する: 下端（CSS 2.2 §17.5.3。測った断片は指定の高さを
     * 含めた高さの箱）、主なベースラインが中央なら真ん中（CSS Box Alignment 3 §9.1。{@link Baselines}）。
     */
    private float cellBaseline(int i, LayoutFragment f) {
        BoxNode cell = band.cells[i];
        boolean central = Baselines.central(cell.style, s.writingMode());
        float b = Baselines.of(f, true, central);
        if (!Float.isNaN(b)) return b;
        BoxGeometry g = new BoxGeometry(cell.style, f.space.edgeBase(), f.space, s);
        return Baselines.synthesize(g.bT + g.pT, (f == natural[i] ? measured[i] : f.height) - g.pB - g.bB, central);
    }

    /** 行のベースライン（行の上端から）: ベースラインに揃えたセルがあればそれ、無ければ最も下のセルの内容ボックスの下端。 */
    private float rowBaseline(int from, LayoutFragment[] frags, float rowH, int r) {
        if (above[r] > 0) return above[r];
        float b = Float.NaN;
        for (LayoutFragment f : frags) {
            float cb = f.firstBaseline;
            if (!Float.isNaN(cb)) b = Float.isNaN(b) ? cb : Math.max(b, cb);
        }
        return Float.isNaN(b) ? rowH : b;
    }

    /**
     * 行の高さ {@code h} に伸ばし、中身を {@code off} だけ下げたセルの断片（中身・行・子の断片は同じ参照。中身の原点 {@code insetTop}
     * だけが変わる）。制約は整形したときのまま手を加えた印（{@link ConstraintSpace#ADJUSTED}）を付け、中身の高さで整形した元の断片と
     * キャッシュの上で取り違えない（BX-326 ②）。
     */
    private static LayoutFragment stretched(LayoutFragment f, float h, float off) {
        if (h == f.height && off == 0) return f;
        ConstraintSpace fixed = f.space.asAdjusted();
        PendingOof[] pending = f.pending;
        if (pending != null && off != 0) {
            pending = new PendingOof[f.pending.length];
            for (int i = 0; i < pending.length; i++) pending[i] = f.pending[i].shift(0, off);
        }
        return f.stretched(fixed, h, off, pending);
    }

    /** セルの断片の候補として次のフレームへ残すもの（中身の高さで整形した元の断片と、その他に使った断片）。 */
    private LayoutFragment[] cellSlots(int i, LayoutFragment placed) {
        LayoutFragment[] used = slots[i].used(natural[i]);
        if (placed == natural[i]) return used;
        int k = used == null ? 0 : used.length;
        LayoutFragment[] out = new LayoutFragment[k + 1];
        out[0] = natural[i];
        if (used != null) System.arraycopy(used, 0, out, 1, k);
        return out;
    }
}
