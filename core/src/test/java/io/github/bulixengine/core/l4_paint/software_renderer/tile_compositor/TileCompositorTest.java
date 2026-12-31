package io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l3_layout.LayoutTaskPool;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.PixelBlend;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.Rows;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * 保つ層のタイルごとの合成（BX-304。計画書 §1.20 決定 CO ④・§3.5d）: 段と層を画面の 64×64 のタイルごとに作業用の画素の上で重ねる
 * {@link TileCompositor} の絵は、画素ごとに素直に計算した合成（塗りの色の上へ、段は src-over、層は画素の中心を浮動小数で逆に写して 4 点を
 * 浮動小数で混ぜ、不透明度と混合を掛ける）と丸めの差（≤ 2）しか違わず、層に掛かる画素を落とさない。どのタイルの組で重ねても、並列の数を
 * 変えても、画素はビットで同じ（差分のフレームと全面のフレームが一致する）。
 */
class TileCompositorTest {
    private static final int CLEAR = 0xFF203040;

    @AfterEach
    void restoreWorkers() {
        LayoutTaskPool.setWorkerThreads(LayoutTaskPool.defaultThreads());
    }

    /** 回す・縮めた層を戻す・傾ける・裏返す・90° 回す（行の上で u が動かない）・小数と整数の平行移動・画面の外へはみ出す・半透明と混合。 */
    @Test
    void segmentsAndLayersMatchAPlainPerPixelCompositor() {
        for (int clear : new int[]{CLEAR, 0x80101010, 0}) {
            Scene sc = scene(300, 200, 21);
            Pixmap fast = new Pixmap(sc.w, sc.h);
            sc.compose(new TileCompositor(sc.w, sc.h), fast, clear, null);
            Pixmap plain = new Pixmap(sc.w, sc.h);
            sc.reference(plain, clear);
            int diff = 0, dropped = 0;
            for (int i = 0; i < fast.pixels().length; i++) {
                int f = fast.pixels()[i], p = plain.pixels()[i];
                if (p != clear && f == clear && Math.abs((p >>> 24) - (clear >>> 24)) > 2) dropped++;
                for (int s = 0; s < 32; s += 8) diff = Math.max(diff, Math.abs(((f >>> s) & 0xFF) - ((p >>> s) & 0xFF)));
            }
            assertEquals(0, dropped, "層に掛かる画素を落とした（塗り " + Integer.toHexString(clear) + "）");
            assertTrue(diff <= 2, "素直な合成と違う（最大 " + diff + "。塗り " + Integer.toHexString(clear) + "）");
        }
    }

    /** どのタイルの組で重ねても、全面で重ねた絵の同じタイルとビットで同じ（差分のフレームの重ねが全面のフレームと一致する）。重ねないタイルは触らない。 */
    @Test
    void anyTileSubsetGivesTheSamePixelsAsTheWholeScreen() {
        Scene sc = scene(300, 200, 5);
        TileCompositor tc = new TileCompositor(sc.w, sc.h);
        Pixmap whole = new Pixmap(sc.w, sc.h);
        sc.compose(tc, whole, CLEAR, null);
        Random rnd = new Random(9);
        int cols = (sc.w + 63) / 64, rows = (sc.h + 63) / 64;
        for (int round = 0; round < 6; round++) {
            boolean[] pick = new boolean[cols * rows];
            for (int t = 0; t < pick.length; t++) pick[t] = rnd.nextInt(3) == 0;
            Pixmap part = new Pixmap(sc.w, sc.h);
            int[] p = part.pixels();
            for (int i = 0; i < p.length; i++) p[i] = rnd.nextInt();
            int[] before = p.clone();
            sc.compose(tc, part, CLEAR, pick);
            for (int y = 0; y < sc.h; y++) {
                for (int x = 0; x < sc.w; x++) {
                    int i = y * sc.w + x;
                    int want = pick[(y / 64) * cols + x / 64] ? whole.pixels()[i] : before[i];
                    assertEquals(want, p[i], "(" + x + ", " + y + ")");
                }
            }
        }
    }

