package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * grid の塊 1 つの配置（M8-22。CSS Grid §8.5）: 要約 {@link GridRun} の項目の、自動配置を終えた位置（前の暗黙のトラックの分をずらした番号）。
 * 不変で、帯の断片の鍵（{@link GridBand.Input}）が列の寄与（{@link GridCols}）を通して持つ。
 *
 * <p>鍵（{@link Key}）: 明示の位置で lane に縛られた項目・dense・{@code auto-fit}・サブグリッドの軸・{@code order} の無い容器では、塊の配置は
 * 塊の始めの自動配置のカーソル（lane と位置）と、前の塊の項目のうちカーソルの先に掛かる矩形（はみ出し {@code carry}）だけで決まる
 * （疎な自動配置はカーソルより前を見ない。§8.5 の 4）。同じ要約・同じ鍵なら前回の配置を使い、終わりのカーソルとはみ出しも前回のまま。
 * それ以外の容器は全ての塊を 1 つの占有表で置き直す（鍵を持たない。{@link #placeAll}）。</p>
 */
final class GridPlaced {
    /** 塊の始めの自動配置の状態と、配置を決める容器の値（値等価）。 */
    record Key(int lane, int pos, int[] carry, int leadC, int leadR, int fixed, boolean columnFlow) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && lane == k.lane && pos == k.pos && leadC == k.leadC && leadR == k.leadR && fixed == k.fixed
                    && columnFlow == k.columnFlow && Arrays.equals(carry, k.carry);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * lane + pos) + Arrays.hashCode(carry);
        }
    }

    private static final int[] NO_CARRY = {};

    final GridRun run;
    /** 項目の位置（4 欄。{@link GridRun#COL}〜{@link GridRun#ROW_SPAN}）。 */
    final int[] pos;
    /** 配置の鍵（全てを置き直す容器は null）と、終わりのカーソル・はみ出し（次の塊の鍵）。 */
    final Key key;
    final int endLane, endPos;
    final int[] endCarry;
    /** 次の塊の鍵（鍵を持つ配置だけ。使い回す配置は前回と同じ物を渡す）。 */
    private final Key nextKey;
    /** 項目の列・行の終わりの線の最大（トラックの数）。 */
    final int maxColEnd, maxRowEnd;

    private GridPlaced(GridRun run, int[] pos, Key key, int endLane, int endPos, int[] endCarry) {
        this.run = run;
        this.pos = pos;
        this.key = key;
        this.endLane = endLane;
        this.endPos = endPos;
        this.endCarry = endCarry;
        this.nextKey = key == null ? null : new Key(endLane, endPos, endCarry, key.leadC, key.leadR, key.fixed, key.columnFlow);
        int c = 0, r = 0;
        for (int i = 0; i < run.size(); i++) {
            c = Math.max(c, pos[4 * i + GridRun.COL] + pos[4 * i + GridRun.COL_SPAN]);
            r = Math.max(r, pos[4 * i + GridRun.ROW] + pos[4 * i + GridRun.ROW_SPAN]);
        }
        maxColEnd = c;
        maxRowEnd = r;
    }

    /** 次の塊の鍵（この塊の終わりの状態）。 */
    Key next() {
        return nextKey;
    }

    int col(int i) { return pos[4 * i + GridRun.COL]; }

    int colSpan(int i) { return pos[4 * i + GridRun.COL_SPAN]; }

    int row(int i) { return pos[4 * i + GridRun.ROW]; }

    int rowSpan(int i) { return pos[4 * i + GridRun.ROW_SPAN]; }

    /** 鍵 {@code key} の状態から塊 {@code run} の項目を疎に自動配置する（明示の位置は伸ばさない方の軸だけ。lane は自動）。 */
    static GridPlaced place(GridRun run, Key key) {
        boolean cf = key.columnFlow();
        GridOccupancy occ = new GridOccupancy();
        int[] carry = key.carry();
        for (int q = 0; q < carry.length; q += 4) occ.mark(carry[q], carry[q + 1], carry[q + 2], carry[q + 3]);
        int n = run.size();
        int[] pos = new int[4 * n];
        int[] cursor = {key.lane(), key.pos()};
        for (int i = 0; i < n; i++) {
            shift(run, i, pos, key.leadC(), key.leadR());
            auto(pos, i, occ, cursor, cf, false, key.fixed());
        }
        // 次の塊が見るのはカーソルの lane の位置より先と、後ろの lane（§8.5 の 4 の疎な配置）。そこに掛かる矩形だけを渡す
        int endLane = cursor[0], endPos = cursor[1], m = 0;
        int[] out = new int[carry.length + 4 * n];
        for (int q = 0; q < carry.length; q += 4) m = keep(out, m, carry[q], carry[q + 1], carry[q + 2], carry[q + 3], endLane, endPos);
        for (int i = 0; i < n; i++) {
            int lane = cf ? pos[4 * i + GridRun.COL] : pos[4 * i + GridRun.ROW], ls = cf ? pos[4 * i + GridRun.COL_SPAN] : pos[4 * i + GridRun.ROW_SPAN];
            int p = cf ? pos[4 * i + GridRun.ROW] : pos[4 * i + GridRun.COL], sp = cf ? pos[4 * i + GridRun.ROW_SPAN] : pos[4 * i + GridRun.COL_SPAN];
            m = keep(out, m, lane, ls, p, sp, endLane, endPos);
        }
        return new GridPlaced(run, pos, key, endLane, endPos, m == 0 ? NO_CARRY : Arrays.copyOf(out, m));
    }

    /** 矩形（lane・lane の数・位置・位置の数）が終わりのカーソルの先に掛かれば {@code out} の {@code m} に足す。 */
    private static int keep(int[] out, int m, int lane, int ls, int p, int sp, int endLane, int endPos) {
        int last = lane + ls - 1;
        if (last > endLane || last == endLane && p + sp > endPos) {
            out[m++] = lane;
            out[m++] = ls;
            out[m++] = p;
            out[m++] = sp;
        }
        return m;
    }

    /** 全ての塊の始めの鍵（カーソルは暗黙のグリッドの先頭）。 */
    static Key first(int leadC, int leadR, int fixed, boolean columnFlow) {
        return new Key(0, 0, NO_CARRY, leadC, leadR, fixed, columnFlow);
    }

    /**
     * 全ての塊を 1 つの占有表で置く（§8.5。鍵を持たない容器）: 1. 両方の始点が確定した項目 2. lane だけが確定した項目（lane の中で詰める）
     * 3. 伸ばさない方の軸の数を決め 4. 残りを順に（dense は項目ごとに先頭から）。{@code fixedCount} は 1. 2. の前の伸ばさない方の軸の数。
     */
    static GridPlaced[] placeAll(GridRun[] runs, int leadC, int leadR, int fixedCount, boolean columnFlow, boolean dense) {
        int nr = runs.length;
        int[][] pos = new int[nr][];
        for (int k = 0; k < nr; k++) {
            pos[k] = new int[4 * runs[k].size()];
            for (int i = 0; i < runs[k].size(); i++) shift(runs[k], i, pos[k], leadC, leadR);
        }
        GridOccupancy occ = new GridOccupancy();
        for (int k = 0; k < nr; k++) { // 1. 両方決まっている
            for (int i = 0; i < runs[k].size(); i++) {
                if (pos[k][4 * i + GridRun.COL] != GridPlacement.AUTO && pos[k][4 * i + GridRun.ROW] != GridPlacement.AUTO) mark(occ, pos[k], i, columnFlow);
            }
        }
        for (int k = 0; k < nr; k++) { // 2. 伸ばさない方の軸だけ決まっている（その lane の中で詰める）
            int[] p = pos[k];
            for (int i = 0; i < runs[k].size(); i++) {
                int c = p[4 * i + GridRun.COL], r = p[4 * i + GridRun.ROW];
                boolean locked = columnFlow ? c != GridPlacement.AUTO && r == GridPlacement.AUTO : r != GridPlacement.AUTO && c == GridPlacement.AUTO;
                if (!locked) continue;
                int lane = columnFlow ? c : r, laneSpan = columnFlow ? p[4 * i + GridRun.COL_SPAN] : p[4 * i + GridRun.ROW_SPAN];
                int span = columnFlow ? p[4 * i + GridRun.ROW_SPAN] : p[4 * i + GridRun.COL_SPAN];
                long[] cursor = occ.cursor(lane);
                int at = occ.run(lane, laneSpan, dense ? 0 : (int) cursor[0], span, Integer.MAX_VALUE);
                set(p, i, columnFlow, lane, at);
                mark(occ, p, i, columnFlow);
                cursor[0] = at + span;
            }
        }
        for (int k = 0; k < nr; k++) { // 3. 伸ばさない方の軸の数は、2. で置いた項目を含めて決める（§8.5 の 3）
            int[] p = pos[k];
            for (int i = 0; i < runs[k].size(); i++) {
                int fixedStart = columnFlow ? p[4 * i + GridRun.ROW] : p[4 * i + GridRun.COL];
                if (fixedStart != GridPlacement.AUTO) {
                    fixedCount = Math.max(fixedCount, fixedStart + (columnFlow ? p[4 * i + GridRun.ROW_SPAN] : p[4 * i + GridRun.COL_SPAN]));
                }
            }
        }
        int fixed = Math.max(1, fixedCount);
        int[] cursor = {0, 0};
        GridPlaced[] out = new GridPlaced[nr];
        for (int k = 0; k < nr; k++) { // 4. 残り
            int[] p = pos[k];
            for (int i = 0; i < runs[k].size(); i++) {
                if (p[4 * i + GridRun.COL] != GridPlacement.AUTO && p[4 * i + GridRun.ROW] != GridPlacement.AUTO) continue;
                auto(p, i, occ, cursor, columnFlow, dense, fixed);
            }
            out[k] = new GridPlaced(runs[k], p, null, cursor[0], cursor[1], NO_CARRY);
        }
        return out;
    }

    /**
     * {@code repeat(auto-fit)} の繰り返しのうち、流れの中の項目が 1 つも重ならないトラックを取り除く（§7.2.3.2。前後の gap も 1 本に重なる
     * ので、トラックを無かったことにするのと同じ。絶対配置の子は項目に無く、トラックを使用中にしない）。全てが空なら全て取り除く。
     * 線の番号と名前は潰す前の番号のまま解き、{@link GridTracks.Template#mapLine} で写す。返り値は取り除いた数。鍵を持たない（この整形で
     * 置いた）配置の位置を書き換える。
     */
    static int collapseEmptyAutoFit(GridPlaced[] all, GridTracks.Template list, boolean columns, int lead) {
        if (list.autoFit.isEmpty()) return 0;
        int n = list.tracks.size(), f = columns ? GridRun.COL : GridRun.ROW;
        int[] cover = new int[n + 1]; // 項目がまたぐ明示的なトラックの範囲の差分（項目数 + トラック数に比例）
        for (GridPlaced p : all) {
            for (int i = 0; i < p.run.size(); i++) {
                int a = p.pos[4 * i + f] - lead, e = a + p.pos[4 * i + f + 1]; // 明示的なトラックの番号で比べる
                a = Math.max(0, a);
                e = Math.min(n, e);
                if (a >= e) continue;
                cover[a]++;
                cover[e]--;
            }
        }
        boolean[] empty = new boolean[n];
        int emptyCount = 0;
        for (int i = 0, used = 0; i < n; i++) {
            used += cover[i];
            if (used == 0 && list.autoFit.get(i)) {
                empty[i] = true;
                emptyCount++;
            }
        }
        // 全てが空でも潰す（§7.2.3.2: 潰したトラックは 0px で両側の gap も重なる。最低 1 本を残すと幅と gap が戻る）
        if (emptyCount == 0) return 0;
        int[] removedBefore = new int[n + 1];
        for (int i = 0; i < n; i++) removedBefore[i + 1] = removedBefore[i] + (empty[i] ? 1 : 0);
        for (GridPlaced p : all) {
            for (int i = 0; i < p.run.size(); i++) {
                int start = p.pos[4 * i + f] - lead, end = start + p.pos[4 * i + f + 1];
                int ns = start - removedBefore[Math.max(0, Math.min(start, n))] + lead, ne = end - removedBefore[Math.max(0, Math.min(end, n))] + lead;
                p.pos[4 * i + f] = ns;
                p.pos[4 * i + f + 1] = Math.max(1, ne - ns);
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

    /** 親と共有する軸の位置を、またがる数 {@code span} の中へ収める（明示的なグリッドの前は先頭へ。暗黙のトラックを持たない）。 */
    static void clamp(GridPlaced[] all, boolean columns, int span) {
        int f = columns ? GridRun.COL : GridRun.ROW;
        for (GridPlaced p : all) {
            for (int i = 0; i < p.run.size(); i++) {
                int start = p.pos[4 * i + f], n = p.pos[4 * i + f + 1];
                if (start < 0) {
                    n = Math.max(1, n + start);
                    start = 0;
                }
                if (start >= span) {
                    start = Math.max(0, span - 1);
                    n = 1;
                } else if (start + n > span) {
                    n = span - start;
                }
                p.pos[4 * i + f] = start;
                p.pos[4 * i + f + 1] = n;
            }
        }
    }

    /** 項目 {@code i} の線を解いた位置を写し、確定した始点を前の暗黙のトラックの数だけずらす。 */
    private static void shift(GridRun run, int i, int[] pos, int leadC, int leadR) {
        System.arraycopy(run.spec, 4 * i, pos, 4 * i, 4);
        if (pos[4 * i + GridRun.COL] != GridPlacement.AUTO) pos[4 * i + GridRun.COL] += leadC;
        if (pos[4 * i + GridRun.ROW] != GridPlacement.AUTO) pos[4 * i + GridRun.ROW] += leadR;
    }

    /**
     * 自動配置の 4（§8.5）: 項目 {@code i} を {@code cursor}（lane・位置。置いた後へ進める）から置く。伸ばさない方の軸の位置が確定していれば
     * その位置の lane を探し、dense は占有表の先頭から探す。
     */
    private static void auto(int[] p, int i, GridOccupancy occ, int[] cursor, boolean columnFlow, boolean dense, int fixed) {
        int span = columnFlow ? p[4 * i + GridRun.ROW_SPAN] : p[4 * i + GridRun.COL_SPAN];
        int laneSpan = columnFlow ? p[4 * i + GridRun.COL_SPAN] : p[4 * i + GridRun.ROW_SPAN];
        int fixedPos = columnFlow ? p[4 * i + GridRun.ROW] : p[4 * i + GridRun.COL];
        int lane, at;
        if (fixedPos != GridPlacement.AUTO) {
            at = fixedPos;
            if (dense) lane = occ.firstLaneAt(at, laneSpan, span);
            else {
                lane = fixedPos < cursor[1] ? cursor[0] + 1 : cursor[0];
                while (!occ.free(lane, laneSpan, at, span)) lane++;
            }
        } else if (dense) {
            int[] fit = occ.firstFit(laneSpan, span, fixed);
            lane = fit[0];
            at = fit[1];
        } else {
            lane = cursor[0];
            at = occ.run(lane, laneSpan, cursor[1], span, fixed);
            while (at < 0) at = occ.run(++lane, laneSpan, 0, span, fixed);
        }
        set(p, i, columnFlow, lane, at);
        mark(occ, p, i, columnFlow);
        cursor[0] = lane;
        cursor[1] = at + span;
    }

    private static void set(int[] p, int i, boolean columnFlow, int lane, int at) {
        p[4 * i + (columnFlow ? GridRun.COL : GridRun.ROW)] = lane;
        p[4 * i + (columnFlow ? GridRun.ROW : GridRun.COL)] = at;
    }

    private static void mark(GridOccupancy occ, int[] p, int i, boolean columnFlow) {
        int c = p[4 * i + GridRun.COL], cs = p[4 * i + GridRun.COL_SPAN], r = p[4 * i + GridRun.ROW], rs = p[4 * i + GridRun.ROW_SPAN];
        if (columnFlow) occ.mark(c, cs, r, rs);
        else occ.mark(r, rs, c, cs);
    }
}
