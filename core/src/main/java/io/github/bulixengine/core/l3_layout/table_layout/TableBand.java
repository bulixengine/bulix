package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.TableBoxes;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.Edges;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.Arrays;
import java.util.List;

/**
 * 表の行の帯の要約（BX-354。決定 DO）: 帯の行の箱だけから決まる格子の位置（{@code rowspan}・{@code colspan} を帯の中で解いた行と列）と、
 * 列幅への寄与（セルごとの最小・最大、1 列のセルの列ごとの最大・幅の指定・割合）。不変。
 *
 * <p>帯の要約は帯の断片（{@code FlowChunk#facts} の {@link Out}）に残り、次のフレームは同じ箱の塊の帯の要約を引き直さずに使う
 * （{@link #reusableFor}）。表の全体は帯の要約の足し合わせだけで列幅を決める（{@code TableColumns}。帯の数と列の数に比例し、行の数に
 * 比例しない）。枠線を重ねる表の寄与はセルの使う枠線（隣の帯の行で決まる）に依るので使い回さない。</p>
 */
public final class TableBand {
    /** 鍵: 帯の箱の塊（使い回さない帯は null。行の箱が、置かれた流れの書字方向を持つ）と、区切りの終わりで {@code rowspan} を切ったか。 */
    final BoxChunk source;
    final boolean clamped;
    final BoxNode[] rows;
    /** セルの箱と、格子の位置（4 個ずつ: 行〈帯の中〉・列・列の数・行の数）。表示の順（行の順、行の中は文書の順）。 */
    final BoxNode[] cells;
    final int[] at;
    /** 帯の列の数・帯の外まで延びる {@code rowspan} の届く行（{@code rows.length} を超えれば次の帯と合わせる。0 の rowspan は最大）。 */
    final int columns, reach;
    final boolean[] collapsedRows;
    /**
     * セルの寄与（border-box）と、1 列のセルの列ごとの最大・幅の指定（px）の有無・割合の最大（無ければ -1）。{@link #measured} で求めた要約だけが
     * 持つ（格子の位置だけの要約は null）。
     */
    final float[] cellMin, cellMax, colMin, colMax, colPercent;
    final boolean[] colSpecified;

    private TableBand(BoxChunk source, boolean clamped, BoxNode[] rows, BoxNode[] cells, int[] at, int columns, int reach,
                      boolean[] collapsedRows, float[] cellMin, float[] cellMax, float[] colMin, float[] colMax,
                      float[] colPercent, boolean[] colSpecified) {
        this.source = source;
        this.clamped = clamped;
        this.rows = rows;
        this.cells = cells;
        this.at = at;
        this.columns = columns;
        this.reach = reach;
        this.collapsedRows = collapsedRows;
        this.cellMin = cellMin;
        this.cellMax = cellMax;
        this.colMin = colMin;
        this.colMax = colMax;
        this.colPercent = colPercent;
        this.colSpecified = colSpecified;
    }

    /**
     * 列幅への寄与を求めた要約（内在サイズの 1 層メモから）。{@code borders} は枠線を重ねる表のセルの使う枠線（表示の順。分離した表は null）。
     */
    TableBand measured(Edges[] borders, LayoutSession s) {
        int n = cells.length;
        float[] cMin = new float[n], cMax = new float[n], kMin = new float[columns], kMax = new float[columns], kPct = new float[columns];
        boolean[] kSpec = new boolean[columns];
        Arrays.fill(kPct, -1f);
        for (int i = 0; i < n; i++) {
            contribute(i, borders != null ? borders[i] : null, cMin, cMax, s);
            if (colSpan(i) != 1) continue;
            int c = col(i);
            kMin[c] = Math.max(kMin[c], cMin[i]);
            kMax[c] = Math.max(kMax[c], cMax[i]);
            kSpec[c] |= !Float.isNaN(TableColumns.fixedWidth(cells[i].style, s));
            float p = TableColumns.percentWidth(cells[i].style, s);
            if (p >= 0) kPct[c] = Math.max(kPct[c], p);
        }
        return new TableBand(source, clamped, rows, cells, at, columns, reach, collapsedRows,
                cMin, cMax, kMin, kMax, kPct, kSpec);
    }

