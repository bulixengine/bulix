package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 枠線を重ねる表の描く形（BX-310 ④。CSS 2.2 §17.6.2）: 行の帯ごとに勝った枠線（{@link TableBorderBand}）と、格子の線の位置（表の内容ボックスの
 * 論理の座標）。不変。表の層が子のブロックの段（セルの背景）の後、行の中身の前に描く（セルと表は自分の枠線を描かない）。
 *
 * <p>整形（{@link TableFlow}）が作って表の断片の最初の塊の要約に残し、描く側は、描く値だけが変わった帯の辺を最新の箱で選び直す
 * （{@link #of}）。帯の行の位置は帯の断片の配列をそのまま指すので、作る費用は帯の数と列の数で、行の数に比例しない（BX-355。以前は描く側が
 * 全ての行とセルの位置を集め直していた）。物理の枠への写しと色は描画の出口（{@code CollapsedBorders}）が行う（決定 DA）。</p>
 *
 * <p>LIMITATION(制約): 段組で切った表では、位置の分かる行・セルの断片の無い線を隣の線から等分で補う。辺の交わる角は横の片を縦の辺の半分まで
 * 伸ばして埋め、角の勝ちは比べない（後から描く横の片が上に乗る）。</p>
 */
public final class TableBorderPaint {
    /** 行のある帯（表示の順）。1 つ以上。 */
    final TableBorderBand[] bands;
    /** 列の線（インラインの軸。rtl なら列の始めは右）。 */
    private final float[] colLine;
    /** 帯の上の端（末尾は最後の帯の下の端）と、帯の上の端からの行の上の端。 */
    private final float[] top;
    private final float[][] rowY;

    private TableBorderPaint(TableBorderBand[] bands, float[] colLine, float[] top, float[][] rowY) {
        this.bands = bands;
        this.colLine = colLine;
        this.top = top;
        this.rowY = rowY;
    }

    /**
     * 整形した表の描く形。{@code chunks}・{@code y} は表示の順の帯の断片と上の端（行の無い帯を含む）、{@code in} は帯の全体の結果。行の無い表は null。
     */
    static TableBorderPaint laid(TableBorderBand[] bands, FlowChunk[] chunks, float[] y, TableBand.Input in) {
        int n = bands.length;
        if (n == 0) return null;
        float[] colLine = new float[bands[0].cols() + 1], top = new float[n + 1];
        for (int c = 0; c < colLine.length; c++) colLine[c] = in.rtl ? in.rowW - in.colX[c] : in.colX[c];
        float[][] rowY = new float[n][];
        for (int i = 0, k = 0; i < chunks.length; i++) {
            if (chunks[i].frags.length == 0) continue;
            rowY[k] = chunks[i].y;
            top[k++] = y[i];
            top[k] = y[i] + chunks[i].height;
        }
        return new TableBorderPaint(bands, colLine, top, rowY);
    }

    /**
     * 表の断片 {@code f}（整形した側）と最新の表の箱 {@code latest} の描く形。辺が無ければ null。{@code prior} は前の描く形（無ければ null）で、
     * 最新の箱の帯の辺を引く。
     */
    public static TableBorderPaint of(LayoutFragment f, BoxNode latest, TableBorderPaint prior) {
        if (f.flow == null) return null;
        TableBorderPaint laid = f.flow.chunks[0].facts instanceof TableBorderPaint p ? p : cut(f, prior);
        if (laid == null || latest == f.box) return laid;
        TableBorderBand[] bands = bands(latest, f.space.writingMode, prior != null ? prior.bands : laid.bands);
        if (bands.length != laid.bands.length || bands[0].cols() != laid.bands[0].cols()) return laid; // 整形した側と形が違う
        for (int i = 0; i < bands.length; i++) if (bands[i].rows() != laid.bands[i].rows()) return laid;
        return new TableBorderPaint(bands, laid.colLine, laid.top, laid.rowY);
    }

    private static TableBorderBand[] bands(BoxNode table, int wm, TableBorderBand[] prior) {
        TableRows parts = TableRows.of(table);
        List<TableStructure.RowBand> slices = TableStructure.slices(parts, new TableBorders.Finder(prior)::placed);
        return TableBorders.bands(table, parts, slices, wm, prior);
    }

    public int bandCount() { return bands.length; }

    public TableBorderBand band(int b) { return bands[b]; }

    /** 列の線 {@code c} の位置。 */
    public float column(int c) { return colLine[c]; }

    /** 帯 {@code b} の行の線 {@code r} の位置（行の数なら次の帯の上の端）。 */
    public float row(int b, int r) { return r < rowY[b].length ? top[b] + rowY[b][r] : top[b + 1]; }

    /** 列の線の位置が {@code o} と同じか。 */
    public boolean sameColumns(TableBorderPaint o) { return colLine == o.colLine || Arrays.equals(colLine, o.colLine); }

    /** 帯 {@code b} の行の線の位置が {@code o} と同じか。 */
    public boolean sameRows(int b, TableBorderPaint o) {
        return top[b] == o.top[b] && top[b + 1] == o.top[b + 1] && (rowY[b] == o.rowY[b] || Arrays.equals(rowY[b], o.rowY[b]));
    }

    /** 段組で切った表（帯の要約を持たない断片）の描く形: 線の位置を、この断片にある行とセルの断片から読む。読めなければ null。 */
    private static TableBorderPaint cut(LayoutFragment f, TableBorderPaint prior) {
        TableBorderBand[] bands = bands(f.box, f.space.writingMode, prior != null ? prior.bands : TableBorders.NONE);
        if (bands.length == 0) return null;
        Map<BoxNode, float[]> at = new IdentityHashMap<>();
        f.flow.forEach((child, x, y) -> place(child, x, y, at));
        boolean rtl = bands[0].frame.rtl();
        int n = bands.length, rows = 0, cols = bands[0].cols();
        for (TableBorderBand b : bands) rows += b.rows();
        float[] rowLine = new float[rows + 1], colLine = new float[cols + 1];
        Arrays.fill(rowLine, Float.NaN);
        Arrays.fill(colLine, Float.NaN);
        int line = 0;
        for (TableBorderBand b : bands) {
            for (BoxNode row : b.band.rows) {
                float[] p = at.get(row);
                if (p != null) {
                    rowLine[line] = p[1];
                    rowLine[line + 1] = p[1] + p[3];
                }
                line++;
            }
            for (int i = 0; i < b.band.cells.length; i++) {
                float[] p = at.get(b.band.cells[i]);
                if (p == null) continue;
                int end = Math.min(cols, b.band.col(i) + b.band.colSpan(i));
                colLine[b.band.col(i)] = rtl ? p[0] + p[2] : p[0];
                if (Float.isNaN(colLine[end])) colLine[end] = rtl ? p[0] : p[0] + p[2];
            }
        }
        if (!fill(rowLine) || !fill(colLine)) return null;
        float[] top = new float[n + 1];
        float[][] rowY = new float[n][];
        line = 0;
        for (int i = 0; i < n; i++) {
            top[i] = rowLine[line];
            rowY[i] = new float[bands[i].rows()];
            for (int r = 0; r < rowY[i].length; r++) rowY[i][r] = rowLine[line++] - top[i];
        }
        top[n] = rowLine[rows];
        return new TableBorderPaint(bands, colLine, top, rowY);
    }

    /** 行グループ・行・セルの断片の位置 {x, y, 幅, 高さ} を集める。 */
    private static void place(LayoutFragment f, float x, float y, Map<BoxNode, float[]> at) {
        if (f.box == null) return;
        BoxKind k = f.box.kind;
        if (k != BoxKind.TABLE_CELL && k != BoxKind.TABLE_ROW && k != BoxKind.TABLE_ROW_GROUP) return;
        at.put(f.box, new float[]{x, y, f.width, f.height});
        if (k != BoxKind.TABLE_CELL && f.flow != null) f.flow.forEach((child, cx, cy) -> place(child, x + cx, y + cy, at));
    }

    /** 読めなかった線を前後の線から等分で補う。1 本も読めなければ false。 */
    private static boolean fill(float[] line) {
        int known = -1;
        for (int i = 0; i < line.length; i++) {
            if (Float.isNaN(line[i])) continue;
            if (known < 0) for (int j = 0; j < i; j++) line[j] = line[i];
            else for (int j = known + 1; j < i; j++) line[j] = line[known] + (line[i] - line[known]) * (j - known) / (i - known);
            known = i;
        }
        if (known < 0) return false;
        for (int j = known + 1; j < line.length; j++) line[j] = line[known];
        return true;
    }
}
