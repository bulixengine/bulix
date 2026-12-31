package io.github.bulixengine.core.l4_paint.shape_emission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * ぼかした影の濃さ {@link SoftShapes#blurredRoundRect}（BX-322 ③）を、角丸矩形の内外を直に判定して 2 次元のガウスで数値積分した基準と比べる
 * （CSS Backgrounds 3 §7.1: 影は形をガウスぼかしした絵）。以前の式（角丸矩形の符号付き距離を 1 次元でぼかす）は角が濃く、直角の角の頂点で
 * 1/2（正しくは 1/4）を返した。
 */
class BlurredRoundRectTest {
    private static final float[] SQUARE = {0, 0, 0, 0};

    /** 直角の矩形は横と縦の誤差関数の積: 角の頂点は 1/4、辺の中ほどは 1/2、中心はほぼ 1。 */
    @Test
    void aSharpCornerIsAQuarterAndEdgesAreHalf() {
        float s = 6f;
        assertEquals(0.25f, SoftShapes.blurredRoundRect(10, 20, 10, 20, 200, 120, SQUARE, SQUARE, s), 1e-4f, "角の頂点");
        assertEquals(0.5f, SoftShapes.blurredRoundRect(10, 70, 10, 20, 200, 120, SQUARE, SQUARE, s), 1e-4f, "左の辺の中ほど");
        assertEquals(1f, SoftShapes.blurredRoundRect(105, 70, 10, 20, 200, 120, SQUARE, SQUARE, s), 1e-4f, "中心");
        assertEquals(0f, SoftShapes.blurredRoundRect(10 - 6 * s, 70, 10, 20, 200, 120, SQUARE, SQUARE, s), 1e-4f, "6σ の外");
    }

    /** 角ごとに違う楕円の角（半径の片方が 0 の角を含む）を、いろいろな σ・点で数値積分と 1 段（1/255）未満で一致させる。 */
    @Test
    void ellipticalCornersMatchTheNumericIntegral() {
        Random rnd = new Random(20261212);
        double worst = 0;
        String at = "";
        for (int c = 0; c < 160; c++) {
            float s = new float[]{0.6f, 1.5f, 4f, 9f, 20f}[c % 5];
            float w = 20 + rnd.nextInt(220), h = 20 + rnd.nextInt(160);
            float x0 = 30, y0 = 40, x1 = x0 + w, y1 = y0 + h;
            float[] rx = new float[4], ry = new float[4];
            for (int k = 0; k < 4; k++) {
                if (rnd.nextInt(5) == 0) continue; // 直角の角
                rx[k] = rnd.nextFloat() * w / 2;
                ry[k] = rnd.nextBoolean() ? Math.min(rx[k], h / 2) : rnd.nextFloat() * h / 2;
            }
            int k = rnd.nextInt(4); // 角の近く（ぼかしが届く範囲）の点
            float cx = k == 0 || k == 3 ? x0 : x1, cy = k < 2 ? y0 : y1;
            float px = cx + (k == 0 || k == 3 ? 1 : -1) * (rnd.nextFloat() * (rx[k] + 4 * s) - 3 * s);
            float py = cy + (k < 2 ? 1 : -1) * (rnd.nextFloat() * (ry[k] + 4 * s) - 3 * s);
            double want = integral(px, py, x0, y0, x1, y1, rx, ry, s);
            float got = SoftShapes.blurredRoundRect(px, py, x0, y0, x1, y1, rx, ry, s);
            if (Math.abs(got - want) * 255 > worst) {
                worst = Math.abs(got - want) * 255;
                at = "σ=" + s + " 点 " + px + "," + py + " 形 " + x0 + "," + y0 + "-" + x1 + "," + y1 + " rx " + java.util.Arrays.toString(rx)
                        + " ry " + java.util.Arrays.toString(ry) + " 期待 " + want + " 結果 " + got;
            }
        }
        assertTrue(worst < 1.0, "数値積分との最大の差（段）: " + worst + "（" + at + "）");
    }

    /** 内側の影の穴が潰れた（幅か高さが 0 以下の）形はどこも 0。 */
    @Test
    void anEmptyShapeIsTransparent() {
        assertEquals(0f, SoftShapes.blurredRoundRect(50, 50, 60, 40, 40, 90, SQUARE, SQUARE, 5f));
    }

    /**
     * 基準: 縦は形の上下の端に揃えた 4,000 の升の中点で数え、升ごとの形の横の幅（直線と楕円の式から直に求める）の中のガウスの重みは
     * 倍精度の誤差関数で厳密に足す（升を画素の格子に揃えないと、縁の升の取りこぼしで 1 段ほど狂う）。
     */
    private static double integral(float px, float py, float x0, float y0, float x1, float y1, float[] rx, float[] ry, float s) {
        double lo = Math.max(y0, py - 7 * s), hi = Math.min(y1, py + 7 * s);
        if (hi <= lo) return 0;
        int n = 4000;
        double step = (hi - lo) / n, sum = 0;
        for (int j = 0; j < n; j++) {
            double y = lo + (j + 0.5) * step;
            double l = x0, r = x1;
            for (int k = 0; k < 4; k++) {
                if (rx[k] <= 0 || ry[k] <= 0) continue;
                boolean left = k == 0 || k == 3, top = k < 2;
                double cy = top ? y0 + ry[k] : y1 - ry[k];
                if (top ? y >= cy : y <= cy) continue;
                double v = (y - cy) / ry[k], dx = rx[k] * (1 - Math.sqrt(Math.max(0, 1 - v * v)));
                if (left) l = x0 + dx;
                else r = x1 - dx;
            }
            if (r > l) sum += Math.exp(-(py - y) * (py - y) / (2.0 * s * s)) * (cdf((px - l) / s) - cdf((px - r) / s));
        }
        return sum * step / (s * Math.sqrt(2 * Math.PI));
    }

    /** 標準正規分布の累積（倍精度。erfc は Numerical Recipes の erfcc: 相対誤差 1.2e-7 未満）。 */
    private static double cdf(double z) {
        double x = -z / Math.sqrt(2), t = 1 / (1 + 0.5 * Math.abs(x));
        double r = t * Math.exp(-x * x - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806
                + t * (0.27886807 + t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))));
        return 0.5 * (x >= 0 ? r : 2 - r);
    }
}
