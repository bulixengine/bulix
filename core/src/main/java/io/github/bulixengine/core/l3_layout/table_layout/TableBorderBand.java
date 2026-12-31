package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.constraint_space.Edges;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import java.util.Arrays;

/**
 * 枠線を重ねる表の行の帯 1 つの、格子の辺ごとに勝った枠線（CSS 2.2 §17.6.2.1。BX-355）と、そこから決まるセルの使う枠線。不変。
 *
 * <p>帯の辺は、帯の行の上の横の辺・帯の下の端の横の辺（次の帯の上の端と同じ辺）・帯の行の縦の辺。帯の外から要るのは、隣の帯の端の行
 * （{@link Row}）と、表の全体で 1 つの値（{@link Frame}）だけなので、鍵は {@code (帯の箱の塊 ==, 切り方, Key)}。鍵が同じ帯は前のフレームの物を
 * 使い回す（{@link TableBorders#bands}）。</p>
 *
 * <p>何が遅かったか: 以前は表の全体の格子で辺を選び、2,000 行の表の 1 行のホバーが、全ての行の辺を作り直した（BX-355）。</p>
 */
public final class TableBorderBand {
    /** 箱の種類の強さ（§17.6.2.1 の 4）。 */
    private static final int CELL = 5, ROW = 4, ROW_GROUP = 3, COLUMN = 2, COLUMN_GROUP = 1, TABLE = 0;
    /** 方向の辺（ブロックの始め・インラインの終わり・ブロックの終わり・インラインの始め）。 */
    static final int BS = 0, IE = 1, BE = 2, IS = 3;

    /**
     * 表の全体で 1 つの値: 表のスタイル（direction を含む）・列ごとの列と列グループのスタイル（無い列は null）・列グループの番号（同じスタイルの
     * 隣の列グループと分ける）・書字方向。{@link #of} だけが欄を比べ、同じなら前回の物を返す。ほかの所は {@code ==} で比べる。
     */
    static final class Frame {
        final Style table;
        final Style[] columns, columnGroups;
        final int[] groupAt;
        final int wm;

        private Frame(Style table, Style[] columns, Style[] columnGroups, int[] groupAt, int wm) {
            this.table = table;
            this.columns = columns;
            this.columnGroups = columnGroups;
            this.groupAt = groupAt;
            this.wm = wm;
        }

        static Frame of(BoxNode table, TableRows parts, int cols, int wm, Frame prior) {
            Style[] cs = new Style[cols], gs = new Style[cols];
            int[] at = new int[cols];
            BoxNode last = null;
            for (int c = 0, k = 0; c < cols; c++) {
                BoxNode col = c < parts.columns.size() ? parts.columns.get(c) : null, g = c < parts.columnGroupOf.size() ? parts.columnGroupOf.get(c) : null;
                if (col != null && !TableRows.isColumnGroup(col)) cs[c] = col.style; // 列を持たない列グループの列は、グループだけ
                if (g != null) gs[c] = g.style;
                if (g != last) k++;
                at[c] = k;
                last = g;
            }
            if (prior != null && prior.table == table.style && prior.wm == wm && sameRefs(prior.columns, cs)
                    && sameRefs(prior.columnGroups, gs) && Arrays.equals(prior.groupAt, at)) return prior;
            return new Frame(table.style, cs, gs, at, wm);
        }

        int cols() { return columns.length; }

        boolean rtl() { return table.facts.rtl; }

        private static boolean sameRefs(Style[] a, Style[] b) {
            if (a.length != b.length) return false;
            for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return false;
            return true;
        }
    }

    /** 帯の端の行: 行のスタイルと、列ごとに行を覆うセルのスタイル（無い列は null）。 */
    static final class Row {
        final Style row;
        final Style[] cells;

        private Row(Style row, Style[] cells) {
            this.row = row;
            this.cells = cells;
        }

