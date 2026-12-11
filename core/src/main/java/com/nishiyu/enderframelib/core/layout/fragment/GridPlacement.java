package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.GridAreas;
import com.nishiyu.enderframelib.core.css.GridLines;
import com.nishiyu.enderframelib.core.css.GridLines.Line;
import com.nishiyu.enderframelib.core.css.Style;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * グリッドの項目の配置（Engine v3 M2b-3。CSS Grid §8）: 型付きの線の指定 {@link GridLines} の解決（番号・名前・{@code span}・
 * {@code grid-area}・{@code grid-template-areas} の暗黙の名前の線。字句はスタイルを組むときに読む。M8-9 ①）・自動配置（{@code grid-auto-flow} の
 * row / column / dense）・空の {@code repeat(auto-fit)} のトラックを潰す。純粋な static 関数。
 */
final class GridPlacement {
    private GridPlacement() { }

    /** {@code grid-template-areas} の名前付きの領域から {@code name-start} / {@code name-end} の暗黙の線を作る（§7.3.2）。 */
    static void addLineNames(GridAreas areas, GridTracks.Template cols, GridTracks.Template rowTracks) {
        if (areas == null) return;
        for (GridAreas.Area a : areas.areas()) {
            rowTracks.nameLine(a.rowStart(), a.name() + "-start");
            rowTracks.nameLine(a.rowEnd(), a.name() + "-end");
            cols.nameLine(a.colStart(), a.name() + "-start");
            cols.nameLine(a.colEnd(), a.name() + "-end");
        }
    }

    /**
     * 線 {@code l} の番号（明示的なグリッドの最初の線が 0）。auto と span は null。負の番号は明示的なグリッドの末尾から数え、明示的な
     * グリッドの前を指せば負の値のまま返す（呼び手が前に暗黙のトラックを足す。§8.3）。
     */
    static Integer resolve(Line l, GridTracks.Template tracks, int explicit, boolean isStart) {
        if (l.span() > 0) return null;
        if (l.name() != null) {
            int nth = l.number() != 0 ? l.number() : 1;
            if (l.number() == 0) { // 領域の名前は start / end の暗黙の線を先に探す（§8.3.1）
                Integer implicit = tracks.findLine(l.name() + (isStart ? "-start" : "-end"), 1);
                if (implicit != null) return implicit;
            }
            return named(tracks, l.name(), nth);
        }
        if (l.number() == 0) return null;
        if (l.number() > 0) return l.number() - 1;
        return explicit + 1 + l.number();
    }

    /**
     * 名前 {@code name} の {@code nth} 本目の線（§8.3.1）: 正なら先頭から、負なら末尾から数える。足りなければ、数える向きの先の暗黙の線が
     * 全てその名前を持つとみなす（末尾の後ろ・先頭の前〈負の値〉の暗黙のトラック）。
     */
    static int named(GridTracks.Template tracks, String name, int nth) {
        return nameFrom(tracks, name, nth > 0 ? -1 : tracks.lineNames.size(), nth);
    }

    /**
     * 線 {@code from} から離れる向き（{@code nth} が正なら後ろ、負なら前）に数えた、名前 {@code name} の {@code |nth|} 本目の線。足りなければ
     * 明示的なグリッドの外の暗黙の線が全てその名前を持つとみなす（§8.3.1 の {@code span <name>} も同じ数え方）。
     */
    private static int nameFrom(GridTracks.Template tracks, String name, int from, int nth) {
        int lines = tracks.lineNames.size(), seen = 0, want = Math.abs(nth);
        if (nth > 0) {
            for (int i = Math.max(0, from + 1); i < lines; i++) if (tracks.lineNames.get(i).contains(name) && ++seen == want) return i;
            return Math.max(Math.max(0, lines - 1), from) + (want - seen);
        }
        for (int i = Math.min(lines, from) - 1; i >= 0; i--) if (tracks.lineNames.get(i).contains(name) && ++seen == want) return i;
        return Math.min(0, from) - (want - seen);
    }

