package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

/**
 * 枠線を重ねる表（{@code border-collapse: collapse}。CSS 2.2 §17.6.2）。格子の辺ごとに、辺に接するセル・行・行グループ・列・列グループ・表の
 * 枠線から 1 本を選び（§17.6.2.1。{@link Grid}）、セルと表はその辺に沿った幅の最大の半分を使う枠線として持つ（M8-9 ④）。
 *
 * <p>選び方: {@code hidden} が 1 つでもあれば辺は無い。{@code none} は最も弱い。太い方が勝ち、同じ太さなら線種の順
 * （{@code double} &gt; {@code solid} &gt; {@code dashed} &gt; {@code dotted} &gt; {@code ridge} &gt; {@code outset} &gt; {@code groove} &gt;
 * {@code inset}）、同じ線種なら箱の種類の順（セル &gt; 行 &gt; 行グループ &gt; 列 &gt; 列グループ &gt; 表）、それも同じならインラインの始めの側・
 * ブロックの始めの側が勝つ。</p>
 *
 * <p>結果は値で返し、箱へ書き込まない。セルの分は {@link ConstraintSpace#borders} として整形に渡し、描く形（辺の位置・色・線種）は
 * {@link TableBorderPaint} が同じ規則で作る。</p>
 *
 * <p>何が壊れていたか: 以前は隣り合う 2 つのセル（の最初の行・列）と表だけを比べ、太さと {@code hidden} しか見ず、行・行グループ・列の枠線を
 * 重ねず、rtl の表でも左右を入れ替えなかった。描く側は各セルが自分の色と線種で半分の幅を描いていた。</p>
 */
public final class TableBorders {
    /** 使う枠線の幅（上・右・下・左。表の書字方向の辺で、左右は direction に依らない。px）。値等価。 */
    public record Edges(float top, float right, float bottom, float left) { }

    /** 箱の種類の強さ（§17.6.2.1 の 4）。 */
    private static final int CELL = 5, ROW = 4, ROW_GROUP = 3, COLUMN = 2, COLUMN_GROUP = 1, TABLE = 0;
    /** 方向の辺（ブロックの始め・インラインの終わり・ブロックの終わり・インラインの始め）。 */
    static final int BS = 0, IE = 1, BE = 2, IS = 3;

    private TableBorders() { }

    /** 枠線を重ねる（{@code border-collapse: collapse}）表か。 */
    public static boolean collapses(BoxNode table) {
        return table.kind.tableContainer() && table.style.inherited.borderCollapse == CssKeywords.BorderCollapse.COLLAPSE;
    }

    /** 枠線を重ねる表 {@code table} の使う枠線（描画の一時アダプタが読む。表の格子から求め直す）。 */
    public static Edges ofTable(BoxNode table, int wm, LayoutSession s) {
        return collapse(table, TableStructure.of(table), wm, s);
    }

    /** 格子の各セルに使う枠線を置き（{@link TableStructure.Cell#borders}）、表の使う枠線を返す。 */
    static Edges collapse(BoxNode table, TableStructure t, int wm, LayoutSession s) {
        boolean rtl = table.style.facts.rtl;
        int rows = t.rows.size(), cols = t.columnCount;
        if (rows == 0 || cols == 0) { // セルの無い表は自分の枠線の半分
            Style ts = table.style;
            return edges(width(ts, BS, wm, rtl, s), width(ts, IE, wm, rtl, s), width(ts, BE, wm, rtl, s), width(ts, IS, wm, rtl, s), rtl);
        }
        Grid g = resolve(table, t, wm, s);
        for (TableStructure.Cell c : t.cells) {
            float top = 0, bottom = 0, start = 0, end = 0;
            for (int k = c.col; k < c.col + c.colSpan && k < cols; k++) {
                top = Math.max(top, g.hW[g.h(c.row, k)]);
                bottom = Math.max(bottom, g.hW[g.h(Math.min(rows, c.row + c.rowSpan), k)]);
            }
            for (int r = c.row; r < c.row + c.rowSpan && r < rows; r++) {
                start = Math.max(start, g.vW[g.v(r, c.col)]);
                end = Math.max(end, g.vW[g.v(r, Math.min(cols, c.col + c.colSpan))]);
            }
            c.borders = edges(top, end, bottom, start, rtl);
        }
        float top = 0, bottom = 0, start = 0, end = 0;
        for (int k = 0; k < cols; k++) {
            top = Math.max(top, g.hW[g.h(0, k)]);
            bottom = Math.max(bottom, g.hW[g.h(rows, k)]);
        }
        for (int r = 0; r < rows; r++) {
            start = Math.max(start, g.vW[g.v(r, 0)]);
            end = Math.max(end, g.vW[g.v(r, cols)]);
        }
        return edges(top, end, bottom, start, rtl);
    }

