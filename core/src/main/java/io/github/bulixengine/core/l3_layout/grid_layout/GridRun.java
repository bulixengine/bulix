package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;

import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * grid の項目の要約（BX-354）: 箱の塊 1 つの流れの項目と、線の指定を解いた位置（CSS Grid §8.3。自動配置の前）。不変で、帯の断片の鍵
 * （{@link GridBand.Input}）が塊の配置（{@link GridPlaced}）を通して持ち、次のフレームは同じ塊・同じ文脈（{@link Context}）ならそのまま使う。
 *
 * <p>{@code order} で並べ替える容器では、並べ替えた順の 32 項目ずつを {@code source} の無い要約にする（使い回さない）。</p>
 */
final class GridRun {
    /** 並べ替えた順の区切り（{@code order} を使う容器）。 */
    static final int ORDERED_RUN = 32;

    /**
     * 線の指定を解く容器の文脈: 列・行の線の名前と明示的なトラックの数・legend（容器の中で 1 つ。値を比べるのは {@link #of} だけで、
     * 要約とは {@code ==} で比べる）。
     *
     * <p>トラックの数は線の名前の数からは決まらない（{@code grid-template-areas} の名前の無い末尾の列）。{@code legend} は別の塊の子が変わっても
     * 替わる（{@code <fieldset>} の最初の legend）ので、塊からは決まらない。書字方向は入れない（BX-399E）: 項目の箱が置かれた流れの書字方向を持ち
     * （{@code BoxNode} の文脈の符号。親の書字方向が変われば箱が替わる）、要約は箱の塊を {@code ==} で比べる。</p>
     */
    record Context(List<List<String>> colNames, List<List<String>> rowNames, int explicitC, int explicitR, BoxNode legend) {
        /** 容器の文脈。前回の値 {@code prior}（無ければ null）と同じならそれを使う。 */
        static Context of(GridTracks.Template cols, GridTracks.Template rows, int explicitC, int explicitR, BoxNode legend, Context prior) {
            if (prior != null && prior.explicitC == explicitC && prior.explicitR == explicitR && prior.legend == legend
                    && prior.colNames.equals(cols.lineNames) && prior.rowNames.equals(rows.lineNames)) {
                return prior;
            }
            // 線の名前の表は 1 回の整形の作業域だが、名前を足すのは文脈を作る前（テンプレートの展開・領域の名前・サブグリッドの名前）だけで、
            // 後で書き換えないので写さずに持つ
            return new Context(cols.lineNames, rows.lineNames, explicitC, explicitR, legend);
        }
    }

    /** 位置の欄（項目 {@code i} の値は {@code spec[4 * i + 欄]}）。始点は自動なら {@link GridPlacement#AUTO}、明示的なグリッドの前なら負。 */
    static final int COL = 0, COL_SPAN = 1, ROW = 2, ROW_SPAN = 3;

    final BoxChunk source;
    final Context ctx;
    /** 流れの項目（文書の順。{@code order} の容器は並べ替えた順）と、流れの外の子（無ければ null）。 */
    final BoxNode[] items;
    final BoxNode[] oof;
    /** 線の指定を解いた位置（4 欄。{@link #COL}〜{@link #ROW_SPAN}）。 */
    final int[] spec;
    /** 項目ごとの共有する軸（1 = 列・2 = 行。サブグリッドの項目が無ければ null）。 */
    final byte[] sub;
    /** 項目のどれかが 0 でない {@code order} を持つか、使えるブロックの寸法を読む（直交する）か。 */
    final boolean ordered, orth;
    /** 列・行の始点が確定した項目があるか（自動配置の前に置く項目・lane に縛られた項目）。 */
    final boolean colDefinite, rowDefinite;
    /** 明示的なグリッドの前を指す数（前に足す暗黙のトラック）と、確定した始点の終わりの最大・自動の項目のまたぐ数の最大。 */
    final int leadC, leadR, defColEnd, defRowEnd, autoColSpan, autoRowSpan;

    private GridRun(BoxChunk source, Context ctx, BoxNode[] items, BoxNode[] oof, int[] spec, byte[] sub, boolean ordered, boolean orth) {
        this.source = source;
        this.ctx = ctx;
        this.items = items;
        this.oof = oof;
        this.spec = spec;
        this.sub = sub;
        this.ordered = ordered;
        this.orth = orth;
        boolean cd = false, rd = false;
        int lc = 0, lr = 0, ce = 0, re = 0, cs = 0, rs = 0;
        for (int i = 0; i < items.length; i++) {
            int c = spec[4 * i + COL], r = spec[4 * i + ROW];
            if (c != GridPlacement.AUTO) {
                cd = true;
                lc = Math.max(lc, -c);
                ce = Math.max(ce, c + spec[4 * i + COL_SPAN]);
            } else {
                cs = Math.max(cs, spec[4 * i + COL_SPAN]);
            }
            if (r != GridPlacement.AUTO) {
                rd = true;
                lr = Math.max(lr, -r);
                re = Math.max(re, r + spec[4 * i + ROW_SPAN]);
            } else {
                rs = Math.max(rs, spec[4 * i + ROW_SPAN]);
            }
        }
        colDefinite = cd;
        rowDefinite = rd;
        leadC = lc;
        leadR = lr;
        defColEnd = ce;
        defRowEnd = re;
        autoColSpan = cs;
        autoRowSpan = rs;
    }

    int size() {
        return items.length;
    }