    /** 項目の 4 本の線。ロングハンドがあればそれを、無ければ {@code grid-row} / {@code grid-column} / {@code grid-area} を読む。 */
    record Placement(Line rowStart, Line colStart, Line rowEnd, Line colEnd) {
        static Placement of(Style s) {
            var fg = s.flexGrid;
            GridLines area = fg.gridArea, row = fg.gridRow, col = fg.gridColumn;
            Line rs = first(fg.gridRowStart, row, 0, area, 0), cs = first(fg.gridColumnStart, col, 0, area, 1);
            Line re = first(fg.gridRowEnd, row, 1, area, 2), ce = first(fg.gridColumnEnd, col, 1, area, 3);
            Line rsl = rs != null ? rs : Line.AUTO, csl = cs != null ? cs : Line.AUTO;
            // 省略形 grid-row / grid-column で終点を省いたとき、始点が名前ならその名前、それ以外は auto（§8.4）。ロングハンドの始点
            // （grid-row-start）だけを書いたときの終点は auto
            Line rel = re != null ? re : (rsl.ident() && omitsEnd(fg.gridRowStart, row) ? rsl : Line.AUTO);
            Line cel = ce != null ? ce : (csl.ident() && omitsEnd(fg.gridColumnStart, col) ? csl : Line.AUTO);
            // grid-area: a は 4 本とも a、grid-area: a / b は列の始点が b
            boolean a0 = given(area, 0) != null; // 省いた線（書いていない）と auto は分ける
            if (a0 && area.at(1) == null && rsl.ident()) csl = rsl;
            if (a0 && area.at(3) == null && ce == null && csl.ident()) cel = csl;
            if (a0 && area.at(2) == null && re == null && rsl.ident()) rel = rsl;
            return new Placement(rsl, csl, rel, cel);
        }

        /** ロングハンド・{@code grid-row}/{@code grid-column} の {@code i} 本目・{@code grid-area} の {@code j} 本目の順で、auto でない最初の線。 */
        private static Line first(GridLines longhand, GridLines pair, int i, GridLines area, int j) {
            Line l = given(longhand, 0);
            if (l != null) return l;
            l = given(pair, i);
            return l != null ? l : given(area, j);
        }

        /** 始点を省略形 {@code pair} から取り、その終点を書いていないか（ロングハンドの始点があれば偽）。 */
        private static boolean omitsEnd(GridLines longhand, GridLines pair) {
            return given(longhand, 0) == null && given(pair, 0) != null && pair.at(1) == null;
        }

        private static Line given(GridLines v, int i) {
            Line l = v == null ? null : v.at(i);
            return l == null || l.auto() ? null : l;
        }
    }

    /**
     * 1 軸の始点と終点の線から {始点のトラック（auto なら {@link #AUTO}）, またぐ数}（§8.3）。始点は明示的なグリッドの前なら負。
     * {@code span <name>} は確定した側から離れる向きにその名前の線を数える（§8.3.1）。
     */
    static int[] resolveAxis(Line start, Line end, GridTracks.Template tracks, int explicit) {
        Integer s = resolve(start, tracks, explicit, true);
        Integer e = resolve(end, tracks, explicit, false);
        if (s != null && e != null) {
            if (e < s) return new int[]{e, s - e};
            if (e.equals(s)) return new int[]{s, 1};
            return new int[]{s, e - s};
        }
        if (s != null) {
            if (end.span() > 0 && end.name() != null) return new int[]{s, nameFrom(tracks, end.name(), s, end.span()) - s};
            return new int[]{s, end.span() > 0 ? end.span() : 1};
        }
        if (e != null) {
            if (start.span() > 0 && start.name() != null) {
                int a = nameFrom(tracks, start.name(), e, -start.span());
                return new int[]{a, e - a};
            }
            int span = start.span() > 0 ? start.span() : 1;
            return new int[]{e - span, span};
        }
        // 両方 auto / span: 名前付きの span は 1（§8.3.1）
        int a = start.span() > 0 && start.name() == null ? start.span() : 1, b = end.span() > 0 && end.name() == null ? end.span() : 1;
        return new int[]{AUTO, Math.max(a, b)};
    }

    /** 自動で置く印（始点のトラックが未定）。負の始点（明示的なグリッドの前）と区別するために最小の整数。 */
    static final int AUTO = Integer.MIN_VALUE;

