package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;

/**
 * グリッドの項目 1 つの作業域（Engine v3 BX-178）。1 回の整形の間だけ使う局所の値で、断片には残さない。
 * 配置（行・列の始点とまたぐ数。0 始まり、未定は -1）と、トラックの寸法を決める寄与（余白を含む）を持つ。
 */
final class GridItem {
    final BoxNode box;
    final BoxGeometry g;
    final LayoutCache.Slots slots;
    int colStart = -1, colSpan = 1, rowStart = -1, rowSpan = 1;
    /** 列・行を親と共有するサブグリッドか（{@link GridSubgrid}。その軸の寄与は子が親へ回す）。 */
    boolean colSub, rowSub;
    /** 列・行の min-content / max-content の寄与（余白を含む）。 */
    float colMin, colMax, rowMin, rowMax;
    /**
     * 列・行の最小の寄与の明示の値（余白を含む。CSS Grid 2 §6.6: 大きさの指定・{@code min-*}・スクロールコンテナ）。NaN なら自動の最小
     * （内容に基づく最小。寸法の解決が min-content の寄与と固定長の max から決める。{@link GridTrackSizing}）。
     */
    float colMinimum = Float.NaN, rowMinimum = Float.NaN;
    /**
     * 行のベースラインで揃える種類（0 なし・{@link GridBaselines#FIRST}・{@link GridBaselines#LAST}）と、組の中で揃えるために足す量
     * （§11.5 の 1 の shim。行の寄与に足し、置くときに余白の箱の始点〈last は終点〉からずらす）。
     */
    byte baseline;
    float shim;
    /** 列・行の余白・枠線・パディングの和（{@link #edges}）。 */
    private final float colEdges, rowEdges;
    LayoutFragment frag;
    /** 内容ボックス基準の border-box の左上。 */
    float x, y;

    GridItem(BoxNode box, BoxGeometry g, LayoutCache.Slots slots) {
        this.box = box;
        this.g = g;
        this.slots = slots;
        this.colEdges = Math.max(0, g.mL) + Math.max(0, g.mR) + g.hdec();
        this.rowEdges = Math.max(0, g.mT) + Math.max(0, g.mB) + g.vdec();
    }

    /**
     * 列 {@code col} の 1 本だけにまたがる項目の寄与を畳んだ値（BX-354。{@link GridCols}）: min-content・max-content の寄与・最小の寄与の明示の値
     * （NaN は自動の最小）・余白の箱の外の寸法のそれぞれの最大。トラックの寸法の解決は 1 本だけの項目の寄与をトラックごとの最大でしか読まないので、
     * 明示の値の有無で分けた 2 つで全ての項目の代わりになる。箱を持たず、寸法の解決だけが読む。
     */
    GridItem(int col, float min, float max, float minimum, float edges) {
        this.box = null;
        this.g = null;
        this.slots = null;
        this.colStart = col;
        this.colMin = min;
        this.colMax = max;
        this.colMinimum = minimum;
        this.colEdges = edges;
        this.rowEdges = 0;
    }

    int start(boolean columns) {
        return columns ? colStart : rowStart;
    }

    int span(boolean columns) {
        return columns ? colSpan : rowSpan;
    }

    float minContribution(boolean columns) {
        return columns ? colMin : rowMin;
    }

    float explicitMinimum(boolean columns) {
        return columns ? colMinimum : rowMinimum;
    }

    /** 軸の余白・枠線・パディングの和（大きさ 0 の箱の外の寸法。自動の最小が 0 のときの最小の寄与）。 */
    float edges(boolean columns) {
        return columns ? colEdges : rowEdges;
    }

    float maxContribution(boolean columns) {
        return columns ? colMax : rowMax;
    }

    @Override
    public String toString() {
        return "GridItem[" + box + " r" + rowStart + "+" + rowSpan + " c" + colStart + "+" + colSpan + "]";
    }
}
