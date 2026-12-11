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

    /** 線 {@code l} の番号（0 始まり）。auto と span は null。負の番号は明示的なグリッドの末尾から。 */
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
        return Math.max(0, explicit + 1 + l.number());
    }

    /**
     * 名前 {@code name} の {@code nth} 本目の線（§8.3.1）: 正なら先頭から、負なら末尾から数える。足りなければ、数える向きの先の暗黙の線が
     * 全てその名前を持つとみなす（末尾の後ろは暗黙のトラックを作り、先頭の前は明示的なグリッドの先頭へ寄せる。LIMITATION(制約): 先頭の前の
     * 暗黙のトラックは作らない。サブグリッドでは仕様どおり切り詰めになる）。
     */
    static int named(GridTracks.Template tracks, String name, int nth) {
        int lines = tracks.lineNames.size(), seen = 0, want = Math.abs(nth);
        if (nth > 0) {
            for (int i = 0; i < lines; i++) if (tracks.lineNames.get(i).contains(name) && ++seen == want) return i;
            return Math.max(0, lines - 1) + (want - seen);
        }
        for (int i = lines - 1; i >= 0; i--) if (tracks.lineNames.get(i).contains(name) && ++seen == want) return i;
        return 0;
    }

    /** 項目の 4 本の線。ロングハンドがあればそれを、無ければ {@code grid-row} / {@code grid-column} / {@code grid-area} を読む。 */
    record Placement(Line rowStart, Line colStart, Line rowEnd, Line colEnd) {
        static Placement of(Style s) {
            var fg = s.flexGrid;
            GridLines area = fg.gridArea, row = fg.gridRow, col = fg.gridColumn;
            Line rs = first(fg.gridRowStart, row, 0, area, 0), cs = first(fg.gridColumnStart, col, 0, area, 1);
            Line re = first(fg.gridRowEnd, row, 1, area, 2), ce = first(fg.gridColumnEnd, col, 1, area, 3);
            Line rsl = rs != null ? rs : Line.AUTO, csl = cs != null ? cs : Line.AUTO;
            // 終点が省略されたとき、始点が名前ならその名前、それ以外は auto（§8.4）
            Line rel = re != null ? re : (rsl.ident() ? rsl : Line.AUTO);
            Line cel = ce != null ? ce : (csl.ident() ? csl : Line.AUTO);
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

        private static Line given(GridLines v, int i) {
            Line l = v == null ? null : v.at(i);
            return l == null || l.auto() ? null : l;
        }
    }

    /** 1 軸の始点と終点の線から {始点のトラック（auto なら -1）, またぐ数}（§8.3）。負の番号は明示的なグリッドの末尾から。 */
    static int[] resolveAxis(Line start, Line end, GridTracks.Template tracks, int explicit) {
        Integer s = resolve(start, tracks, explicit, true);
        Integer e = resolve(end, tracks, explicit, false);
        if (s != null && e != null) {
            if (e < s) return new int[]{e, s - e};
            if (e.equals(s)) return new int[]{s, 1};
            return new int[]{s, e - s};
        }
        if (s != null) return new int[]{s, end.span() > 0 ? end.span() : 1};
        if (e != null) {
            int span = start.span() > 0 ? start.span() : 1;
            return new int[]{Math.max(0, e - span), Math.min(span, Math.max(1, e))};
        }
        return new int[]{-1, Math.max(1, Math.max(start.span(), end.span()))};
    }

    /**
     * 項目を置く（§8.5 の自動配置）。返り値は {列の数, 行の数}。{@code explicitCols/Rows} は明示的なグリッドの大きさ
     * （{@code grid-template-areas} を含む）。
     */
    static int[] place(List<GridItem> items, GridTracks.Template cols, GridTracks.Template rows, int explicitCols, int explicitRows,
                       com.nishiyu.enderframelib.core.css.model.PropertyKeywords.GridAutoFlow autoFlow) {
        boolean columnFlow = autoFlow != null && autoFlow.column(), dense = autoFlow != null && autoFlow.dense();
        for (GridItem it : items) {
            Placement p = Placement.of(it.box.style);
            int[] c = resolveAxis(p.colStart(), p.colEnd(), cols, explicitCols);
            int[] r = resolveAxis(p.rowStart(), p.rowEnd(), rows, explicitRows);
            it.colStart = c[0];
            it.colSpan = c[1];
            it.rowStart = r[0];
            it.rowSpan = r[1];
        }
        Set<Long> occupied = new HashSet<>();
        int colCount = explicitCols, rowCount = explicitRows;
        for (GridItem it : items) {
            colCount = Math.max(colCount, it.colStart >= 0 ? it.colStart + it.colSpan : columnFlow ? 0 : it.colSpan);
            rowCount = Math.max(rowCount, it.rowStart >= 0 ? it.rowStart + it.rowSpan : columnFlow ? it.rowSpan : 0);
        }
        int fixedCount = Math.max(1, columnFlow ? rowCount : colCount); // 自動配置で伸ばさない方の軸の数
        for (GridItem it : items) if (it.colStart >= 0 && it.rowStart >= 0) mark(occupied, it); // 1. 両方決まっている
        Map<Integer, Integer> laneCursor = new HashMap<>();
        for (GridItem it : items) { // 2. 伸ばさない方の軸だけ決まっている（その行・列の中で詰める）
            boolean locked = columnFlow ? it.colStart >= 0 && it.rowStart < 0 : it.rowStart >= 0 && it.colStart < 0;
            if (!locked) continue;
            int lane = columnFlow ? it.colStart : it.rowStart;
            int pos = dense ? 0 : laneCursor.getOrDefault(lane, 0);
            while (!fits(occupied, it, columnFlow, lane, pos)) pos++;
            setPosition(it, columnFlow, lane, pos);
            mark(occupied, it);
            laneCursor.put(lane, pos + (columnFlow ? it.rowSpan : it.colSpan));
        }
        int cursorLane = 0, cursorPos = 0;
        for (GridItem it : items) { // 3. 残り
            if (it.colStart >= 0 && it.rowStart >= 0) continue;
            int span = columnFlow ? it.rowSpan : it.colSpan;
            int fixedPos = columnFlow ? it.rowStart : it.colStart;
            if (dense) {
                cursorLane = 0;
                cursorPos = 0;
            }
            if (fixedPos >= 0) {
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
        int c = explicitCols, r = explicitRows;
        for (GridItem it : items) {
            c = Math.max(c, it.colStart + it.colSpan);
            r = Math.max(r, it.rowStart + it.rowSpan);
        }
        return new int[]{Math.max(1, c), r};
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
    static int collapseEmptyAutoFit(List<GridItem> items, GridTracks.Template list, boolean columns) {
        if (list.autoFit.isEmpty()) return 0;
        int n = list.tracks.size();
        boolean[] empty = new boolean[n];
        int emptyCount = 0;
        for (int i = list.autoFit.nextSetBit(0); i >= 0 && i < n; i = list.autoFit.nextSetBit(i + 1)) {
            boolean used = false;
            for (GridItem it : items) {
                if (i >= it.start(columns) && i < it.start(columns) + it.span(columns)) {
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
            int start = it.start(columns), end = start + it.span(columns);
            int ns = start - removedBefore[Math.min(start, n)], ne = end - removedBefore[Math.min(end, n)];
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
        list.lineNames.clear();
        return emptyCount;
    }
}
