package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.flex_layout.RunInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * grid の塊 1 つの列の寄与（BX-354。CSS Grid §11.5）: 塊の配置（{@link GridPlaced}）の項目の、列の寸法を決める寄与。1 本の列だけにまたがる項目は
 * 列ごとに最大へ畳み（{@link GridItem#GridItem(int, float, float, float, float)}。トラックの寸法の解決はその項目の寄与をトラックごとの最大で
 * しか読まない）、複数の列にまたがる項目と列を共有するサブグリッドは項目のまま持つ。容器の列の寸法は全ての塊の畳んだ値の最大から解く
 * （{@link #fold}。項目の数に比例しない）。不変で、帯の断片の鍵（{@link GridBand.Input}）が持ち、同じ配置・同じ文脈（{@link Key}）なら使い回す。
 */
final class GridCols implements RunInput.Run {
    /**
     * 寄与を決める文脈: 項目の寄与の文脈（容器の高さ）と、領域の高さを見積もる行の定義（全ての行の max が確定した長さのときの間隔。
     * §11.1 の 1）。容器の中で 1 つで、値を比べるのは {@link #of} だけ（塊の寄与とは {@code ==} で比べる）。
     *
     * <p>間隔は {@code align-content} で配った後の値で、容器のスタイルからは決まらないので持つ。全ての行の max が確定した長さかは {@code rows} から
     * 決まるので持たない（BX-399E）。</p>
     */
    record Key(MinMaxContext ctx, GridTracks.Defs rows, float rowGap) {
        /** この値。前回の値 {@code prior}（無ければ null）と同じならそれを使う。 */
        static Key of(MinMaxContext ctx, GridTracks.Defs rows, float rowGap, Key prior) {
            if (prior != null && java.util.Objects.equals(prior.ctx, ctx) && prior.rows.same(rows) && Float.compare(prior.rowGap, rowGap) == 0) {
                return prior;
            }
            return new Key(ctx, rows, rowGap);
        }
    }

    /** 列ごとの畳んだ値の欄（明示の最小が無い項目 3 欄・ある項目 4 欄）。無ければ負の無限。 */
    private static final int N_MIN = 0, N_MAX = 1, N_EDGES = 2, E_MINIMUM = 3, E_MIN = 4, E_MAX = 5, E_EDGES = 6, F = 7;

    final GridPlaced placed;
    final Key key;
    /** 1 本だけの項目を列ごとに畳んだ値（列 {@code c} の欄 {@code f} は {@code agg[c * 7 + f]}）。 */
    private final float[] agg;
    /** 複数の列にまたがる項目・列を共有するサブグリッド（無ければ null）。 */
    private final GridItem[] items;

    private GridCols(GridPlaced placed, Key key, float[] agg, GridItem[] items) {
        this.placed = placed;
        this.key = key;
        this.agg = agg;
        this.items = items;
    }

    @Override
    public BoxChunk source() {
        return placed.run.source;
    }

    /** 塊の配置 {@code p} の項目の列の寄与を求めて畳む（{@code rowArea} は項目の領域の高さの見積もり）。 */
    static GridCols build(GridPlaced p, Key key, RowArea rowArea, LayoutSession s) {
        GridRun run = p.run;
        int n = run.size();
        int end = 0; // 置いた後の終わりの線（サブグリッドが共有する軸の外の項目を寄せた後なので、配置の時の最大とは違うことがある）
        for (int i = 0; i < n; i++) end = Math.max(end, p.col(i) + p.colSpan(i));
        float[] agg = new float[end * F];
        Arrays.fill(agg, Float.NEGATIVE_INFINITY);
        List<GridItem> items = null;
        for (int i = 0; i < n; i++) {
            BoxNode box = run.items[i];
            BoxGeometry g = new BoxGeometry(box.style, Float.NaN, s);
            boolean colSub = run.subgridded(i, true);
            if (colSub || p.colSpan(i) != 1) { // 項目のまま持つ
                GridItem it = new GridItem(box, g, null);
                it.colStart = p.col(i);
                it.colSpan = p.colSpan(i);
                it.rowStart = p.row(i);
                it.rowSpan = p.rowSpan(i);
                it.colSub = colSub;
                it.rowSub = run.subgridded(i, false);
                if (!colSub && key.ctx() != null) GridFlow.columnContribution(it, rowArea.of(it.rowStart, it.rowSpan), key.ctx(), s);
                if (items == null) items = new ArrayList<>();
                items.add(it);
                continue;
            }
            // 1 本の列だけの項目は項目を作らずに寄与を求めて畳む（GridFlow#columnContribution と同じ値）
            float min = 0, max = 0, minimum = Float.NaN;
            if (key.ctx() != null) {
                float area = rowArea.of(p.row(i), p.rowSpan(i));
                MinMaxSizes m = BoxSizing.outerContribution(box, Float.isNaN(area) ? key.ctx() : MinMaxContext.of(area), s);
                min = m.min;
                max = m.max;
                minimum = GridFlow.explicitMinimum(box.style, g, true, m.min, BoxSizing.inlineMargins(box.style, s), s);
            }
            float edges = Math.max(0, g.mL) + Math.max(0, g.mR) + g.hdec();
            int o = p.col(i) * F;
            if (Float.isNaN(minimum)) {
                agg[o + N_MIN] = Math.max(agg[o + N_MIN], min);
                agg[o + N_MAX] = Math.max(agg[o + N_MAX], max);
                agg[o + N_EDGES] = Math.max(agg[o + N_EDGES], edges);
            } else {
                agg[o + E_MINIMUM] = Math.max(agg[o + E_MINIMUM], minimum);
                agg[o + E_MIN] = Math.max(agg[o + E_MIN], min);
                agg[o + E_MAX] = Math.max(agg[o + E_MAX], max);
                agg[o + E_EDGES] = Math.max(agg[o + E_EDGES], edges);
            }
        }
        return new GridCols(p, key, agg, items == null ? null : items.toArray(new GridItem[0]));
    }

    /**
     * 全ての塊の列の寄与を、列の寸法の解決へ渡す項目にする（{@code count} 本の列）: 列ごとに畳んだ値の最大（明示の最小の有無で 2 つまで）と、
     * またがる項目。列を共有するサブグリッドは子の寄与を親の列の番号で入れる（{@link GridSubgrid#addProxies}。{@code grid} が親）。
     */
    static List<GridItem> fold(GridCols[] all, int count, GridFlow.Grid grid, LayoutSession s) {
        float[] max = all.length == 1 ? all[0].agg : new float[count * F]; // 塊が 1 つならその値（写さない）
        if (all.length != 1) Arrays.fill(max, Float.NEGATIVE_INFINITY);
        List<GridItem> out = new ArrayList<>();
        for (GridCols c : all) {
            if (max != c.agg) for (int i = 0, m = Math.min(c.agg.length, max.length); i < m; i++) if (c.agg[i] > max[i]) max[i] = c.agg[i];
            if (c.items == null) continue;
            for (GridItem it : c.items) {
                if (it.colSub) GridSubgrid.addProxies(it, grid, true, out, s);
                else out.add(it);
            }
        }
        for (int col = 0; col < count && (col + 1) * F <= max.length; col++) {
            int o = col * F;
            if (max[o + N_MIN] != Float.NEGATIVE_INFINITY) out.add(new GridItem(col, max[o + N_MIN], max[o + N_MAX], Float.NaN, max[o + N_EDGES]));
            if (max[o + E_MINIMUM] != Float.NEGATIVE_INFINITY) {
                out.add(new GridItem(col, max[o + E_MIN], max[o + E_MAX], max[o + E_MINIMUM], max[o + E_EDGES]));
            }
        }
        return out;
    }

    /**
     * 列の寸法を決める間の項目の領域の高さの見積もり（§11.1 の 1）: またぐ行の max が全て確定した長さならその和（gap と、全ての行が確定して
     * いれば {@code align-content} で配った間隔を含む）、どれかがそうでなければ不定（NaN。無限とみなす）。
     */
    static final class RowArea {
        private final GridTracks.Defs rows;
        private final float gap;

        /** {@code gap} は行の間の間隔（全ての行が確定した長さなら {@code align-content} で配った間隔）。 */
        RowArea(GridTracks.Defs rows, float gap) {
            this.rows = rows;
            this.gap = gap;
        }

        float of(int start, int span) {
            int end = start + span;
            if (start < 0 || end > rows.size()) return Float.NaN;
            float sum = gap * (span - 1);
            for (int r = start; r < end; r++) {
                GridTracks.Def d = rows.get(r);
                if (d.max().kind() != GridTracks.Kind.FIXED) return Float.NaN;
                sum += d.max().value();
            }
            return sum;
        }
    }
}