        /** 帯 {@code b} の行 {@code r}。 */
        static Row of(TableBand b, int r) {
            Style[] cells = new Style[b.columns];
            for (int i = 0; i < b.cells.length; i++) {
                if (b.row(i) > r) break;
                if (b.row(i) + b.rowSpan(i) <= r) continue;
                Arrays.fill(cells, b.col(i), Math.min(b.columns, b.col(i) + b.colSpan(i)), b.cells[i].style);
            }
            return new Row(b.rows[r].style, cells);
        }

        Style cell(int c) { return c < cells.length ? cells[c] : null; }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Row o && row.equals(o.row) && Arrays.equals(cells, o.cells);
        }

        @Override
        public int hashCode() { return 31 * row.hashCode() + Arrays.hashCode(cells); }
    }

    /** 隣の帯の端の行と、その行グループのスタイル（表の直下の行は null）。{@code other} は、この帯と違う行グループか。 */
    record Neighbor(Row row, Style group, boolean other) { }

    /** 帯の塊と切り方のほかの鍵: 表の全体の値（{@code ==}）・帯の行グループのスタイル（表の直下の行は null）・隣の帯の端の行（表の端なら null）。 */
    record Key(Frame frame, Style group, Neighbor above, Neighbor below) { }

    /** 帯の格子の位置（鍵の塊と切り方を持つ）。 */
    final TableBand band;
    final Key key;
    final Frame frame;
    /** 帯の最初と最後の行（隣の帯の {@link Neighbor} になる）。 */
    final Row top, bottom;

    /**
     * 辺ごとの勝った枠線の幅・線種（{@link BorderStyle} の序数 + 1。辺が無ければ 0）・方向の辺・持ち主のスタイル。横の辺
     * {@link #h}（{@code r} = 0..行の数）の後に縦の辺 {@link #v}（{@code c} = 0..列の数）を並べる。
     */
    final float[] widths;
    final byte[] styles, sides;
    private final Style[] owners;
    /** セルの使う枠線（表の書字方向の辺。左右は {@code direction} に依らない）。帯のセルの順。 */
    final Edges[] cells;
    /** 表の外枠に加わる辺の幅の最大: 帯の上の端・下の端・インラインの始めと終わりの端。 */
    final float topMax, bottomMax, startMax, endMax;

    /** 帯の辺を選ぶ。{@code prior} は同じ塊の前の帯（無ければ null。使う枠線が同じなら、その配列を使う）。 */
    TableBorderBand(TableBand band, Key key, Row top, Row bottom, TableBorderBand prior) {
        this.band = band;
        this.key = key;
        this.frame = key.frame;
        this.top = top;
        this.bottom = bottom;
        int rows = band.rows.length, cols = frame.cols(), n = (rows + 1) * cols + rows * (cols + 1);
        widths = new float[n];
        styles = new byte[n];
        sides = new byte[n];
        owners = new Style[n];
        int[] at = new int[rows * cols];
        Arrays.fill(at, -1);
        for (int i = 0; i < band.cells.length; i++) {
            for (int r = band.row(i), re = Math.min(rows, r + band.rowSpan(i)); r < re; r++)
                Arrays.fill(at, r * cols + band.col(i), r * cols + Math.min(cols, band.col(i) + band.colSpan(i)), i);
        }
        Contest in = new Contest();
        for (int r = 0; r <= rows; r++) for (int c = 0; c < cols; c++) horizontal(in, at, r, c);
        for (int r = 0; r < rows; r++) for (int c = 0; c <= cols; c++) vertical(in, at, r, c);
        Edges[] es = cellEdges();
        cells = prior != null && Arrays.equals(prior.cells, es) ? prior.cells : es;
        topMax = max(h(0, 0), cols, 1);
        bottomMax = max(h(rows, 0), cols, 1);
        startMax = max(v(0, 0), rows, cols + 1);
        endMax = max(v(0, cols), rows, cols + 1);
    }

    /** 塊 {@code source} の行を、この切り方で置いた帯か（格子の位置をそのまま使える。{@link #key} も同じなら帯ごと使える）。 */
    boolean placedAs(BoxChunk source, boolean clamped) {
        return source != null && band.source == source && band.clamped == clamped;
    }

    public int rows() { return band.rows.length; }

    public int cols() { return frame.cols(); }

    /** 辺の数（{@link #h} と {@link #v} の番号の範囲）。 */
    public int edges() { return widths.length; }

    /** 行の線 {@code r}（0 が帯の上の端）の列 {@code c} の横の辺。 */
    public int h(int r, int c) { return r * frame.cols() + c; }

    /** 行 {@code r} の、列の線 {@code c} の縦の辺。 */
    public int v(int r, int c) { return (band.rows.length + 1) * frame.cols() + r * (frame.cols() + 1) + c; }

    public float width(int e) { return widths[e]; }

    /** 辺の線種（辺が無ければ null）。 */
    public BorderStyle style(int e) { return styles[e] == 0 ? null : BorderStyle.values()[styles[e] - 1]; }

    /** 勝った枠線を持つ箱のスタイル（色と見えるかを読む。辺が無ければ null）。 */
    public Style owner(int e) { return owners[e]; }

    /** 勝った枠線の辺（0 = 上・1 = 右・2 = 下・3 = 左。表の書字方向の論理の辺で、左右は direction を解いた後）。 */
    public int side(int e) { return TableBorders.logical(sides[e], frame.rtl()); }

    /** 辺の幅と、勝った枠線の辺が同じか（線種と色は描く側が比べる）。 */
    public boolean sameEdges(TableBorderBand o) {
        return this == o || frame.cols() == o.frame.cols() && frame.rtl() == o.frame.rtl() && Arrays.equals(widths, o.widths) && Arrays.equals(sides, o.sides);
    }

    private float max(int from, int n, int step) {
        float m = 0;
        for (int i = 0, e = from; i < n; i++, e += step) m = Math.max(m, widths[e]);
        return m;
    }

    /** 横の辺: 上の側を先に（同じ種類なら上が勝つ）。 */
    private void horizontal(Contest in, int[] at, int r, int c) {
        int rows = band.rows.length, cols = frame.cols();
        int up = r > 0 ? at[(r - 1) * cols + c] : -1, down = r < rows ? at[r * cols + c] : -1;
        if (up >= 0 && up == down) return; // rowspan の中
        Neighbor a = r == 0 ? key.above : null, b = r == rows ? key.below : null;
        boolean first = r == 0 && a == null, last = r == rows && b == null;
        boolean split = first || last || a != null && a.other || b != null && b.other; // 行グループの端
        in.edge(h(r, c));
        in.offer(up >= 0 ? band.cells[up].style : a != null ? a.row.cell(c) : null, BE, CELL);
        in.offer(r > 0 ? band.rows[r - 1].style : a != null ? a.row.row : null, BE, ROW);
        if (split && !first) in.offer(r > 0 ? key.group : a.group, BE, ROW_GROUP);
        in.offer(down >= 0 ? band.cells[down].style : b != null ? b.row.cell(c) : null, BS, CELL);
        in.offer(r < rows ? band.rows[r].style : b != null ? b.row.row : null, BS, ROW);
        if (split && !last) in.offer(r < rows ? key.group : b.group, BS, ROW_GROUP);
        if (first) outer(in, c, BS);
        if (last) outer(in, c, BE);
    }

    private void outer(Contest in, int c, int side) {
        in.offer(frame.columns[c], side, COLUMN);
        in.offer(frame.columnGroups[c], side, COLUMN_GROUP);
        in.offer(frame.table, side, TABLE);
    }

    /** 縦の辺: インラインの始めの側を先に。 */
    private void vertical(Contest in, int[] at, int r, int c) {
        int cols = frame.cols(), before = c > 0 ? at[r * cols + c - 1] : -1, after = c < cols ? at[r * cols + c] : -1;
        if (before >= 0 && before == after) return; // colspan の中
        boolean split = c == 0 || c == cols || frame.groupAt[c - 1] != frame.groupAt[c]; // 列グループの端
        in.edge(v(r, c));
        if (before >= 0) in.offer(band.cells[before].style, IE, CELL);
        if (c > 0) {
            in.offer(frame.columns[c - 1], IE, COLUMN);
            if (split) in.offer(frame.columnGroups[c - 1], IE, COLUMN_GROUP);
        }
        if (after >= 0) in.offer(band.cells[after].style, IS, CELL);
        if (c < cols) {
            in.offer(frame.columns[c], IS, COLUMN);
            if (split) in.offer(frame.columnGroups[c], IS, COLUMN_GROUP);
        }
        if (c == 0) row(in, r, IS);
        if (c == cols) row(in, r, IE);
    }

    private void row(Contest in, int r, int side) {
        in.offer(band.rows[r].style, side, ROW);
        in.offer(key.group, side, ROW_GROUP);
        in.offer(frame.table, side, TABLE);
    }

    /** セルごとの、辺に沿った幅の最大の半分。 */
    private Edges[] cellEdges() {
        int rows = band.rows.length, cols = frame.cols();
        Edges[] out = new Edges[band.cells.length];
        for (int i = 0; i < out.length; i++) {
            int row = band.row(i), col = band.col(i), rowEnd = Math.min(rows, row + band.rowSpan(i)), colEnd = Math.min(cols, col + band.colSpan(i));
            out[i] = halves(max(h(row, col), colEnd - col, 1), max(v(row, colEnd), rowEnd - row, cols + 1), max(h(rowEnd, col), colEnd - col, 1),
                    max(v(row, col), rowEnd - row, cols + 1), frame.rtl());
        }
        return out;
    }

    /** 方向の辺の幅から半分の使う枠線（左右は rtl なら始めが右）。 */
    static Edges halves(float top, float end, float bottom, float start, boolean rtl) {
        return Edges.of(LayoutUnit.snap(top / 2), LayoutUnit.snap((rtl ? start : end) / 2), LayoutUnit.snap(bottom / 2),
                LayoutUnit.snap((rtl ? end : start) / 2));
    }

    /** 1 本の辺へ候補を順に出し、強い方を残す作業域。 */
    private final class Contest {
        private int e, rank;
        private boolean hidden;

        void edge(int e) {
            this.e = e;
            rank = 0;
            hidden = false;
        }

        /** 箱のスタイル {@code st}（無ければ null）の方向の辺 {@code side}（種類 {@code kind}）を候補に出す。先に出した同じ強さの候補が勝つ。 */
        void offer(Style st, int side, int kind) {
            if (st == null || hidden) return;
            int logical = TableBorders.logical(side, frame.rtl());
            BorderStyle bs = LogicalBox.borderStyle(st, logical, frame.wm);
            if (bs == BorderStyle.HIDDEN) { // hidden は全てに勝ち、辺を消す
                hidden = true;
                widths[e] = 0;
                styles[e] = 0;
                owners[e] = null;
                sides[e] = 0;
                return;
            }
            if (bs == null || bs == BorderStyle.NONE) return;
            float width = TableBorders.width(st, logical, frame.wm);
            if (styles[e] != 0) {
                if (width < widths[e]) return;
                if (width == widths[e]) {
                    int a = TableBorders.strength(bs), b = TableBorders.strength(BorderStyle.values()[styles[e] - 1]);
                    if (a < b || a == b && kind <= rank) return;
                }
            }
            widths[e] = width;
            styles[e] = (byte) (bs.ordinal() + 1);
            rank = kind;
            owners[e] = st;
            sides[e] = (byte) side;
        }
    }
}