    int row(int i) { return at[i * 4]; }

    int col(int i) { return at[i * 4 + 1]; }

    int colSpan(int i) { return at[i * 4 + 2]; }

    int rowSpan(int i) { return at[i * 4 + 3]; }

    /** 帯の外へ延びる {@code rowspan} があり、次の帯と合わせて置き直すか。 */
    boolean spills() {
        return reach > rows.length;
    }

    /** 前回の帯の要約がこの帯にそのまま使えるか（同じ塊・切り方）。 */
    boolean reusableFor(BoxChunk c, boolean clamp) {
        return source != null && source == c && cellMin != null && clamped == clamp;
    }

    /**
     * 行 {@code rows} の帯の格子の位置（寄与は持たない。{@link #measured}）。{@code clamp} なら区切りの終わりの帯で、{@code rowspan} を帯の
     * 終わりで切る（0 は最後まで）。
     */
    static TableBand place(BoxChunk source, List<BoxNode> rows, boolean clamp) {
        int nr = rows.size();
        int count = 0;
        for (BoxNode r : rows) for (int i = 0, m = r.flow.size(); i < m; i++) if (r.flow.get(i).kind == BoxKind.TABLE_CELL) count++;
        BoxNode[] cells = new BoxNode[count];
        int[] at = new int[count * 4];
        boolean[][] occupied = new boolean[nr][];
        int k = 0, cols = 0, reach = 0;
        for (int r = 0; r < nr; r++) {
            BoxNode row = rows.get(r);
            int c = 0;
            for (int i = 0, m = row.flow.size(); i < m; i++) {
                BoxNode cell = row.flow.get(i);
                if (cell.kind != BoxKind.TABLE_CELL) continue;
                while (isOccupied(occupied, r, c)) c++;
                int colSpan = TableBoxes.colSpan(cell);
                int rowSpan = TableBoxes.rowSpan(cell);
                int wanted = rowSpan == 0 ? Integer.MAX_VALUE : r + rowSpan; // rowspan="0" は区切りの最後まで
                if (clamp && wanted > nr) rowSpan = nr - r;
                else reach = Math.max(reach, wanted);
                rowSpan = Math.max(1, Math.min(rowSpan == 0 ? nr - r : rowSpan, nr - r));
                for (int rr = r; rr < r + rowSpan; rr++) {
                    for (int cc = c; cc < c + colSpan; cc++) markOccupied(occupied, rr, cc);
                }
                cells[k] = cell;
                at[k * 4] = r;
                at[k * 4 + 1] = c;
                at[k * 4 + 2] = colSpan;
                at[k * 4 + 3] = rowSpan;
                k++;
                c += colSpan;
                cols = Math.max(cols, c);
            }
        }
        boolean[] collapsed = new boolean[nr];
        for (int r = 0; r < nr; r++) collapsed[r] = rows.get(r).style.inherited.visibility == Visibility.COLLAPSE;
        return new TableBand(source, clamp, rows.toArray(new BoxNode[0]), cells, at, cols, Math.max(reach, nr), collapsed,
                null, null, null, null, null, null);
    }

    /**
     * セル {@code i} の寄与（border-box。内在サイズの 1 層メモから）。枠線を重ねる表では、内容の内在サイズに含まれるスタイルの枠線を使う枠線へ
     * 差し替える。幅の指定（px）があれば最小・最大はそれを下回らない。
     */
    private void contribute(int i, Edges borders, float[] cellMin, float[] cellMax, LayoutSession s) {
        BoxNode cell = cells[i];
        BoxGeometry g = new BoxGeometry(cell.style, Float.NaN, s);
        MinMaxSizes mm = s.minMax(cell, MinMaxContext.NONE);
        float delta = borders == null ? 0 : borders.left() + borders.right() - g.bL - g.bR;
        float min = mm.min + delta, max = mm.max + delta;
        float spec = specifiedOuter(cell.style, borders, s);
        if (!Float.isNaN(spec)) {
            min = Math.max(min, spec);
            max = spec;
        }
        cellMin[i] = min;
        cellMax[i] = Math.max(min, max);
    }

