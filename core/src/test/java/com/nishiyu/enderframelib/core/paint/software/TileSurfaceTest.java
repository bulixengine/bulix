package com.nishiyu.enderframelib.core.paint.software;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 保つ画素の疎なタイルの面（M3g-5 ①。計画書 §1.20 決定 CM・§3.5d）: 透明なタイルは配列を持たず、同じ色のタイルは色の 1 語だけを持ち、配列は
 * 16 KB（G1 の Humongous にならない）で空きの列から借りて返す。重ねる・写す・面を画面へ重ねる絵は、画素ごとに素直に計算した絵と一致する。
 * 姿勢で写す重ね（{@link LayerComposite#layer}）は、行のうち層に掛かる区間だけを固定小数で読んでも、全部の画素を浮動小数で読む絵と丸めの差しか
 * 違わず、層に掛かる画素を落とさない。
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

    @Test
    void compositingMatchesPerPixelSourceOver() {
        int w = 200, h = 140;
        int[] src = new int[w * h];
        fill(src, w, 0, 0, 64, 64, OPAQUE);
        fill(src, w, 64, 0, 128, 64, HALF);
        Random rnd = new Random(3);
        for (int y = 64; y < h; y++) for (int x = 0; x < w; x += 2) src[y * w + x] = premul(rnd.nextInt());
        TileSurface s = new TileSurface(w, h, new TileSurface.Pool(64));
        for (int ty = 0; ty < s.rows; ty++) for (int tx = 0; tx < s.cols; tx++) s.put(tx, ty, src, w);
        Pixmap dst = new Pixmap(w, h);
        int[] d = dst.pixels();
        for (int i = 0; i < d.length; i++) d[i] = 0xFF000000 | rnd.nextInt(0xFFFFFF);
        int[] want = d.clone();
        int x0 = 10, y0 = 5, x1 = 190, y1 = 130;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int c = src[y * w + x];
                if (c != 0) want[y * w + x] = (c >>> 24) == 0xFF ? c : SoftShapes.over(c, want[y * w + x]);
            }
        }
        s.composite(dst, x0, y0, x1, y1);
        assertArrayEquals(want, d);
    }

    /**
     * 姿勢で写す重ね: 回す・縮めた層を戻す（ぼかしの LOD）・傾ける・小数の位置へ動かす。全部の画素を浮動小数で読む素直な写しと、色の差は丸めの
     * 分（1/256 の重み）だけで、層に掛かる画素を落とさない。整数の平行移動は一致する。
     */
    @Test
    void transformedCompositingMatchesAPlainSampler() {
        int w = 150, h = 130;
        int[] src = new int[w * h];
        Random rnd = new Random(11);
        for (int y = 4; y < h - 4; y++) for (int x = 4; x < w - 4; x++) src[y * w + x] = (x / 9 + y / 7) % 3 == 0 ? OPAQUE : premul(rnd.nextInt());
        TileSurface s = new TileSurface(w, h, new TileSurface.Pool(64));
        for (int ty = 0; ty < s.rows; ty++) for (int tx = 0; tx < s.cols; tx++) s.put(tx, ty, src, w);
        double a = Math.toRadians(23);
        Matrix2D[] poses = {
                new Matrix2D(Math.cos(a), Math.sin(a), -Math.sin(a), Math.cos(a), 140.3, 20.7),
                new Matrix2D(4, 0, 0, 4, -80.5, -60.25), // 1/4 で持った層を戻す
                new Matrix2D(1, 0, 0.4, 1, 30.6, 40.2),
                new Matrix2D(-0.8, 0.1, -0.2, 0.9, 260.1, 30.9),
                new Matrix2D(1, 0, 0, 1, 37.4, 12.6),
        };
        for (Matrix2D m : poses) {
            Pixmap fast = new Pixmap(320, 240), plain = new Pixmap(320, 240);
            LayerComposite.layer(s, m, 1f, null, null, fast, 0, 0, 320, 240);
            reference(src, w, h, m, plain);
            int diff = 0, dropped = 0;
            for (int i = 0; i < fast.pixels().length; i++) {
                int f = fast.pixels()[i], p = plain.pixels()[i];
                if (p != 0 && f == 0 && (p >>> 24) > 2) dropped++;
                for (int sh = 0; sh < 32; sh += 8) diff = Math.max(diff, Math.abs(((f >>> sh) & 0xFF) - ((p >>> sh) & 0xFF)));
            }
            assertEquals(0, dropped, "層に掛かる画素を落とした: " + m);
            assertTrue(diff <= 2, "素直な写しと違う（最大 " + diff + "）: " + m);
        }
        Pixmap fast = new Pixmap(320, 240), plain = new Pixmap(320, 240);
        Matrix2D shift = new Matrix2D(1, 0, 0, 1, 37, -12);
        LayerComposite.layer(s, shift, 1f, null, null, fast, 0, 0, 320, 240);
        reference(src, w, h, shift, plain);
        assertArrayEquals(plain.pixels(), fast.pixels());
    }

    /** 全部の画素の中心を浮動小数で逆に写し、4 点を浮動小数で混ぜて重ねる（以前の写し方）。 */
    private static void reference(int[] src, int w, int h, Matrix2D toDst, Pixmap dst) {
        Matrix2D inv = toDst.invert();
        int[] d = dst.pixels();
        for (int y = 0; y < dst.height(); y++) {
            for (int x = 0; x < dst.width(); x++) {
                double u = inv.a() * (x + 0.5) + inv.c() * (y + 0.5) + inv.e() - 0.5, v = inv.b() * (x + 0.5) + inv.d() * (y + 0.5) + inv.f() - 0.5;
                if (u <= -1.0 || v <= -1.0 || u >= w || v >= h) continue;
                int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
                int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1), ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
                double fx = u - x0, fy = v - y0;
                int c = 0;
                for (int sh = 24; sh >= 0; sh -= 8) {
                    double top = ((src[ya * w + xa] >>> sh) & 0xFF) * (1 - fx) + ((src[ya * w + xb] >>> sh) & 0xFF) * fx;
                    double bot = ((src[yb * w + xa] >>> sh) & 0xFF) * (1 - fx) + ((src[yb * w + xb] >>> sh) & 0xFF) * fx;
                    c |= (int) Math.round(top * (1 - fy) + bot * fy) << sh;
                }
                if (c != 0) d[y * dst.width() + x] = SoftShapes.over(c, d[y * dst.width() + x]);
            }
        }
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