    /** 並列の数を変えても画素はビットで同じ（タイルは互いに触れない）。1 本の合成は確保しない（作業用のタイルは使い回す）。 */
    @Test
    void lanesDoNotChangePixelsAndOneLaneDoesNotAllocate() {
        Scene sc = scene(900, 600, 3);
        TileCompositor tc = new TileCompositor(sc.w, sc.h);
        LayoutTaskPool.setWorkerThreads(1);
        Pixmap one = new Pixmap(sc.w, sc.h);
        for (int i = 0; i < 3; i++) sc.compose(tc, one, CLEAR, null);
        var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long t0 = mx.getCurrentThreadAllocatedBytes();
        tc.run(one, CLEAR, 0); // 登録は前のフレームのまま: 重ねるだけ
        long allocated = mx.getCurrentThreadAllocatedBytes() - t0;
        assertTrue(allocated < 256, "1 本の合成が確保した: " + allocated + " B");
        LayoutTaskPool.setWorkerThreads(Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors())));
        Pixmap many = new Pixmap(sc.w, sc.h);
        sc.compose(tc, many, CLEAR, null);
        assertArrayEquals(one.pixels(), many.pixels());
        assertTrue(tc.bytes() <= 4L * TileSurface.AREA * Rows.MAX_LANES, "作業用の画素は並列の数 × 16 KB まで");
    }

    /** 層の中に 4 点が全て入る列の区間（境界抜きの内側の道）: 1 次式 {@code s + ds·k} が {@code [lo, hi)} に入る {@code k ∈ [0, n)} と一致する。 */
    @Test
    void innerSpanMatchesBruteForce() {
        Random rnd = new Random(17);
        for (int i = 0; i < 200_000; i++) {
            long s = rnd.nextInt(1 << 24) - (1 << 23), lo = 0, hi = rnd.nextInt(1 << 22) + 1;
            long ds = switch (rnd.nextInt(4)) {
                case 0 -> 0;
                case 1 -> rnd.nextInt(1 << 17) - (1 << 16);
                case 2 -> rnd.nextInt(1 << 25) - (1 << 24);
                default -> rnd.nextBoolean() ? 65536 : -65536;
            };
            int n = 1 + rnd.nextInt(80);
            int first = -1, last = -1;
            for (int k = 0; k < n; k++) {
                long v = s + ds * k;
                if (v >= lo && v < hi) {
                    if (first < 0) first = k;
                    last = k;
                }
            }
            long from = LayerComposite.from(s, ds, lo, hi), to = LayerComposite.to(s, ds, lo, hi, n);
            if (first < 0) {
                assertTrue(Math.min(n, from) >= to, "空のはず: s=" + s + " ds=" + ds + " hi=" + hi + " n=" + n);
            } else {
                assertEquals(first, from, "始まり: s=" + s + " ds=" + ds + " hi=" + hi + " n=" + n);
                assertEquals(last + 1, to, "終わり: s=" + s + " ds=" + ds + " hi=" + hi + " n=" + n);
            }
        }
    }

    // ---- 場面 ----

    private record Layer(TileSurface tiles, int[] src, int lw, int lh, Matrix2D pose, float opacity, BlendMode blend, int[] bounds) {}

    private static final class Scene {
        final int w, h;
        final TileSurface[] segs;
        final int[][] segPx;
        final Layer[] layers;

        Scene(int w, int h, TileSurface[] segs, int[][] segPx, Layer[] layers) {
            this.w = w;
            this.h = h;
            this.segs = segs;
            this.segPx = segPx;
            this.layers = layers;
        }

        /** 段 0・層 0・段 1・層 1・…の順に登録して重ねる（{@code pick} が null なら全部のタイル、そうでなければ真のタイルだけ）。 */
        void compose(TileCompositor tc, Pixmap dst, int clear, boolean[] pick) {
            tc.begin();
            for (int e = 0; e < segs.length; e++) {
                tc.segment(segs[e]);
                if (e < layers.length) {
                    Layer l = layers[e];
                    tc.layer(l.tiles, l.pose, l.opacity, l.blend, null, l.bounds);
                }
            }
            if (pick == null) {
                tc.allTiles();
            } else {
                int cols = (w + 63) / 64;
                for (int t = 0; t < pick.length; t++) if (pick[t]) tc.tile(t % cols, t / cols);
            }
            tc.run(dst, clear, 0);
        }

        /** 画素ごとに素直に計算した合成（浮動小数で写して混ぜる）。 */
        void reference(Pixmap dst, int clear) {
            int[] d = dst.pixels();
            Arrays.fill(d, clear);
            for (int e = 0; e < segs.length; e++) {
                for (int i = 0; i < d.length; i++) if (segPx[e][i] != 0) d[i] = SoftShapes.over(segPx[e][i], d[i]);
                if (e >= layers.length) continue;
                Layer l = layers[e];
                if (l.bounds == null) continue;
                Matrix2D inv = l.pose.invert();
                for (int y = l.bounds[1]; y < l.bounds[3]; y++) {
                    for (int x = l.bounds[0]; x < l.bounds[2]; x++) {
                        double u = inv.a() * (x + 0.5) + inv.c() * (y + 0.5) + inv.e() - 0.5, v = inv.b() * (x + 0.5) + inv.d() * (y + 0.5) + inv.f() - 0.5;
                        if (u <= -1.0 || v <= -1.0 || u >= l.lw || v >= l.lh) continue;
                        int c = plainBilinear(l.src, l.lw, l.lh, u, v);
                        if (c == 0) continue;
                        c = SoftShapes.scalePremul(c, l.opacity);
                        int o = y * w + x;
                        d[o] = l.blend == null ? SoftShapes.over(c, d[o]) : PixelBlend.blend(l.blend, c, d[o]);
                    }
                }
            }
        }
    }

    private static int plainBilinear(int[] src, int w, int h, double u, double v) {
        int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1), ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        double fx = u - x0, fy = v - y0;
        int c = 0;
        for (int s = 24; s >= 0; s -= 8) {
            double top = ((src[ya * w + xa] >>> s) & 0xFF) * (1 - fx) + ((src[ya * w + xb] >>> s) & 0xFF) * fx;
            double bot = ((src[yb * w + xa] >>> s) & 0xFF) * (1 - fx) + ((src[yb * w + xb] >>> s) & 0xFF) * fx;
            c |= (int) Math.round(top * (1 - fy) + bot * fy) << s;
        }
        return c;
    }

    /** 段 3 枚（不透明の模様・単色と透明のタイル・まばらな半透明）と、その間の層（姿勢の種類を全部）。 */
    private static Scene scene(int w, int h, long seed) {
        Random rnd = new Random(seed);
        TileSurface.Pool pool = new TileSurface.Pool(1024);
        int nSeg = 8;
        TileSurface[] segs = new TileSurface[nSeg];
        int[][] segPx = new int[nSeg][];
        for (int e = 0; e < nSeg; e++) {
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int c;
                    if (e == 0) c = (x / 64 + y / 64) % 3 == 0 ? 0xFF406080 : 0xFF000000 | (x * 3 & 0xFF) << 16 | (y * 5 & 0xFF) << 8 | ((x ^ y) & 0xFF);
                    else if (e == 1) c = x < 64 ? 0x80402010 : 0;
                    else c = ((x / 23 + y / 17 + e) % 9 == 0) ? premul(0xA0000000 | rnd.nextInt(0xFFFFFF)) : 0;
                    px[y * w + x] = c;
                }
            }
            segs[e] = surface(px, w, h, pool);
            segPx[e] = px;
        }
        double a = Math.toRadians(23);
        Matrix2D[] poses = {
                new Matrix2D(Math.cos(a), Math.sin(a), -Math.sin(a), Math.cos(a), 140.3, 20.7),
                new Matrix2D(4, 0, 0, 4, -80.5, -60.25), // 1/4 で持った層を戻す（ぼかしの LOD）
                new Matrix2D(1, 0, 0.4, 1, 30.6, 40.2),
                new Matrix2D(-0.8, 0.1, -0.2, 0.9, 260.1, 30.9), // 裏返す
                new Matrix2D(0, 1, -1, 0, 200.25, -10.5), // 90°: 行の上で u が動かない
                new Matrix2D(1, 0, 0, 1, 37.4, 12.6),
                new Matrix2D(1, 0, 0, 1, -37, 70), // 整数の平行移動（左へはみ出す）
        };
        float[] opacity = {1f, 0.7f, 1f, 0.45f, 1f, 0.9f, 1f};
        BlendMode[] blend = {null, null, BlendMode.MULTIPLY, null, BlendMode.SCREEN, null, null};
        Layer[] layers = new Layer[poses.length];
        for (int i = 0; i < poses.length; i++) {
            int lw = 90 + 17 * i, lh = 70 + 11 * i;
            int[] src = new int[lw * lh];
            for (int y = 3; y < lh - 3; y++) {
                for (int x = 3; x < lw - 3; x++) {
                    src[y * lw + x] = (x / 9 + y / 7 + i) % 3 == 0 ? 0xFF336699 : (x / 40 + y / 40) % 2 == 0 ? 0xC0601020 : premul(rnd.nextInt());
                }
            }
            layers[i] = new Layer(surface(src, lw, lh, pool), src, lw, lh, poses[i], opacity[i], blend[i], bounds(poses[i], lw, lh, w, h));
        }
        return new Scene(w, h, segs, segPx, layers);
    }

    private static TileSurface surface(int[] px, int w, int h, TileSurface.Pool pool) {
        TileSurface s = new TileSurface(w, h, pool);
        for (int ty = 0; ty < s.rows; ty++) for (int tx = 0; tx < s.cols; tx++) s.put(tx, ty, px, w);
        return s;
    }

    /** 層の画素を写した画面の範囲（縁に 1 画素。{@code RetainedLayers#screenBounds} と同じ）。 */
    private static int[] bounds(Matrix2D m, int lw, int lh, int w, int h) {
        double minX = 1e9, minY = 1e9, maxX = -1e9, maxY = -1e9;
        for (int k = 0; k < 4; k++) {
            double u = (k & 1) * lw, v = (k >> 1) * lh;
            double x = m.a() * u + m.c() * v + m.e(), y = m.b() * u + m.d() * v + m.f();
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
        }
        int x0 = Math.max(0, (int) Math.floor(minX) - 1), y0 = Math.max(0, (int) Math.floor(minY) - 1);
        int x1 = Math.min(w, (int) Math.ceil(maxX) + 1), y1 = Math.min(h, (int) Math.ceil(maxY) + 1);
        return x1 > x0 && y1 > y0 ? new int[]{x0, y0, x1, y1} : null;
    }

    private static int premul(int c) {
        int a = c >>> 24;
        return a << 24 | (((c >>> 16) & 0xFF) * a / 255) << 16 | (((c >>> 8) & 0xFF) * a / 255) << 8 | ((c & 0xFF) * a / 255);
    }
}
