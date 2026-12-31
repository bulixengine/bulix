package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside;

import java.util.ArrayList;
import java.util.List;

/**
 * 表の部品の並び（BX-354。CSS 2.2 §17.2）: キャプション・列（1 列 1 要素に展開）・行の区切りと、区切りの中の帯。1 回の整形の間だけの作業域。
 *
 * <p>行の区切りは表示の順（最初の {@code thead} の行グループ、文書の順の本体〔行グループと、表の直下の行の連なり〕、最初の {@code tfoot}）に
 * 並ぶ。区切りの中は箱の塊（{@link BoxChunk}）ごとの帯に分け、行の数ではなく塊の数だけ数える: 帯の行は整形するときにだけ塊から読む。
 * 塊が帯の行だけを持つ（行グループの子の塊。表の直下では行の連なりが 1 つで他の部品を含まない塊）なら、帯はその塊を鍵に前回の帯の結果を
 * 使い回せる（{@link Band#reusable}）。{@code rowspan} は区切りの終わりで切る（行グループの外へまたがない。CSS Tables 3）。</p>
 */
final class TableRows {
    final List<BoxNode> captions = new ArrayList<>();
    /** 列要素を 1 列 1 要素に展開した並び（{@code span} と列グループの中の列。列を持たない列グループは自身）。 */
    final List<BoxNode> columns = new ArrayList<>();
    /** 列ごとの列グループ（{@link #columns} と同じ添字。グループの外の列は null）。 */
    final List<BoxNode> columnGroupOf = new ArrayList<>();
    /** 行グループ（文書の順。表の断片の子の順）。 */
    final List<BoxNode> groups = new ArrayList<>();
    /** 行の区切り（表示の順）。 */
    final List<Segment> segments = new ArrayList<>();

    /** 行の区切り: 行グループ（表の直下の行の連なりは null）と帯。 */
    record Segment(BoxNode group, List<Band> bands) { }

    /**
     * 帯: 塊 {@code chunk} の {@code [from, to)} にある行（{@link BoxKind#TABLE_ROW} の子だけ）。{@code reusable} なら帯は塊の行の全部で、
     * 塊を鍵に使い回せる。
     */
    record Band(BoxChunk chunk, int from, int to, boolean reusable) {
        /** 帯の行（表示の順）。 */
        void rows(List<BoxNode> out) {
            for (int i = from; i < to; i++) {
                BoxNode b = chunk.get(i);
                if (b.kind == BoxKind.TABLE_ROW) out.add(b);
            }
        }
    }

    private TableRows() { }

    static TableRows of(BoxNode table) {
        TableRows t = new TableRows();
        List<BoxNode> columnEls = new ArrayList<>();
        BoxNode header = null, footer = null;
        List<Segment> body = new ArrayList<>();
        BoxChildren kids = table.flow;
        List<Band> run = null; // 表の直下の行の連なり
        for (int c = 0, cc = kids.chunkCount(); c < cc; c++) {
            BoxChunk ch = kids.chunk(c);
            int runFrom = -1;
            boolean other = false; // 塊が行の外の部品（キャプション・列・行グループ）を含むか
            for (int i = 0, n = ch.size(); i < n; i++) {
                BoxNode child = ch.get(i);
                if (child.kind == BoxKind.TABLE_ROW) {
                    if (runFrom < 0) runFrom = i;
                    continue;
                }
                if (child.kind != BoxKind.TABLE_CAPTION && child.kind != BoxKind.TABLE_COLUMN && child.kind != BoxKind.TABLE_ROW_GROUP) continue;
                other = true;
                if (runFrom >= 0) { // 行の連なりの終わり
                    if (run == null) body.add(new Segment(null, run = new ArrayList<>()));
                    run.add(new Band(ch, runFrom, i, false));
                    runFrom = -1;
                }
                switch (child.kind) {
                    case TABLE_CAPTION -> t.captions.add(child);
                    case TABLE_COLUMN -> columnEls.add(child);
                    default -> {
                        run = null;
                        t.groups.add(child);
                        DisplayInside d = child.style.box.display == null ? null : child.style.box.display.inner();
                        // 最初の thead / tfoot だけが先頭・末尾に動く。2 つ目以降は tbody と同じ位置
                        if (d == DisplayInside.TABLE_HEADER_GROUP && header == null) header = child;
                        else if (d == DisplayInside.TABLE_FOOTER_GROUP && footer == null) footer = child;
                        else body.add(groupSegment(child));
                    }
                }
            }
            if (runFrom >= 0) {
                if (run == null) body.add(new Segment(null, run = new ArrayList<>()));
                // 他の部品を含まず行の連なりが 1 つの塊だけが、塊を鍵にした帯になる（同じ塊を 2 つの帯が鍵にしない）
                run.add(new Band(ch, runFrom, ch.size(), !other && runFrom == firstRow(ch)));
            }
        }
        if (header != null) t.segments.add(groupSegment(header));
        t.segments.addAll(body);
        if (footer != null) t.segments.add(groupSegment(footer));
        expandColumns(columnEls, t.columns, t.columnGroupOf, null);
        return t;
    }

    private static int firstRow(BoxChunk ch) {
        for (int i = 0, n = ch.size(); i < n; i++) if (ch.get(i).kind == BoxKind.TABLE_ROW) return i;
        return -1;
    }

    /** 行グループの区切り: 子の塊ごとの帯（行グループの子は行と表示しない箱だけ。{@code TableBoxes}）。 */
    private static Segment groupSegment(BoxNode group) {
        BoxChildren kids = group.flow;
        List<Band> bands = new ArrayList<>(kids.chunkCount());
        for (int c = 0, n = kids.chunkCount(); c < n; c++) {
            BoxChunk ch = kids.chunk(c);
            bands.add(new Band(ch, 0, ch.size(), true));
        }
        return new Segment(group, bands);
    }

    /**
     * 列要素を 1 列 1 要素に展開する（列グループは中の列、列を持たない列グループと列は {@code span} の数）。{@code groups} へ各列の列グループ
     * （{@code group}。列を持たない列グループは自身）を並べる。
     */
    private static void expandColumns(List<BoxNode> els, List<BoxNode> out, List<BoxNode> groups, BoxNode group) {
        for (BoxNode col : els) {
            List<BoxNode> inner = new ArrayList<>();
            for (BoxNode k : col.flow.toList()) if (k.kind == BoxKind.TABLE_COLUMN) inner.add(k);
            if (!inner.isEmpty()) {
                expandColumns(inner, out, groups, col);
                continue;
            }
            int span = Math.max(1, col.span() & 0xFFFF);
            BoxNode g = isColumnGroup(col) ? col : group;
            for (int i = 0; i < span; i++) {
                out.add(col);
                groups.add(g);
            }
        }
    }

    /** 列グループの箱か（{@code display: table-column-group}）。 */
    static boolean isColumnGroup(BoxNode b) {
        var d = b.style.box.display == null ? null : b.style.box.display.inner();
        return d == DisplayInside.TABLE_COLUMN_GROUP;
    }
}