    /** 方向の辺の幅から半分の使う枠線（左右は rtl なら始めが右）。 */
    private static Edges edges(float top, float end, float bottom, float start, boolean rtl) {
        return new Edges(LayoutUnit.snap(top / 2), LayoutUnit.snap((rtl ? start : end) / 2), LayoutUnit.snap(bottom / 2),
                LayoutUnit.snap((rtl ? end : start) / 2));
    }

    /**
     * 格子の辺ごとの勝った枠線。横の辺 {@link #h}（行の線 {@code r} = 0..rows の列 {@code c}）と縦の辺 {@link #v}（行 {@code r} の列の線
     * {@code c} = 0..cols）。辺が無い（span の中・{@code hidden}・全て {@code none}）なら幅 0 で線種は null。
     */
    static final class Grid {
        final int rows, cols;
        final float[] hW, vW;
        final BorderStyle[] hS, vS;
        /** 勝った枠線を持つ箱のスタイルと、その方向の辺（色を読む）。 */
        final Style[] hOwner, vOwner;
        final byte[] hSide, vSide;
        /** 強さの比較の作業域（種類）と、{@code hidden} で消えた辺。 */
        private final byte[] hRank, vRank;
        private final boolean[] hHidden, vHidden;

        Grid(int rows, int cols) {
            this.rows = rows;
            this.cols = cols;
            int nh = (rows + 1) * cols, nv = rows * (cols + 1);
            hW = new float[nh];
            vW = new float[nv];
            hS = new BorderStyle[nh];
            vS = new BorderStyle[nv];
            hOwner = new Style[nh];
            vOwner = new Style[nv];
            hSide = new byte[nh];
            vSide = new byte[nv];
            hRank = new byte[nh];
            vRank = new byte[nv];
            hHidden = new boolean[nh];
            vHidden = new boolean[nv];
        }

        int h(int r, int c) { return r * cols + c; }

        int v(int r, int c) { return r * (cols + 1) + c; }
    }

    /** 表 {@code table}（格子 {@code t}）の辺ごとの勝った枠線を選ぶ。 */
    static Grid resolve(BoxNode table, TableStructure t, int wm, LayoutSession s) {
        int rows = t.rows.size(), cols = t.columnCount;
        boolean rtl = table.style.facts.rtl;
        Grid g = new Grid(rows, cols);
        TableStructure.Cell[][] at = new TableStructure.Cell[rows][cols];
        for (TableStructure.Cell c : t.cells) {
            for (int r = c.row; r < c.row + c.rowSpan && r < rows; r++)
                for (int k = c.col; k < c.col + c.colSpan && k < cols; k++) at[r][k] = c;
        }
        Style ts = table.style;
        Candidates in = new Candidates(g, wm, rtl, s);
        for (int r = 0; r <= rows; r++) { // 横の辺: 上の側を先に（同じ種類なら上が勝つ）
            for (int c = 0; c < cols; c++) {
                TableStructure.Cell above = r > 0 ? at[r - 1][c] : null, below = r < rows ? at[r][c] : null;
                if (above != null && above == below) continue; // rowspan の中
                int e = g.h(r, c);
                in.horizontal(e);
                if (above != null) in.offer(above.box.style, BE, CELL);
                if (r > 0) {
                    in.offer(t.rows.get(r - 1).style, BE, ROW);
                    BoxNode grp = t.rowGroupOf.get(r - 1);
                    if (grp != null && (r == rows || t.rowGroupOf.get(r) != grp)) in.offer(grp.style, BE, ROW_GROUP);
                }
                if (below != null) in.offer(below.box.style, BS, CELL);
                if (r < rows) {
                    in.offer(t.rows.get(r).style, BS, ROW);
                    BoxNode grp = t.rowGroupOf.get(r);
                    if (grp != null && (r == 0 || t.rowGroupOf.get(r - 1) != grp)) in.offer(grp.style, BS, ROW_GROUP);
                }
                if (r == 0 || r == rows) {
                    int side = r == 0 ? BS : BE;
                    BoxNode col = column(t, c);
                    if (col != null) in.offer(col.style, side, COLUMN);
                    BoxNode cg = c < t.columnGroupOf.size() ? t.columnGroupOf.get(c) : null;
                    if (cg != null) in.offer(cg.style, side, COLUMN_GROUP);
                    in.offer(ts, side, TABLE);
                }
            }
        }
        for (int r = 0; r < rows; r++) { // 縦の辺: インラインの始めの側を先に
            for (int c = 0; c <= cols; c++) {
                TableStructure.Cell before = c > 0 ? at[r][c - 1] : null, after = c < cols ? at[r][c] : null;
                if (before != null && before == after) continue; // colspan の中
                int e = g.v(r, c);
                in.vertical(e);
                if (before != null) in.offer(before.box.style, IE, CELL);
                if (c > 0) {
                    BoxNode col = column(t, c - 1);
                    if (col != null) in.offer(col.style, IE, COLUMN);
                    BoxNode cg = groupOf(t, c - 1);
                    if (cg != null && (c == cols || groupOf(t, c) != cg)) in.offer(cg.style, IE, COLUMN_GROUP);
                }
                if (after != null) in.offer(after.box.style, IS, CELL);
                if (c < cols) {
                    BoxNode col = column(t, c);
                    if (col != null) in.offer(col.style, IS, COLUMN);
                    BoxNode cg = groupOf(t, c);
                    if (cg != null && (c == 0 || groupOf(t, c - 1) != cg)) in.offer(cg.style, IS, COLUMN_GROUP);
                }
                if (c == 0 || c == cols) {
                    int side = c == 0 ? IS : IE;
                    BoxNode row = t.rows.get(r), grp = t.rowGroupOf.get(r);
                    in.offer(row.style, side, ROW);
                    if (grp != null) in.offer(grp.style, side, ROW_GROUP);
                    in.offer(ts, side, TABLE);
                }
            }
        }
        return g;
    }

