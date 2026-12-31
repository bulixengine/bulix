package io.github.bulixengine.core.l3_layout.grid_layout;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-333: グリッドの自動配置の占有表 {@link GridOccupancy}。セルの集合で 1 つずつ調べる素朴な探索（この試験の中で書いた独立の参照）と
 * 乱択の占有で一致すること、dense の探索が埋まった行を先頭から調べ直さず、調べる語の数が項目数に比例すること。
 */
class GridOccupancyTest {

    /** セルを 1 つずつ調べる参照（lane, pos のセルの集合）。 */
    private static final class Naive {
        final Set<Long> cells = new HashSet<>();

        void mark(int lane, int laneSpan, int pos, int span) {
            for (int l = lane; l < lane + laneSpan; l++) for (int p = pos; p < pos + span; p++) if (l >= 0 && p >= 0) cells.add(key(l, p));
        }

        boolean free(int lane, int laneSpan, int pos, int span) {
            for (int l = lane; l < lane + laneSpan; l++) for (int p = pos; p < pos + span; p++) if (cells.contains(key(l, p))) return false;
            return true;
        }

        int run(int lane, int laneSpan, int from, int span, int limit) {
            for (int p = Math.max(0, from); p + span <= limit; p++) if (free(lane, laneSpan, p, span)) return p;
            return -1;
        }

        int[] firstFit(int laneSpan, int span, int limit) {
            for (int lane = 0; ; lane++) {
                int p = run(lane, laneSpan, 0, span, limit);
                if (p >= 0) return new int[]{lane, p};
            }
        }

        int firstLaneAt(int pos, int laneSpan, int span) {
            int lane = 0;
            while (!free(lane, laneSpan, pos, span)) lane++;
            return lane;
        }

        private static long key(int l, int p) {
            return ((long) l << 32) | (p & 0xFFFFFFFFL);
        }
    }

    /** 乱択の占有（64 の境をまたぐ幅、遠い位置、負の位置を含む）で、4 つの探索が参照と一致する。 */
    @Test
    void searchesAgreeWithTheCellByCellReference() {
        Random rnd = new Random(8_11);
        for (int round = 0; round < 60; round++) {
            GridOccupancy occ = new GridOccupancy();
            Naive ref = new Naive();
            int width = 1 + rnd.nextInt(round % 3 == 0 ? 200 : 12);
            for (int k = 0; k < 120; k++) {
                int laneSpan = 1 + rnd.nextInt(3), span = 1 + rnd.nextInt(Math.min(width, 70));
                switch (rnd.nextInt(5)) {
                    case 0 -> { // 決まった位置（負の位置や遠い位置も）
                        int lane = rnd.nextInt(40) - 2, pos = rnd.nextInt(width + 80) - 2;
                        occ.mark(lane, laneSpan, pos, span);
                        ref.mark(lane, laneSpan, pos, span);
                    }
                    case 1 -> {
                        int[] got = occ.firstFit(laneSpan, span, width), want = ref.firstFit(laneSpan, span, width);
                        assertArrayEquals(want, got, "firstFit round " + round + " item " + k);
                        occ.mark(got[0], laneSpan, got[1], span);
                        ref.mark(want[0], laneSpan, want[1], span);
                    }
                    case 2 -> {
                        int pos = rnd.nextInt(width), s = Math.min(span, width - pos);
                        int got = occ.firstLaneAt(pos, laneSpan, s), want = ref.firstLaneAt(pos, laneSpan, s);
                        assertEquals(want, got, "firstLaneAt round " + round + " item " + k);
                        occ.mark(got, laneSpan, pos, s);
                        ref.mark(want, laneSpan, pos, s);
                    }
                    case 3 -> {
                        int lane = rnd.nextInt(40), from = rnd.nextInt(width + 70);
                        assertEquals(ref.run(lane, laneSpan, from, span, Integer.MAX_VALUE), occ.run(lane, laneSpan, from, span, Integer.MAX_VALUE),
                                "unbounded run round " + round + " item " + k);
                        assertEquals(ref.run(lane, laneSpan, from, span, width), occ.run(lane, laneSpan, from, span, width), "run round " + round);
                    }
                    default -> {
                        int lane = rnd.nextInt(40) - 1, pos = rnd.nextInt(width + 70) - 3;
                        assertEquals(ref.free(lane, laneSpan, pos, span), occ.free(lane, laneSpan, pos, span), "free round " + round + " item " + k);
                    }
                }
            }
        }
    }

    /**
     * 計画書 §4.5 の系列（10 列、7 個ごとに 3 列幅）を dense で置くと、調べる語の数は項目数に比例する（候補訪問の二次増加が無い）。
     * 以前の dense はセルの集合を項目ごとに先頭から 1 セルずつ調べた（項目数の二乗）。
     */
    @Test
    void denseVisitsGrowLinearly() {
        long[] visits = new long[3];
        int[] sizes = {500, 1000, 2000};
        for (int s = 0; s < sizes.length; s++) {
            GridOccupancy occ = new GridOccupancy();
            for (int i = 0; i < sizes[s]; i++) {
                int span = i % 7 == 3 ? 3 : 1;
                int[] at = occ.firstFit(1, span, 10);
                occ.mark(at[0], 1, at[1], span);
            }
            visits[s] = occ.visits;
        }
        double perItem = visits[2] / 2000.0;
        assertTrue(visits[2] < 2.4 * visits[1] && visits[1] < 2.4 * visits[0], "訪問が二次で増える: " + java.util.Arrays.toString(visits));
        assertTrue(perItem < 12, "1 件あたりの訪問が多い: " + perItem);
    }

    /** 位置を固定した dense の項目（全て 1 列目）も、埋まった行を飛ばして訪問は項目数に比例する。 */
    @Test
    void denseFixedPositionVisitsGrowLinearly() {
        long[] visits = new long[2];
        int[] sizes = {1000, 4000};
        for (int s = 0; s < sizes.length; s++) {
            GridOccupancy occ = new GridOccupancy();
            for (int i = 0; i < sizes[s]; i++) {
                int lane = occ.firstLaneAt(0, 1, 1);
                assertEquals(i, lane);
                occ.mark(lane, 1, 0, 1);
            }
            visits[s] = occ.visits;
        }
        assertTrue(visits[1] < 4.8 * visits[0], "訪問が二次で増える: " + java.util.Arrays.toString(visits));
    }
}
