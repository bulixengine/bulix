package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.css.FilterList;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CPU のぼかし（M3g-4 ②。{@link Blur}・{@link LayerFx}）: 比べる相手は、倍精度で一から書いたガウスの畳み込み（片側 4σ・縁は端の画素）で、
 * 以前の描画器の経路ではない（運用ルール 6）。σ &lt; 12 は画面の格子のガウス、σ ≥ 12 は縮めた格子（1/2〜1/8）のガウスを双一次で戻すので
 * 許す差が違う。ほかに、結果が描いた範囲の取り方に依らない（差分の描き直しで継ぎ目が出ない）・かけるたびに確保しない。
 */
class BlurTest {
    private static final double[] IDENTITY = {1, 0, 0, 1};
    private static final int W = 320, H = 200;

    /** 色と透明さの違う矩形と円を描いた絵（事前乗算）。描いた範囲は {@code {16, 12, 300, 190}}。 */
    static Pixmap scene() {
        Pixmap pm = new Pixmap(W, H);
        int[] px = pm.pixels();
        for (int y = 20; y < 120; y++) for (int x = 30; x < 150; x++) px[y * W + x] = 0xFFCC3366;
        for (int y = 60; y < 180; y++) for (int x = 100; x < 290; x++) px[y * W + x] = Pixmap.premultiply(0x8033AAFF);
        for (int y = 12; y < 190; y++) {
            for (int x = 16; x < 300; x++) {
                double d = Math.hypot(x + 0.5 - 220, y + 0.5 - 70);
                if (d < 45) px[y * W + x] = com.nishiyu.enderframelib.core.paint.emit.SoftShapes.over(Pixmap.premultiply(0xC0FFE040), px[y * W + x]);
            }
        }
        return pm;
    }