    /** 同じ塊・同じ文脈で前回の要約をそのまま使えるか。 */
    boolean reusableFor(BoxChunk c, Context ctx) {
        return source == c && this.ctx == ctx;
    }

    /**
     * 塊 {@code c} の流れの項目・流れの外の子を集め、線の指定を解く（{@code cols}・{@code rows} は線の名前を持つトラックの並び、{@code wm} は
     * 容器の流れの書字方向）。
     */
    static GridRun build(BoxChunk c, Context ctx, GridTracks.Template cols, GridTracks.Template rows, int wm) {
        List<BoxNode> all = c.hasContents() ? c.toList() : null; // display: contents の子は中身へ展開する
        int size = all != null ? all.size() : c.size(), n = 0, no = 0;
        for (int i = 0; i < size; i++) { // 数えてから詰める
            int kind = kind(all != null ? all.get(i) : c.get(i), ctx);
            if (kind == ITEM) n++;
            else if (kind == OUT) no++;
        }
        BoxNode[] items = new BoxNode[n], out = no > 0 ? new BoxNode[no] : null;
        int[] spec = new int[4 * n];
        byte[] sub = null;
        boolean ordered = false, orth = false;
        for (int i = 0, a = 0, b = 0; i < size; i++) {
            BoxNode k = all != null ? all.get(i) : c.get(i);
            int kind = kind(k, ctx);
            if (kind == OUT) out[b++] = k;
            if (kind != ITEM) continue;
            ordered |= Style.integer(k.style.flexGrid.order, 0) != 0;
            orth |= FormattingKind.readsAvailableBlockSize(k, wm);
            GridPlacement.Placement p = GridPlacement.Placement.of(k.style);
            int[] cc = GridPlacement.resolveAxis(p.colStart(), p.colEnd(), cols, ctx.explicitC());
            int[] rr = GridPlacement.resolveAxis(p.rowStart(), p.rowEnd(), rows, ctx.explicitR());
            spec[4 * a + COL] = cc[0];
            spec[4 * a + COL_SPAN] = cc[1];
            spec[4 * a + ROW] = rr[0];
            spec[4 * a + ROW_SPAN] = rr[1];
            int sb = (GridSubgrid.subgridded(k, true, wm) ? 1 : 0) | (GridSubgrid.subgridded(k, false, wm) ? 2 : 0);
            if (sb != 0) {
                if (sub == null) sub = new byte[n];
                sub[a] = (byte) sb;
            }
            items[a++] = k;
        }
        return new GridRun(c, ctx, items, out, spec, sub, ordered, orth);
    }

    private static final int SKIP = 0, ITEM = 1, OUT = 2;

    /** 子 {@code k} が流れの項目か、流れの外の子か、どちらでもないか。 */
    private static int kind(BoxNode k, Context ctx) {
        if (k.kind == BoxKind.NONE || k.collapsibleWhitespace() || k == ctx.legend()) return SKIP;
        return k.outOfFlowPositioned() ? OUT : ITEM;
    }

    /** 項目 {@code i} が列（{@code columns}）・行を親と共有するサブグリッドか。 */
    boolean subgridded(int i, boolean columns) {
        return sub != null && (sub[i] & (columns ? 1 : 2)) != 0;
    }

    /**
     * {@code order} を使う容器: 全ての塊の項目を {@code order} で安定に並べ、32 項目ずつの {@code source} の無い要約に分け直す（値は元の要約から写す。
     * 流れの外の子は最初の要約に集める）。
     */
    static GridRun[] reorder(GridRun[] runs) {
        int n = 0;
        List<BoxNode> oof = new ArrayList<>();
        for (GridRun r : runs) {
            n += r.size();
            if (r.oof != null) oof.addAll(Arrays.asList(r.oof));
        }
        int[][] at = new int[n][];
        int k = 0;
        for (int ri = 0; ri < runs.length; ri++) for (int i = 0; i < runs[ri].size(); i++) at[k++] = new int[]{ri, i};
        Arrays.sort(at, (a, b) -> Integer.compare(Style.integer(runs[a[0]].items[a[1]].style.flexGrid.order, 0),
                Style.integer(runs[b[0]].items[b[1]].style.flexGrid.order, 0))); // 安定な並べ替え
        int parts = Math.max(1, (n + ORDERED_RUN - 1) / ORDERED_RUN);
        GridRun[] outRuns = new GridRun[parts];
        Context ctx = runs[0].ctx; // 並べ替えるのは、order を持つ項目があるときだけ
        for (int p = 0; p < parts; p++) {
            int from = p * ORDERED_RUN, m = Math.min(n, from + ORDERED_RUN) - from;
            BoxNode[] items = new BoxNode[m];
            int[] spec = new int[4 * m];
            byte[] sub = null;
            boolean orth = false;
            for (int i = 0; i < m; i++) {
                GridRun src = runs[at[from + i][0]];
                orth |= src.orth;
                int j = at[from + i][1];
                items[i] = src.items[j];
                System.arraycopy(src.spec, 4 * j, spec, 4 * i, 4);
                if (src.sub != null && src.sub[j] != 0) {
                    if (sub == null) sub = new byte[m];
                    sub[i] = src.sub[j];
                }
            }
            outRuns[p] = new GridRun(null, ctx, items, p == 0 && !oof.isEmpty() ? oof.toArray(new BoxNode[0]) : null, spec, sub, true, orth);
        }
        return outRuns;
    }
}
