package io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.gpu.GpuFrame;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * BX-276: 描き直す範囲を GPU の鋏の塊にまとめる {@link ScissorSet} の約束。①塊は互いに重ならない（装置は描く命令を矩形ごとに繰り返すので、重なると
 * 同じ画素へ 2 度重ねる）②足した画素は全てどれかの塊の中 ③塊は {@link ScissorSet#MAX} 個まで ④離れた範囲は別の塊のまま（1 つの外接矩形にしない）。
 */
class ScissorSetTest {
    private static final int W = 96, H = 64;

    private static ScissorSet of(int[]... rects) {
        ScissorSet s = new ScissorSet();
        s.reset(W, H);
        for (int[] r : rects) s.add(r[0], r[1], r[2], r[3]);
        return s;
    }

    @Test
    void distantRangesStaySeparateAndTouchingOnesAreNotMerged() {
        ScissorSet s = of(new int[]{0, 0, 10, 10}, new int[]{80, 50, 90, 60}, new int[]{10, 0, 20, 10});
        assertEquals(3, s.size(), "離れた矩形・接するだけの矩形は合わせない");
        assertEquals(300, s.area());
        assertArrayEquals(new int[]{0, 0, 10, 10, 80, 50, 10, 10, 10, 0, 10, 10}, s.toScissor());
    }

    @Test
    void overlappingRangesMergeIntoTheirBoundsAndTheMergeCascades() {
        // a と c は離れているが、b を足すと a と合わさった外接矩形が c と重なる → 3 つとも 1 つの塊
        ScissorSet s = of(new int[]{0, 0, 10, 10}, new int[]{20, 15, 30, 25}, new int[]{5, 5, 22, 18});
        assertEquals(1, s.size(), "合わせた塊が重なれば続けて合わせる");
        assertArrayEquals(new int[]{0, 0, 30, 25}, s.toScissor());
    }

    @Test
    void rangesBeyondTheLimitMergeTheCheapestPair() {
        ScissorSet s = new ScissorSet();
        s.reset(W, H);
        for (int i = 0; i < ScissorSet.MAX; i++) s.add(i % 8 * 12, i / 8 * 8, i % 8 * 12 + 4, i / 8 * 8 + 4); // 4×4 を 12 px・8 px おきの格子に
        assertEquals(ScissorSet.MAX, s.size());
        int lastY = (ScissorSet.MAX - 1) / 8 * 8; // 最後の行の y
        s.add(2, 56, 6, 60); // 上限を超える 1 つ: 最後の行の左端の塊の真下（合わせて増える面積はどの塊とも違う）
        assertEquals(ScissorSet.MAX, s.size(), "上限を超えない");
        assertEquals((ScissorSet.MAX - 1) * 16 + 6L * (60 - lastY), s.area(), "合わせて増える面積が最も小さい塊（真上の塊）と合わせる");
        assertTrue(covers(s, 2, 56, 6, 60) && covers(s, 0, lastY, 4, lastY + 4));
    }

    @Test
    void emptyAndOffTargetRangesAreIgnoredOrClipped() {
        ScissorSet s = of(new int[]{5, 5, 5, 9}, new int[]{-20, -20, -10, -10}, new int[]{90, 60, 200, 200});
        assertEquals(1, s.size());
        assertArrayEquals(new int[]{90, 60, 6, 4}, s.toScissor(), "描画先の外は切る");
        s.reset(W, H);
        assertTrue(s.isEmpty());
        assertEquals(0, s.toScissor().length);
    }

    /** 乱数の範囲で ①〜③ を全画素で確かめる（RHI の検査 {@link GpuFrame#scissorRects} も通る）。 */
    @Test
    void randomRangesAreCoveredByDisjointRectsWithinTheLimit() {
        for (long seed = 1; seed <= 400; seed++) {
            SplittableRandom rnd = new SplittableRandom(seed);
            ScissorSet s = new ScissorSet();
            s.reset(W, H);
            boolean[] want = new boolean[W * H];
            int n = 1 + rnd.nextInt(24);
            for (int i = 0; i < n; i++) {
                int x0 = rnd.nextInt(-8, W), y0 = rnd.nextInt(-8, H);
                int x1 = x0 + rnd.nextInt(0, 30), y1 = y0 + rnd.nextInt(0, 20);
                s.add(x0, y0, x1, y1);
                for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) want[y * W + x] = true;
            }
            int[] sc = s.toScissor();
            assertTrue(s.size() <= ScissorSet.MAX, "種 " + seed + ": 塊が多い " + s.size());
            if (sc.length > 0) assertEquals(s.size(), GpuFrame.scissorRects(sc, W, H), "種 " + seed);
            int[] hits = new int[W * H];
            for (int o = 0; o < sc.length; o += 4) {
                for (int y = sc[o + 1]; y < sc[o + 1] + sc[o + 3]; y++) for (int x = sc[o]; x < sc[o] + sc[o + 2]; x++) hits[y * W + x]++;
            }
            long covered = 0;
            for (int i = 0; i < W * H; i++) {
                assertTrue(hits[i] <= 1, "種 " + seed + ": 塊が重なる画素 " + (i % W) + "," + (i / W));
                if (want[i]) assertEquals(1, hits[i], "種 " + seed + ": 足した画素が塊の外 " + (i % W) + "," + (i / W));
                covered += hits[i];
            }
            assertEquals(s.area(), covered, "種 " + seed);
        }
    }

    @Test
    void growWidensEachRectAndMergesTheOnesThatNowOverlap() {
        int[] sc = {10, 10, 4, 4, 17, 10, 4, 4, 60, 40, 4, 4, 0, 0, 2, 2}; // 1 つ目と 2 つ目の間は 3 px
        int[] g = ScissorSet.grow(sc, 2, W, H);
        assertEquals(3 * 4, g.length, "2 px 広げて重なった 2 つを合わせる: " + java.util.Arrays.toString(g));
        assertEquals(3, GpuFrame.scissorRects(g, W, H));
        int[] want = {8, 8, 15, 8, 58, 38, 8, 8, 0, 0, 4, 4};
        assertEquals(sum(want), sum(g), "広げた後の面積: " + java.util.Arrays.toString(g));
    }

    @Test
    void intersectKeepsOnlyTheOverlappingPieces() {
        int[] sc = {0, 0, 10, 10, 20, 0, 10, 10, 50, 50, 5, 5};
        assertArrayEquals(new int[]{5, 2, 5, 6, 20, 2, 3, 6}, ScissorSet.intersect(sc, new int[]{5, 2, 18, 6}));
        assertEquals(0, ScissorSet.intersect(sc, new int[]{12, 30, 4, 4}).length, "交わらなければ空");
    }

    private static boolean covers(ScissorSet s, int x0, int y0, int x1, int y1) {
        for (int k = 0; k < s.size(); k++) {
            if (s.x0(k) <= x0 && s.y0(k) <= y0 && s.x1(k) >= x1 && s.y1(k) >= y1) return true;
        }
        return false;
    }

    private static long sum(int[] sc) {
        long a = 0;
        for (int o = 0; o < sc.length; o += 4) a += (long) sc[o + 2] * sc[o + 3];
        return a;
    }

    /** 辺を丸ごと共有して接する塊は {@link ScissorSet#joinAligned} で合わせる（面積は変わらない）。辺の一部だけ接する塊・離れた塊は合わせない。 */
    @Test
    void joinAlignedMergesOnlyBlocksSharingAWholeEdge() {
        ScissorSet s = of(new int[]{0, 0, 16, 16}, new int[]{16, 0, 32, 16}, new int[]{32, 0, 48, 16}, new int[]{0, 16, 48, 32},
                new int[]{64, 0, 80, 8}, new int[]{80, 0, 96, 16});
        long area = s.area();
        s.joinAligned();
        assertEquals(area, s.area(), "合わせても面積は同じ");
        assertEquals(3, s.size(), "横の 3 つ → 1 つ、それと下の帯 → 1 つ。高さの違う 2 つは合わせない");
        java.util.Set<String> got = new java.util.TreeSet<>();
        int[] sc = s.toScissor();
        for (int o = 0; o < sc.length; o += 4) got.add(sc[o] + "," + sc[o + 1] + "," + sc[o + 2] + "," + sc[o + 3]);
        assertEquals(java.util.Set.of("0,0,48,32", "64,0,16,8", "80,0,16,16"), got);
    }
}