    /**
     * 項目を置く（§8.5 の自動配置）。返り値は {列の数, 行の数, 前の暗黙の列の数, 前の暗黙の行の数}。{@code explicitCols/Rows} は明示的な
     * グリッドの大きさ（{@code grid-template-areas} を含む）。明示的なグリッドの前を指す線があれば、その分の暗黙のトラックを前に足し
     * （§7.5）、項目の番号を前の暗黙のトラックの数だけずらす（番号 0 が暗黙のグリッドの先頭。自動配置のカーソルもそこから始める）。
     * {@code shiftCols/Rows} が偽の軸（サブグリッドが親と共有する軸。暗黙のトラックを持たない）はずらさない。
     */
    static int[] place(List<GridItem> items, GridTracks.Template cols, GridTracks.Template rows, int explicitCols, int explicitRows,
                       com.nishiyu.enderframelib.core.css.model.PropertyKeywords.GridAutoFlow autoFlow, boolean shiftCols, boolean shiftRows) {
        boolean columnFlow = autoFlow != null && autoFlow.column(), dense = autoFlow != null && autoFlow.dense();
        int leadC = 0, leadR = 0;
        for (GridItem it : items) {
            Placement p = Placement.of(it.box.style);
            int[] c = resolveAxis(p.colStart(), p.colEnd(), cols, explicitCols);
            int[] r = resolveAxis(p.rowStart(), p.rowEnd(), rows, explicitRows);
            it.colStart = c[0];
            it.colSpan = c[1];
            it.rowStart = r[0];
            it.rowSpan = r[1];
            if (shiftCols && c[0] != AUTO) leadC = Math.max(leadC, -c[0]);
            if (shiftRows && r[0] != AUTO) leadR = Math.max(leadR, -r[0]);
        }
        for (GridItem it : items) {
            if (it.colStart != AUTO) it.colStart += leadC;
            if (it.rowStart != AUTO) it.rowStart += leadR;
        }
        Set<Long> occupied = new HashSet<>();
        int colCount = leadC + explicitCols, rowCount = leadR + explicitRows;
        for (GridItem it : items) {
            colCount = Math.max(colCount, it.colStart != AUTO ? it.colStart + it.colSpan : columnFlow ? 0 : it.colSpan);
            rowCount = Math.max(rowCount, it.rowStart != AUTO ? it.rowStart + it.rowSpan : columnFlow ? it.rowSpan : 0);
        }
        for (GridItem it : items) if (it.colStart != AUTO && it.rowStart != AUTO) mark(occupied, it); // 1. 両方決まっている
        Map<Integer, Integer> laneCursor = new HashMap<>();
        for (GridItem it : items) { // 2. 伸ばさない方の軸だけ決まっている（その行・列の中で詰める）
            boolean locked = columnFlow ? it.colStart != AUTO && it.rowStart == AUTO : it.rowStart != AUTO && it.colStart == AUTO;
            if (!locked) continue;
            int lane = columnFlow ? it.colStart : it.rowStart;
            int pos = dense ? 0 : laneCursor.getOrDefault(lane, 0);
            while (!fits(occupied, it, columnFlow, lane, pos)) pos++;
            setPosition(it, columnFlow, lane, pos);
            mark(occupied, it);
            laneCursor.put(lane, pos + (columnFlow ? it.rowSpan : it.colSpan));
        }
        // 3. 伸ばさない方の軸の数は、2. で置いた項目を含めて決める（§8.5 の 3）
        for (GridItem it : items) {
            if (columnFlow && it.rowStart != AUTO) rowCount = Math.max(rowCount, it.rowStart + it.rowSpan);
            if (!columnFlow && it.colStart != AUTO) colCount = Math.max(colCount, it.colStart + it.colSpan);
        }
        int fixedCount = Math.max(1, columnFlow ? rowCount : colCount);
        int cursorLane = 0, cursorPos = 0;
        for (GridItem it : items) { // 4. 残り
            if (it.colStart != AUTO && it.rowStart != AUTO) continue;
            int span = columnFlow ? it.rowSpan : it.colSpan;
            int fixedPos = columnFlow ? it.rowStart : it.colStart;
            if (dense) {
                cursorLane = 0;
                cursorPos = 0;
            }
            if (fixedPos != AUTO) {
                if (!dense && fixedPos < cursorPos) cursorLane++;
                cursorPos = fixedPos;
                while (!fits(occupied, it, columnFlow, cursorLane, cursorPos)) cursorLane++;
            } else {
                while (true) {
                    if (cursorPos + span > fixedCount) {
                        cursorLane++;
                        cursorPos = 0;
                    }
                    if (fits(occupied, it, columnFlow, cursorLane, cursorPos)) break;
                    cursorPos++;
                }
            }
            setPosition(it, columnFlow, cursorLane, cursorPos);
            mark(occupied, it);
            cursorPos += span;
        }
        int c = leadC + explicitCols, r = leadR + explicitRows;
        for (GridItem it : items) {
            c = Math.max(c, it.colStart + it.colSpan);
            r = Math.max(r, it.rowStart + it.rowSpan);
        }
        return new int[]{Math.max(1, c), r, leadC, leadR};
    }

