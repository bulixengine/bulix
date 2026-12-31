package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213M: 画像の 1 段の画素（変えない・書き換えた升目だけが別の配列）と、縮小した段。 */
class TexelGridTest {
    private static int[] random(Random r, int n) {
        int[] px = new int[n];
        for (int i = 0; i < n; i++) px[i] = r.nextInt() | (r.nextInt(4) == 0 ? 0 : 0xFF000000);
        return px;
    }

    private static int[] all(TexelGrid g) {
        int[] px = new int[g.width() * g.height()];
        for (int i = 0; i < px.length; i++) px[i] = g.argb(i % g.width(), i / g.width());
        return px;
    }

    @Test
    void anUpdateReplacesOnlyTheTilesItTouchesAndLeavesTheOldVersionAlone() {
        Random r = new Random(2);
        int w = 100, h = 70;
        int[] px = random(r, w * h);
        TexelGrid now = new TexelGrid(w, h, px.clone());
        for (int k = 0; k < 200; k++) {
            int x = r.nextInt(w), y = r.nextInt(h), cw = 1 + r.nextInt(Math.min(40, w - x)), ch = 1 + r.nextInt(Math.min(40, h - y));
            int[] part = random(r, cw * ch), before = px.clone();
            TexelGrid next = now.with(x, y, cw, ch, part);
            for (int i = 0; i < part.length; i++) px[(y + i / cw) * w + x + i % cw] = part[i];
            assertArrayEquals(px, all(next));
            assertArrayEquals(before, all(now), "前の版は変わらない");
            for (int ty = 0; k > 0 && ty < now.tilesY(); ty++) {
                for (int tx = 0; tx < now.tilesX(); tx++) {
                    int s = TexelGrid.tileSize();
                    boolean touched = x < (tx + 1) * s && x + cw > tx * s && y < (ty + 1) * s && y + ch > ty * s;
                    assertEquals(!touched, next.sameTile(now, tx, ty), k + ": 升目 " + tx + "," + ty);
                }
            }
            assertSame(next, next.with(x, y, cw, ch, part), "同じ値なら、同じ版");
            now = next;
        }
    }

    /** 書き換えた所だけを縮め直した段が、全体を縮め直した段と同じ（割り切れない大きさでも）。 */
    @Test
    void shrinkingOnlyTheUpdatedRegionEqualsShrinkingEverything() {
        Random r = new Random(4);
        for (int[] size : new int[][] {{64, 64}, {100, 70}, {33, 1}, {1, 7}, {65, 67}, {3, 129}}) {
            int w = size[0], h = size[1];
            TexelGrid big = new TexelGrid(w, h, random(r, w * h)), small = big.half();
            for (int k = 0; k < 60; k++) {
                int x = r.nextInt(w), y = r.nextInt(h), cw = 1 + r.nextInt(w - x), ch = 1 + r.nextInt(h - y);
                big = big.with(x, y, cw, ch, random(r, cw * ch));
                small = big.halfAfter(small, new int[] {x, y, cw, ch});
                assertArrayEquals(all(big.half()), all(small), w + "x" + h + " の " + k + " 回目");
            }
        }
    }

    /** 縮めた画素は、覆う画素の線形の光の平均。透明な画素の色は混ざらない。 */
    @Test
    void aSmallerPixelIsTheMeanLightOfThePixelsItCovers() {
        TexelGrid g = new TexelGrid(2, 2, new int[] {0xFFFFFFFF, 0xFF000000, 0xFF000000, 0xFFFFFFFF});
        assertArrayEquals(new int[] {0xFFBCBCBC}, all(g.half()));
        assertArrayEquals(new int[] {0x80C02010}, all(new TexelGrid(2, 1, new int[] {0xFFC02010, 0x0000FF00}).half()));
        assertArrayEquals(new int[] {0x0000FF00}, all(new TexelGrid(2, 1, new int[] {0x0000FF00, 0x0000FF00}).half()), "全て透明でも色は残る");
        // 3 → 1 画素: どの画素も同じ重み
        int third = LinearColor.toSrgb8(1 / 3f);
        assertArrayEquals(new int[] {0xFF000000 | third * 0x010101}, all(new TexelGrid(3, 1, new int[] {-1, 0xFF000000, 0xFF000000}).half()));
    }
}