    /** セルの px の {@code width} を border-box にした値（使う枠線 {@code borders} で。無ければ NaN）。 */
    static float specifiedOuter(Style cs, Edges borders, LayoutSession s) {
        float spec = TableColumns.fixedWidth(cs, s);
        if (Float.isNaN(spec)) return Float.NaN;
        BoxGeometry g = new BoxGeometry(cs, Float.NaN, s);
        float bl = borders != null ? borders.left() : g.bL, br = borders != null ? borders.right() : g.bR;
        float dec = g.pL + g.pR + bl + br;
        return cs.box.boxSizing == CssKeywords.BoxSizing.BORDER_BOX ? Math.max(spec, dec) : spec + dec;
    }

    private static boolean isOccupied(boolean[][] occupied, int r, int c) {
        boolean[] row = occupied[r];
        return row != null && c < row.length && row[c];
    }

    private static void markOccupied(boolean[][] occupied, int r, int c) {
        boolean[] row = occupied[r];
        if (row == null || c >= row.length) {
            row = row == null ? new boolean[Math.max(4, c + 1)] : Arrays.copyOf(row, Math.max(c + 1, row.length * 2));
            occupied[r] = row;
        }
        row[c] = true;
    }

    /**
     * 帯の外で決まる全体の結果（帯の断片の鍵の値。値等価）: 列の線の位置・間隔・行の横の位置と幅・向き・% の基準・表の高さが確定したか・
     * 枠線を重ねる表のセルの使う枠線・余った高さを配った行の高さ（配らなければ null）。
     *
     * <p>行の幅 {@code rowW} は、潰れた列（{@code visibility: collapse}）のある表では列の線の位置から決まらないので持つ。書字方向は入れない（BX-399E）:
     * 行の箱が置かれた流れの書字方向を持ち（{@code BoxNode} の文脈の符号）、帯は箱の塊を {@code ==} で比べる。</p>
     */
    public static final class Input {
        final float[] colX;
        final float hs, vs, x0, rowW, pct;
        final boolean rtl, definite;
        final Edges[] borders;
        final float[] heights;

        Input(float[] colX, float hs, float vs, float x0, float rowW, float pct, boolean rtl, boolean definite,
              Edges[] borders, float[] heights) {
            this.colX = colX;
            this.hs = hs;
            this.vs = vs;
            this.x0 = x0;
            this.rowW = rowW;
            this.pct = pct;
            this.rtl = rtl;
            this.definite = definite;
            this.borders = borders;
            this.heights = heights;
        }

        /** 帯ごとに違う欄（行の横の位置・使う枠線・配った行の高さ）を替えた値。 */
        Input with(float x, Edges[] b, float[] h) {
            return Float.compare(x, x0) == 0 && b == borders && h == heights ? this : new Input(colX, hs, vs, x, rowW, pct, rtl, definite, b, h);
        }

        /** 余った高さを配らない値として同じか（帯ごとに違う欄の高さを除く）。 */
        boolean sameBase(Input o) {
            return o != null && Float.compare(hs, o.hs) == 0 && Float.compare(vs, o.vs) == 0 && Float.compare(x0, o.x0) == 0
                    && Float.compare(rowW, o.rowW) == 0 && Float.compare(pct, o.pct) == 0 && rtl == o.rtl && definite == o.definite && Arrays.equals(colX, o.colX) && Arrays.equals(borders, o.borders);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            return o instanceof Input i && sameBase(i) && Arrays.equals(heights, i.heights);
        }

        @Override
        public int hashCode() {
            int h = Arrays.hashCode(colX);
            h = h * 31 + Float.hashCode(hs) * 7 + Float.hashCode(vs);
            h = h * 31 + Float.hashCode(x0) + Float.hashCode(rowW) * 3 + Float.hashCode(pct) * 5;
            h = h * 31 + (rtl ? 1 : 0) + (definite ? 2 : 0);
            return h * 31 + Arrays.hashCode(borders) + Arrays.hashCode(heights);
        }
    }

    /**
     * 帯の断片の要約（{@code FlowChunk#facts}）: 帯の要約と、配る前の行の高さ・配る前の帯の高さ（見える行の高さと後ろの間隔の和）・最初の
     * 見える行のベースライン（帯の上端から。無ければ NaN）・見える行の数。
     */
    record Out(TableBand band, float[] natural, float height, float baseline, int visible) { }
}
