package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/**
 * 表の行の帯への切り方（Engine v3 BX-183・BX-354。CSS 2.2 §17.2・§17.5）。整形（{@link TableFlow}）と枠線を重ねる表の描く形
 * （{@link TableBorderPaint}）が同じ帯を見る。
 */
final class TableStructure {
    /**
     * 行の帯を {@code rowspan} が帯の外へまたがないように切った 1 片: 区切りの番号・鍵の塊（帯が 1 つの塊の行の全部でなければ null）・格子の位置。
     */
    record RowBand(int segment, BoxChunk source, TableBand band) { }

    private TableStructure() { }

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
}
