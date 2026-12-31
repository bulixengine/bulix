package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表の整形（{@link TableFlow}）が前回の表の断片から引くもの（Engine v3 BX-183・BX-354）: 行の帯の断片（箱の塊を鍵にした {@link FlowChunk}）と、
 * 整形し直す帯のセル・キャプションの候補。1 回の整形の間だけの作業域。
 *
 * <p>帯は断片の順（行グループ〈文書の順〉の帯、表の直下の行の帯）に並べ、塊で引く表は帯の数だけ作る。セルの候補は整形し直す帯の分だけ
 * 集める: 同じ塊の前回の帯があればその帯、無ければ前後の当たった帯の間の前回の帯（行を足した・除いた所）から、箱の同一性か同じ節で引く
 * （匿名の箱は持ち主の節を共有するので箱の同一性だけ）。セルは伸ばした断片と、中身の高さで整形した元の断片（行の {@link FlowChunk#slots}）を
 * 候補の集まり（{@link LayoutCache.Slots}）にする。</p>
 */
final class TablePriors {
    /** 前回の帯（断片の順）と、塊で引く表（使い回せる帯だけ）。 */
    private final List<FlowChunk> bands = new ArrayList<>();
    private final Map<BoxChunk, Integer> bySource = new IdentityHashMap<>();
    private final Map<BoxNode, LayoutFragment> singles = new IdentityHashMap<>();
    private final Map<HtmlNode, LayoutFragment> singlesByNode = new IdentityHashMap<>();
    private TableBorderBand[] borders = TableBorders.NONE;

    /** 前回の断片 {@code prior} から引く。前回は表でなかった（{@code display} が替わった）なら、塊の並びの意味が違うので何も引かない。 */
    static TablePriors of(LayoutFragment prior) {
        TablePriors p = new TablePriors(); // 空の表は確保が小さいので共有しない（プロセス共有の可変の値を持たない）
        if (prior == null || prior.flow == null || !prior.box.kind.tableContainer()) return p;
        FlowChunk[] top = prior.flow.chunks;
        if (top[0].facts instanceof TableBorderPaint b) p.borders = b.bands;
        for (LayoutFragment f : top[0].frags) {
            if (f.box == null) continue;
            if (f.box.kind == io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.TABLE_ROW_GROUP) {
                if (f.flow != null) for (FlowChunk b : f.flow.chunks) p.add(b);
                continue;
            }
            p.singles.put(f.box, f);
            if (f.box.pseudo == BoxNode.Pseudo.NONE) p.singlesByNode.put(f.box.node, f);
        }
        for (int k = 1; k < top.length; k++) p.add(top[k]);
        return p;
    }

    private void add(FlowChunk band) {
        if (band.source != null) bySource.put(band.source, bands.size());
        bands.add(band);
    }

    /** 塊 {@code source} の前回の帯の位置（無ければ -1）。 */
    int find(BoxChunk source) {
        Integer i = source != null ? bySource.get(source) : null;
        return i != null ? i : -1;
    }

    /** 枠線を重ねる表の、前回の帯ごとの辺（無ければ空）。 */
    TableBorderBand[] borders() {
        return borders;
    }

    FlowChunk band(int i) {
        return bands.get(i);
    }

    int bandCount() {
        return bands.size();
    }

    /** キャプションの前回の断片（無ければ null）。 */
    LayoutFragment single(BoxNode box) {
        LayoutFragment f = singles.get(box);
        return f != null ? f : box.pseudo == BoxNode.Pseudo.NONE ? singlesByNode.get(box.node) : null;
    }

    /** 前回の帯 {@code [from, to)} のセルの候補（空の範囲なら候補の無い表）。 */
    Cells cells(int from, int to) {
        Cells c = new Cells();
        for (int i = Math.max(0, from); i < Math.min(to, bands.size()); i++) c.visit(bands.get(i));
        return c;
    }

    /** 帯のセルの候補。 */
    static final class Cells {
        private final Map<BoxNode, LayoutCache.Slots> byBox = new IdentityHashMap<>();
        private final Map<HtmlNode, LayoutCache.Slots> byNode = new IdentityHashMap<>();

        private void visit(FlowChunk band) {
            for (LayoutFragment row : band.frags) {
                if (row.flow == null) continue;
                for (FlowChunk c : row.flow.chunks) {
                    for (int i = 0; i < c.frags.length; i++) {
                        LayoutFragment f = c.frags[i];
                        if (f.box == null) continue;
                        LayoutFragment[] others = c.slots != null ? c.slots[i] : null;
                        byBox.put(f.box, new LayoutCache.Slots(f, others));
                        if (f.box.pseudo == BoxNode.Pseudo.NONE) byNode.put(f.box.node, new LayoutCache.Slots(f, others));
                    }
                }
            }
        }

        LayoutCache.Slots slots(BoxNode cell) {
            LayoutCache.Slots sl = byBox.get(cell);
            if (sl == null && cell.pseudo == BoxNode.Pseudo.NONE) sl = byNode.get(cell.node);
            return sl != null ? sl : new LayoutCache.Slots(null, null);
        }
    }
}
