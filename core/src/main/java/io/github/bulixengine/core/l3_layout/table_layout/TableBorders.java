package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;

import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.Edges;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 枠線を重ねる表（{@code border-collapse: collapse}。CSS 2.2 §17.6.2）。格子の辺ごとに、辺に接するセル・行・行グループ・列・列グループ・表の
 * 枠線から 1 本を選び（§17.6.2.1）、セルと表はその辺に沿った幅の最大の半分を使う枠線として持つ（BX-310 ④）。辺は行の帯ごとに選び
 * （{@link TableBorderBand}）、鍵が同じ帯は前のフレームの物を使い回す（BX-355）。整形（{@link TableFlow}）と描く形（{@link TableBorderPaint}）が
 * 同じ帯を使う。
 *
 * <p>選び方: {@code hidden} が 1 つでもあれば辺は無い。{@code none} は最も弱い。太い方が勝ち、同じ太さなら線種の順
 * （{@code double} &gt; {@code solid} &gt; {@code dashed} &gt; {@code dotted} &gt; {@code ridge} &gt; {@code outset} &gt; {@code groove} &gt;
 * {@code inset}）、同じ線種なら箱の種類の順（セル &gt; 行 &gt; 行グループ &gt; 列 &gt; 列グループ &gt; 表）、それも同じならインラインの始めの側・
 * ブロックの始めの側が勝つ。結果は値で返し、箱へ書き込まない。セルの分は {@link ConstraintSpace#borders} として整形に渡す。</p>
 */
public final class TableBorders {
    static final TableBorderBand[] NONE = new TableBorderBand[0];
    private static final Edges[] NO_CELLS = new Edges[0];

    private TableBorders() { }

    /** 枠線を重ねる（{@code border-collapse: collapse}）表か。 */
    public static boolean collapses(BoxNode table) {
        return table.kind.tableContainer() && table.style.inherited.borderCollapse == CssKeywords.BorderCollapse.COLLAPSE;
    }

    /** 前のフレームの帯を塊で引く。帯はほぼ同じ順に並ぶので、前に当たった帯の次から見て、外れたときだけ表を作る。1 回の整形・描画の間だけの作業域。 */
    static final class Finder {
        private final TableBorderBand[] prior;
        private Map<BoxChunk, TableBorderBand> bySource;
        private int next;

        Finder(TableBorderBand[] prior) {
            this.prior = prior;
        }

        TableBorderBand find(BoxChunk source, boolean clamped) {
            if (source == null || prior.length == 0) return null;
            if (next < prior.length && prior[next].placedAs(source, clamped)) return prior[next++];
            if (bySource == null) {
                bySource = new IdentityHashMap<>();
                for (TableBorderBand b : prior) if (b.band.source != null) bySource.put(b.band.source, b);
            }
            TableBorderBand b = bySource.get(source);
            if (b == null || !b.placedAs(source, clamped)) {
                next++; // 中身が替わった帯の次は、前の並びでも次にある
                return null;
            }
            for (int i = 0; i < prior.length; i++) if (prior[i] == b) next = i + 1;
            return b;
        }

        /** 帯 {@code b} を前のフレームで置いた格子の位置（無ければ null）。 */
        TableBand placed(TableRows.Band b, boolean clamped) {
            TableBorderBand p = b.reusable() ? find(b.chunk(), clamped) : null;
            return p == null ? null : p.band;
        }
    }

    /**
     * 表 {@code table} の行の帯 {@code slices}（{@link TableStructure#slices}）の辺を選ぶ。行の無い帯は飛ばすので、並びは行のある帯だけ。
     * {@code prior} は前のフレームの並び（無ければ {@link #NONE}）で、鍵が同じ帯はその物を返す。費用は帯の数 × 列の数と、鍵の外れた帯の中身。
     */
    static TableBorderBand[] bands(BoxNode table, TableRows parts, List<TableStructure.RowBand> slices, int wm, TableBorderBand[] prior) {
        int cols = parts.columns.size(), n = 0;
        for (TableStructure.RowBand sl : slices) {
            cols = Math.max(cols, sl.band().columns);
            if (sl.band().rows.length > 0) n++;
        }
        if (n == 0 || cols == 0) return NONE;
        TableBorderBand.Frame frame = TableBorderBand.Frame.of(table, parts, cols, wm, prior.length > 0 ? prior[0].frame : null);
        TableStructure.RowBand[] at = new TableStructure.RowBand[n];
        TableBorderBand[] was = new TableBorderBand[n], out = new TableBorderBand[n];
        TableBorderBand.Row[] top = new TableBorderBand.Row[n], bottom = new TableBorderBand.Row[n];
        Finder finder = new Finder(prior);
        int k = 0;
        for (TableStructure.RowBand sl : slices) {
            TableBand b = sl.band();
            if (b.rows.length == 0) continue;
            at[k] = sl;
            TableBorderBand p = was[k] = finder.find(b.source, b.clamped);
            top[k] = p != null ? p.top : TableBorderBand.Row.of(b, 0);
            bottom[k] = p != null ? p.bottom : TableBorderBand.Row.of(b, b.rows.length - 1);
            k++;
        }
        for (int i = 0; i < n; i++) {
            TableBorderBand.Key key = new TableBorderBand.Key(frame, group(parts, at[i]), i == 0 ? null : neighbor(parts, bottom[i - 1], at[i - 1], at[i]),
                    i == n - 1 ? null : neighbor(parts, top[i + 1], at[i + 1], at[i]));
            TableBorderBand p = was[i];
            out[i] = p != null && p.key.equals(key) ? p : new TableBorderBand(p != null ? p.band : at[i].band(), key, top[i], bottom[i], p);
        }
        return out;
    }

    private static TableBorderBand.Neighbor neighbor(TableRows parts, TableBorderBand.Row row, TableStructure.RowBand of, TableStructure.RowBand self) {
        return new TableBorderBand.Neighbor(row, group(parts, of), of.segment() != self.segment());
    }

    private static Style group(TableRows parts, TableStructure.RowBand sl) {
        BoxNode g = parts.segments.get(sl.segment()).group();
        return g == null ? null : g.style;
    }

    /** 帯 {@code slices} の順のセルの使う枠線（行の無い帯は空）。 */
    static Edges[][] cellEdges(List<TableStructure.RowBand> slices, TableBorderBand[] bands) {
        Edges[][] out = new Edges[slices.size()][];
        for (int i = 0, k = 0; i < out.length; i++) out[i] = bands.length == 0 || slices.get(i).band().rows.length == 0 ? NO_CELLS : bands[k++].cells;
        return out;
    }

    /** 表の使う枠線（外枠の辺に沿った幅の最大の半分。セルの無い表は自分の枠線の半分）。左右は {@code direction} に依らない。 */
    static Edges edges(BoxNode table, TableBorderBand[] bands, int wm) {
        Style ts = table.style;
        boolean rtl = ts.facts.rtl;
        if (bands.length == 0) {
            float[] w = new float[4];
            for (int side = 0; side < 4; side++) w[side] = width(ts, logical(side, rtl), wm);
            return TableBorderBand.halves(w[TableBorderBand.BS], w[TableBorderBand.IE], w[TableBorderBand.BE], w[TableBorderBand.IS], rtl);
        }
        float start = 0, end = 0;
        for (TableBorderBand b : bands) {
            start = Math.max(start, b.startMax);
            end = Math.max(end, b.endMax);
        }
        return TableBorderBand.halves(bands[0].topMax, end, bands[bands.length - 1].bottomMax, start, rtl);
    }

    /** 方向の辺を {@link LogicalBox} の辺へ（rtl ならインラインの始めは右）。 */
    static int logical(int side, boolean rtl) {
        if (!rtl) return side;
        return side == TableBorderBand.IS ? TableBorderBand.IE : side == TableBorderBand.IE ? TableBorderBand.IS : side;
    }

    /** 線種の強さ（§17.6.2.1 の 3）。 */
    static int strength(BorderStyle s) {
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

    /** 箱 {@code st} の {@link LogicalBox} の辺 {@code side} の枠線の幅（{@code border-style} が none / hidden なら 0）。スタイルだけで決まる。 */
    static float width(Style st, int side, int wm) {
        BorderStyle bs = LogicalBox.borderStyle(st, side, wm);
        if (bs == null || bs == BorderStyle.NONE || bs == BorderStyle.HIDDEN) return 0;
        return Math.max(0, BoxGeometry.len(st, LogicalBox.borderWidth(st, side, wm), 0, null));
    }
}