    /** 倍精度のガウス（片側 ⌈4σ⌉ 点・重みの和で割る・縁は端の画素）を横と縦にかけた事前乗算の各成分（0〜255 の実数）。 */
    static double[][] reference(Pixmap pm, double sigma) {
        int r = (int) Math.ceil(4 * sigma);
        double[] k = new double[r + 1];
        double sum = 0;
        for (int i = 0; i <= r; i++) {
            k[i] = Math.exp(-0.5 * i * i / (sigma * sigma));
            sum += i == 0 ? k[i] : 2 * k[i];
        }
        double[][] out = new double[4][W * H], tmp = new double[4][W * H];
        int[] px = pm.pixels();
        for (int c = 0; c < 4; c++) {
            int shift = 24 - 8 * c;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    double s = 0;
                    for (int i = -r; i <= r; i++) s += k[Math.abs(i)] * ((px[y * W + Math.clamp(x + i, 0, W - 1)] >>> shift) & 0xFF);
                    tmp[c][y * W + x] = s / sum;
                }
            }
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    double s = 0;
                    for (int i = -r; i <= r; i++) s += k[Math.abs(i)] * tmp[c][Math.clamp(y + i, 0, H - 1) * W + x];
                    out[c][y * W + x] = s / sum;
                }
            }
        }
        return out;
    }

    /** {@code {最大の差, 平均の差}}（各成分の、全画素での）。 */
    static double[] diff(Pixmap pm, double[][] ref) {
        int[] px = pm.pixels();
        double worst = 0, total = 0;
        for (int i = 0; i < W * H; i++) {
            for (int c = 0; c < 4; c++) {
                double d = Math.abs(((px[i] >>> (24 - 8 * c)) & 0xFF) - ref[c][i]);
                worst = Math.max(worst, d);
                total += d;
            }
        }
        return new double[]{worst, total / (4.0 * W * H)};
    }

    private static double[] blurred(float sigma) {
        Pixmap pm = scene();
        double[][] ref = reference(pm, sigma);
        LayerFx.filter(pm, new int[]{16, 12, 300, 190}, List.of(FilterOp.blur(sigma)), IDENTITY, new FilterScratch());
        return diff(pm, ref);
    }

    @Test
    void smallSigmaMatchesTheGaussian() {
        for (float sigma : new float[]{0.7f, 2f, 5f, 11f}) {
            double[] d = blurred(sigma);
            assertTrue(d[0] <= 2.0, "σ=" + sigma + " の最大の差 " + d[0]);
            assertTrue(d[1] < 0.3, "σ=" + sigma + " の平均の差 " + d[1]);
        }
    }

    /** σ ≥ 12 は縮めた格子（1/2〜1/8）でぼかして双一次で戻す: ガウスとの差は 3%（約 7.6）以内で、平均は 0.6 未満（実測は最大 4.9・平均 0.37）。 */
    @Test
    void largeSigmaOnTheReducedGridStaysCloseToTheGaussian() {
        for (float sigma : new float[]{12f, 16f, 24f, 30f, 60f}) {
            double[] d = blurred(sigma);
            System.out.println("blur σ=" + sigma + " 縮める倍率 " + Blur.lod(sigma) + ": 最大の差 " + String.format("%.2f", d[0]) + " 平均 " + String.format("%.3f", d[1]));
            assertTrue(d[0] <= 0.03 * 255, "σ=" + sigma + " の最大の差 " + d[0]);
            assertTrue(d[1] < 0.6, "σ=" + sigma + " の平均の差 " + d[1]);
        }
        assertEquals(1, Blur.lod(11.9f));
        assertEquals(2, Blur.lod(12f));
        assertEquals(2, Blur.lod(23.9f));
        assertEquals(4, Blur.lod(24f));
        assertEquals(8, Blur.lod(48f));
        assertEquals(8, Blur.lod(400f), "縮めるのは 1/8 まで");
    }

    /** 結果は描いた範囲の取り方に依らない（升は画面の原点から切る。差分で描き直した層に継ぎ目が出ない）。 */
    @Test
    void resultDoesNotDependOnTheRegion() {
        for (float sigma : new float[]{3f, 16f, 40f}) {
            Pixmap tight = scene(), loose = scene();
            int[] a = LayerFx.filter(tight, new int[]{16, 12, 300, 190}, List.of(FilterOp.blur(sigma)), IDENTITY, new FilterScratch());
            LayerFx.filter(loose, new int[]{0, 0, W, H}, List.of(FilterOp.blur(sigma)), IDENTITY, new FilterScratch());
            assertArrayEquals(loose.pixels(), tight.pixels(), "σ=" + sigma + " の結果が範囲で変わった");
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    if (x >= a[0] && x < a[2] && y >= a[1] && y < a[3]) continue;
                    assertEquals(0, tight.pixels()[y * W + x], "σ=" + sigma + " 返した範囲の外は透明 (" + x + "," + y + ")");
                }
            }
        }
    }

    /** 事前乗算の色はアルファを越えない（各通りが単調な平均なので、丸めても越えない）。 */
    @Test
    void premultipliedColorsStayUnderAlpha() {
        for (float sigma : new float[]{1.5f, 7f, 20f, 70f}) {
            Pixmap pm = scene();
            LayerFx.filter(pm, new int[]{16, 12, 300, 190}, List.of(FilterOp.blur(sigma)), IDENTITY, new FilterScratch());
            for (int c : pm.pixels()) {
                int a = c >>> 24;
                assertTrue(((c >> 16) & 0xFF) <= a && ((c >> 8) & 0xFF) <= a && (c & 0xFF) <= a, "σ=" + sigma + ": " + Integer.toHexString(c));
            }
        }
    }

    /** 影は形のアルファをぼかしてずらし、色を付けて下に敷く（ずらした先の縁の外は透明、元の形の上は元の色）。 */
    @Test
    void dropShadowIsShiftedBlurredAlphaUnderTheSource() {
        Pixmap pm = new Pixmap(W, H);
        for (int y = 40; y < 80; y++) for (int x = 40; x < 80; x++) pm.pixels()[y * W + x] = 0xFF2080F0;
        FilterOp shadow = FilterOp.resolve(FilterList.parse("drop-shadow(20px 10px 0 #ff0000)"), new FilterOp.Context(W, H, 16, 16, 0xFF000000)).getFirst();
        int[] r = LayerFx.filter(pm, new int[]{40, 40, 80, 80}, List.of(shadow), IDENTITY, new FilterScratch());
        assertEquals(0xFF2080F0, pm.pixels()[60 * W + 60], "形の上は元の色");
        assertEquals(0xFFFF0000, pm.pixels()[85 * W + 95], "ずらした先は影の色");
        assertEquals(0, pm.pixels()[45 * W + 90], "影の外は透明");
        assertTrue(r[2] >= 100 && r[3] >= 90, "影の分だけ広がった範囲を返す");
    }

    /** かけるたびに確保しない（作業用の画素は描画器が 1 つ持って使い回す。以前は 1 回に浮動小数点の作業面を 7 枚作った）。 */
    @Test
    void repeatedBlursAllocateAlmostNothing() {
        int w = 900, h = 600;
        Pixmap pm = new Pixmap(w, h);
        FilterScratch fs = new FilterScratch();
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        long worst = 0;
        for (float sigma : new float[]{4f, 16f, 60f}) {
            List<FilterOp> ops = List.of(FilterOp.blur(sigma));
            for (int round = 0; round < 4; round++) {
                java.util.Arrays.fill(pm.pixels(), 0);
                for (int y = 150; y < 450; y++) java.util.Arrays.fill(pm.pixels(), y * w + 200, y * w + 700, 0xFF336699);
                long a0 = mx.getThreadAllocatedBytes(tid);
                LayerFx.filter(pm, new int[]{200, 150, 700, 450}, ops, IDENTITY, fs);
                long bytes = mx.getThreadAllocatedBytes(tid) - a0;
                if (round >= 2) worst = Math.max(worst, bytes); // 作業用の画素が育った後
            }
        }
        System.out.println("blur 900x600 の 1 回の確保（作業用の画素が育った後）: " + worst + " B・作業用の画素 " + fs.bytes() + " B");
        assertTrue(worst < 64 * 1024, "1 回のぼかしで " + worst + " B を確保した");
    }
}