    private static void setPosition(GridItem it, boolean columnFlow, int lane, int pos) {
        if (columnFlow) {
            it.colStart = lane;
            it.rowStart = pos;
        } else {
            it.rowStart = lane;
            it.colStart = pos;
        }
    }

    private static boolean fits(Set<Long> occupied, GridItem it, boolean columnFlow, int lane, int pos) {
        int row = columnFlow ? pos : lane, col = columnFlow ? lane : pos;
        for (int r = row; r < row + it.rowSpan; r++) {
            for (int c = col; c < col + it.colSpan; c++) if (occupied.contains(key(r, c))) return false;
        }
        return true;
    }

    private static void mark(Set<Long> occupied, GridItem it) {
        for (int r = it.rowStart; r < it.rowStart + it.rowSpan; r++) {
            for (int c = it.colStart; c < it.colStart + it.colSpan; c++) occupied.add(key(r, c));
        }
    }

    private static long key(int r, int c) {
        return ((long) r << 32) | (c & 0xFFFFFFFFL);
    }

    /**
     * {@code repeat(auto-fit)} の繰り返しのうち、項目が 1 つも重ならないトラックを取り除く（§7.2.3.2。前後の gap も 1 本に重なる
     * ので、トラックを無かったことにするのと同じ）。返り値は取り除いた数。
     */
    static int collapseEmptyAutoFit(List<GridItem> items, GridTracks.Template list, boolean columns, int lead) {
        if (list.autoFit.isEmpty()) return 0;
        int n = list.tracks.size();
        boolean[] empty = new boolean[n];
        int emptyCount = 0;
        for (int i = list.autoFit.nextSetBit(0); i >= 0 && i < n; i = list.autoFit.nextSetBit(i + 1)) {
            boolean used = false;
            for (GridItem it : items) {
                int at = it.start(columns) - lead; // 明示的なトラックの番号で比べる
                if (i >= at && i < at + it.span(columns)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                empty[i] = true;
                emptyCount++;
            }
        }
        if (emptyCount == 0 || emptyCount == n) return 0;
        int[] removedBefore = new int[n + 1];
        for (int i = 0; i < n; i++) removedBefore[i + 1] = removedBefore[i] + (empty[i] ? 1 : 0);
        for (GridItem it : items) {
            int start = it.start(columns) - lead, end = start + it.span(columns);
            int ns = start - removedBefore[Math.max(0, Math.min(start, n))] + lead, ne = end - removedBefore[Math.max(0, Math.min(end, n))] + lead;
            if (columns) {
                it.colStart = ns;
                it.colSpan = Math.max(1, ne - ns);
            } else {
                it.rowStart = ns;
                it.rowSpan = Math.max(1, ne - ns);
            }
        }
        List<GridTracks.Def> kept = new ArrayList<>();
        for (int i = 0; i < n; i++) if (!empty[i]) kept.add(list.tracks.get(i));
        list.tracks.clear();
        list.tracks.addAll(kept);
        list.lineMap = new int[n + 1]; // 線の名前は潰す前の番号のまま持ち、番号はこの表で写す
        for (int i = 0; i <= n; i++) list.lineMap[i] = i - removedBefore[i];
        return emptyCount;
    }
}
