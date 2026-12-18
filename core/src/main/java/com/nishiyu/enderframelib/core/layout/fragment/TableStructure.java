package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.model.Visibility;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * 表の格子の全体（Engine v3 M2b-4・M8-22。CSS 2.2 §17.2・§17.5）。行の帯（{@link TableBand}）の格子の位置を表示の順につないだ、キャプション・
 * 列・行（{@code thead} の行が先頭、{@code tfoot} の行が末尾）・セルの格子の位置。枠線を重ねる表（{@link TableBorders}）と描く形
 * （{@link TableBorderPaint}）が読む。1 回の整形・描画の間だけの作業域で、断片には残さない。
 *
 * <p>帯への切り方は {@link #slices} の 1 つだけで、整形（{@link TableFlow}）と描画が同じ格子を見る。</p>
 */
final class TableStructure {
    /** 格子に置いたセル 1 つ。 */
    static final class Cell {
        final BoxNode box;
        final int row, col, colSpan, rowSpan;
        /** 枠線を重ねる表なら表が決めた使う枠線（{@link TableBorders}。分離した表は null）。 */
        TableBorders.Edges borders;

        Cell(BoxNode box, int row, int col, int colSpan, int rowSpan) {
            this.box = box;
            this.row = row;
            this.col = col;
            this.colSpan = colSpan;
            this.rowSpan = rowSpan;
        }
    }

    /**
     * 行の帯を {@code rowspan} が帯の外へまたがないように切った 1 片: 区切りの番号・鍵の塊（帯が 1 つの塊の行の全部でなければ null）・格子の位置。
     */
    record RowBand(int segment, BoxChunk source, TableBand band) { }

    final List<BoxNode> captions;
    final List<BoxNode> columns;
    final List<BoxNode> columnGroupOf;
    final List<BoxNode> groups;
    /** 行（表示の順）と、それぞれの行グループ（表の直下の行は null）。 */
    final List<BoxNode> rows = new ArrayList<>();
    final List<BoxNode> rowGroupOf = new ArrayList<>();
    final List<Cell> cells = new ArrayList<>();
    int columnCount;
    boolean[] collapsedRows, collapsedColumns;

    private TableStructure(TableRows parts) {
        captions = parts.captions;
        columns = parts.columns;
        columnGroupOf = parts.columnGroupOf;
        groups = parts.groups;
    }

    static TableStructure of(BoxNode table) {
        TableRows parts = TableRows.of(table);
        return of(parts, slices(parts, (b, clamp) -> null));
    }

    /** 部品 {@code parts} と帯 {@code slices} をつないだ格子（セルの並びは帯の表示の順）。 */
    static TableStructure of(TableRows parts, List<RowBand> slices) {
        TableStructure t = new TableStructure(parts);
        int cols = 0;
        for (RowBand sl : slices) {
            TableBand b = sl.band;
            BoxNode group = parts.segments.get(sl.segment).group();
            int base = t.rows.size();
            for (BoxNode r : b.rows) {
                t.rows.add(r);
                t.rowGroupOf.add(group);
            }
            for (int i = 0; i < b.cells.length; i++) t.cells.add(new Cell(b.cells[i], base + b.row(i), b.col(i), b.colSpan(i), b.rowSpan(i)));
            cols = Math.max(cols, b.columns);
        }
        t.columnCount = Math.max(cols, t.columns.size());
        t.collapsedRows = new boolean[t.rows.size()];
        for (int r = 0; r < t.rows.size(); r++) t.collapsedRows[r] = collapsed(t.rows.get(r));
        t.collapsedColumns = new boolean[t.columnCount];
        for (int c = 0; c < t.columns.size() && c < t.columnCount; c++) t.collapsedColumns[c] = collapsed(t.columns.get(c));
        return t;
    }

    /**
     * 行の区切りごとに帯を並べる。帯の格子の位置は {@code prior}（前回の要約。無ければ null）か、塊の行から置き直したもの。{@code rowspan} が
     * 帯の外へ届く帯は次の帯と合わせて置き直し（鍵の塊を持たない）、区切りの最後の帯は {@code rowspan} を切る（CSS Tables 3: 行グループの外へ
     * またがない）。
     */
    static List<RowBand> slices(TableRows parts, BiFunction<TableRows.Band, Boolean, TableBand> prior) {
        List<RowBand> out = new ArrayList<>();
        List<BoxNode> rows = new ArrayList<>();
        for (int si = 0; si < parts.segments.size(); si++) {
            List<TableRows.Band> bands = parts.segments.get(si).bands();
            int b = 0, nb = bands.size();
            while (b < nb) {
                TableRows.Band band = bands.get(b);
                boolean last = b == nb - 1;
                TableBand tb = prior.apply(band, last);
                if (tb == null) {
                    rows.clear();
                    band.rows(rows);
                    tb = TableBand.place(band.reusable() ? band.chunk() : null, rows, last);
                }
                int e = b + 1;
                if (tb.spills()) { // 帯の外へ届く rowspan: 次の帯と合わせて置き直す
                    rows.clear();
                    band.rows(rows);
                    do {
                        bands.get(e).rows(rows);
                        e++;
                        tb = TableBand.place(null, rows, e == nb);
                    } while (tb.spills() && e < nb);
                }
                out.add(new RowBand(si, tb.source, tb));
                b = e;
            }
        }
        return out;
    }

    private static boolean collapsed(BoxNode b) {
        return b.style.inherited.visibility == Visibility.COLLAPSE;
    }
}