    /** 列 {@code c} の列の箱（列を持たない列グループの列・列の無い位置は null）。 */
    private static BoxNode column(TableStructure t, int c) {
        if (c >= t.columns.size()) return null;
        BoxNode col = t.columns.get(c);
        return TableStructure.isColumnGroup(col) ? null : col;
    }

    private static BoxNode groupOf(TableStructure t, int c) {
        return c < t.columnGroupOf.size() ? t.columnGroupOf.get(c) : null;
    }

    /** 1 本の辺へ候補を順に出し、強い方を残す作業域。 */
    private static final class Candidates {
        private final Grid g;
        private final int wm;
        private final boolean rtl;
        private final LayoutSession s;
        private boolean horizontal;
        private int e;

        Candidates(Grid g, int wm, boolean rtl, LayoutSession s) {
            this.g = g;
            this.wm = wm;
            this.rtl = rtl;
            this.s = s;
        }

        void horizontal(int e) {
            this.horizontal = true;
            this.e = e;
        }

        void vertical(int e) {
            this.horizontal = false;
            this.e = e;
        }

        /** 箱のスタイル {@code st} の方向の辺 {@code side}（種類 {@code rank}）を候補に出す。先に出した同じ強さの候補が勝つ。 */
        void offer(Style st, int side, int rank) {
            boolean[] hidden = horizontal ? g.hHidden : g.vHidden;
            if (hidden[e]) return;
            BorderStyle bs = LogicalBox.borderStyle(st, logical(side, rtl), wm);
            float[] w = horizontal ? g.hW : g.vW;
            BorderStyle[] styles = horizontal ? g.hS : g.vS;
            if (bs == BorderStyle.HIDDEN) { // hidden は全てに勝ち、辺を消す
                hidden[e] = true;
                w[e] = 0;
                styles[e] = null;
                (horizontal ? g.hOwner : g.vOwner)[e] = null;
                return;
            }
            if (bs == null || bs == BorderStyle.NONE) return;
            float width = Math.max(0, BoxGeometry.len(st, LogicalBox.borderWidth(st, logical(side, rtl), wm), 0, s));
            BorderStyle cur = styles[e];
            byte[] ranks = horizontal ? g.hRank : g.vRank;
            if (cur != null) {
                if (width < w[e]) return;
                if (width == w[e]) {
                    int a = strength(bs), b = strength(cur);
                    if (a < b || a == b && rank <= ranks[e]) return;
                }
            }
            w[e] = width;
            styles[e] = bs;
            ranks[e] = (byte) rank;
            (horizontal ? g.hOwner : g.vOwner)[e] = st;
            (horizontal ? g.hSide : g.vSide)[e] = (byte) side;
        }
    }

    /** 方向の辺を {@link LogicalBox} の辺へ（rtl ならインラインの始めは右）。 */
    static int logical(int side, boolean rtl) {
        if (!rtl) return side;
        return side == IS ? IE : side == IE ? IS : side;
    }

    /** 線種の強さ（§17.6.2.1 の 3）。 */
    private static int strength(BorderStyle s) {
        return switch (s) {
            case DOUBLE -> 8;
            case SOLID -> 7;
            case DASHED -> 6;
            case DOTTED -> 5;
            case RIDGE -> 4;
            case OUTSET -> 3;
            case GROOVE -> 2;
            case INSET -> 1;
            default -> 0;
        };
    }

    /** 箱 {@code st} の方向の辺 {@code side} の枠線の幅（{@code border-style} が none / hidden なら 0）。 */
    private static float width(Style st, int side, int wm, boolean rtl, LayoutSession s) {
        BorderStyle bs = LogicalBox.borderStyle(st, logical(side, rtl), wm);
        if (bs == null || bs == BorderStyle.NONE || bs == BorderStyle.HIDDEN) return 0;
        return Math.max(0, BoxGeometry.len(st, LogicalBox.borderWidth(st, logical(side, rtl), wm), 0, s));
    }
}
