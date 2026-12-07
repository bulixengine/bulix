package com.nishiyu.enderframelib.core.paint.software;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 保つ画素の疎なタイルの面（M3g-5 ①。計画書 §1.20 決定 CM・§3.5d）: 透明なタイルは配列を持たず、同じ色のタイルは色の 1 語だけを持ち、配列は
 * 16 KB（G1 の Humongous にならない）で空きの列から借りて返す。重ねる・写す絵は、画素ごとに素直に計算した絵と一致する。面を画面へ重ねる
 * 合成は {@code TileCompositorTest}。
 */
class TileSurfaceTest {
    private static final int OPAQUE = 0xFF336699, HALF = 0x80402010;

    @Test
    void transparentAndUniformTilesHoldNoArrays() {
        int w = 150, h = 100; // 3 × 2 タイル（右の列は幅 22、下の行は高さ 36）
        int[] src = new int[w * h];
        fill(src, w, 64, 0, 128, 64, OPAQUE); // (1,0) は不透明の単色
        for (int y = 0; y < 64; y++) for (int x = 128; x < 150; x++) src[y * w + x] = 0xFF000000 | (x * 7 << 8) | y; // (2,0) は模様
        fill(src, w, 0, 64, 64, 100, HALF); // (0,1) は半透明の単色
        fill(src, w, 64, 64, 128, 100, OPAQUE);
        src[80 * w + 100] = HALF; // (1,1) は 1 画素だけ違う
        TileSurface.Pool pool = new TileSurface.Pool(64);
        TileSurface s = new TileSurface(w, h, pool);
        assertEquals(3, s.cols);
        assertEquals(2, s.rows);
        for (int ty = 0; ty < s.rows; ty++) for (int tx = 0; tx < s.cols; tx++) s.put(tx, ty, src, w);
        assertTrue(s.isClear(0, 0) && s.isClear(2, 1), "透明なタイルは何も持たない");
        assertEquals(2, s.solidTiles(), "単色のタイルは色だけを持つ");
        assertEquals(2, s.filledTiles(), "模様のタイルだけが配列を持つ");
        assertEquals(2L * 4 * TileSurface.AREA, s.bytes());
        assertTrue(4L * TileSurface.AREA <= 512 * 1024, "タイルの配列は G1 の最小の領域（1 MB）の半分に収まる");
        assertArrayEquals(src, copy(s));
        // 描き直した範囲のタイルを消すと配列は空きへ戻り、次の面が使い回す
        DamageRegion d = new DamageRegion();
        d.reset(w, h);
        d.add(130, 10, 140, 20);
        d.seal();
        s.clearTiles(d);
        assertTrue(s.isClear(2, 0));
        assertEquals(1, s.filledTiles());
        assertEquals(1, pool.idle());
    }

    @Test
    void overMergesSourceOverAndCollapsesBackToOneColor() {
        int w = 64, h = 64;
        TileSurface.Pool pool = new TileSurface.Pool(64);
        TileSurface s = new TileSurface(w, h, pool);
        int[] base = new int[w * h];
        fill(base, w, 0, 0, w, h, HALF);
        s.put(0, 0, base, w);
        int[] top = new int[w * h];
        Random rnd = new Random(7);
        for (int i = 0; i < top.length; i += 3) top[i] = premul(rnd.nextInt());
        s.over(0, 0, top, w);
        int[] want = new int[w * h];
        for (int i = 0; i < want.length; i++) want[i] = top[i] == 0 ? HALF : (top[i] >>> 24) == 0xFF ? top[i] : SoftShapes.over(top[i], HALF);
        assertArrayEquals(want, copy(s));
        assertEquals(1, s.filledTiles());
        // 不透明な単色で全部を覆うと、配列を返して色の 1 語に戻る
        int[] cover = new int[w * h];
        fill(cover, w, 0, 0, w, h, OPAQUE);
        s.over(0, 0, cover, w);
        assertEquals(0, s.filledTiles());
        assertEquals(1, s.solidTiles());
        assertEquals(OPAQUE, s.get(10, 10));
        // 何も重ねないなら何も変わらない
        s.over(0, 0, new int[w * h], w);
        assertEquals(OPAQUE, s.get(63, 63));
    }

    @Test
    void thePoolKeepsOnlyWhatOneFrameBorrowed() {
        TileSurface.Pool pool = new TileSurface.Pool(64);
        TileSurface s = new TileSurface(320, 64, pool); // 5 タイル
        int[] src = new int[320 * 64];
        for (int i = 0; i < src.length; i++) src[i] = 0xFF000000 | i;
        for (int tx = 0; tx < 5; tx++) s.put(tx, 0, src, 320);
        s.clearAll();
        pool.trim(); // このフレームに 5 枚借りた: 次のフレームも同じだけ借りる見込みで持ち越す
        assertEquals(5, pool.idle());
        for (int tx = 0; tx < 2; tx++) s.put(tx, 0, src, 320);
        pool.trim(); // 2 枚だけ借りた: 余った空きは放す
        assertEquals(2, pool.idle());
        pool.trim(); // 何も借りないフレーム
        assertEquals(0, pool.idle());
        assertEquals(0L, pool.bytes());
        // 上限（画面 1 枚分のタイル）を越えて借りたフレームの後は上限まで
        TileSurface.Pool small = TileSurface.Pool.forScreen(130, 64); // 3 タイル
        TileSurface t = new TileSurface(320, 64, small);
        for (int tx = 0; tx < 5; tx++) t.put(tx, 0, src, 320);
        t.clearAll();
        small.trim();
        assertEquals(3, small.idle());
        // 全面で描き直すフレームが続くと画面 1 枚分のタイルを借りるので、それだけ持ち越す（毎フレーム確保し直さない）
        int wide = 100 * TileSurface.SIZE;
        TileSurface.Pool screen = TileSurface.Pool.forScreen(wide, 64);
        TileSurface u = new TileSurface(wide, 64, screen);
        int[] row = new int[wide * 64];
        for (int i = 0; i < row.length; i++) row[i] = 0xFF000000 | i;
        for (int tx = 0; tx < 100; tx++) u.put(tx, 0, row, wide);
        u.clearAll();
        screen.trim();
        assertEquals(100, screen.idle());
    }

    private static int[] copy(TileSurface s) {
        int[] out = new int[s.width * s.height];
        s.copyTo(out, s.width);
        return out;
    }

    private static void fill(int[] px, int w, int x0, int y0, int x1, int y1, int c) {
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) px[y * w + x] = c;
    }

    /** 乱数の色を事前乗算にする。 */
    private static int premul(int c) {
        int a = c >>> 24;
        int r = ((c >>> 16) & 0xFF) * a / 255, g = ((c >>> 8) & 0xFF) * a / 255, b = (c & 0xFF) * a / 255;
        return a << 24 | r << 16 | g << 8 | b;
    }
}
