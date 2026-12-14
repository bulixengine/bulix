package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.raster.Matrix2D;

/**
 * 画像を箱に貼る命令（M9-2K P2）。以前は形の塗りの命令（{@link PixelOps.PaintOp}）へ画素ごとのシェーダーを渡し、全ての画素で逆変換・
 * 箱の距離・標本の位置の床と端の切り詰めを解き直し、色ごとに浮動小数で混ぜて丸め、タイルにも分けなかった（CPU の 1 画素 29〜51 ns。単色の
 * 60〜100 倍）。
 *
 * <p><b>標本の位置</b>は画像の画素の 16.16 の固定小数で、行 {@code y} の画素 {@code x} は {@code 行の始め(y) + x × 1 画素の歩み}（行の
 * 始めと歩みは逆変換から倍精度で 1 度だけ求めて丸める。タイルの切れ目に依らない）。整数部が双一次の左上の点、小数部の上 8 ビットが重み
 * （{@link LayerComposite#sample} と同じ）で、混ぜるのはタイルの面・縮めたぼかしと同じ {@link LayerComposite#mix}。</p>
 *
 * <p>近道は値の等しい所だけを省く（{@code fast}。{@link SceneRasterizer.Switches#fastSolid} を切ると画素ごとの式をそのまま解き、
 * 比べる基準になる）:</p>
 * <ul>
 *   <li>軸平行の姿勢では、標本の x は列だけ、y は行だけで決まる（行の始めの x 成分と、x の歩みの y 成分が 0）ので、点と重みを列と行ごとに
 *       1 度だけ求める（{@link #seal}）。</li>
 *   <li>角の丸みと縁の半画素から十分に内側（{@link Ring#coreBox}）は箱の被覆率が 1 で、距離を解かない。</li>
 * </ul>
 * <p>画素は互いに独立で、元の画像は読むだけなのでタイルごとに並列に描く。</p>
 */
final class ImageOp extends Op {
    private static final double ONE = 65536.0;

    /** 元の画像の画素（事前乗算）と大きさ。 */
    int[] src;
    int sw, sh;
    /** 画像を置いた左上（局所）と、局所の 1 単位あたりの画像の画素。 */
    float px0, py0, sx, sy;
    /** 縮小のときの 1 方向の標本の数（1 なら双一次 1 回）と、標本の間隔（画像の画素）。 */
    int taps;
    float stepX, stepY;
    /** 箱（局所。角の丸み {@link #rx}・{@link #ry}）と、被覆率の縁の幅を決める拡大率。 */
    float ex0, ey0, ex1, ey1, scale;
    float[] rx, ry;
    /** 被覆率 1 の内側（局所）。 */
    float cx0, cy0, cx1, cy1;
    Matrix2D inv;
    Clip clip;
    boolean clipped;
    float opacity;
    /** 近道を使うか（{@link SceneRasterizer.Switches#fastSolid}）と、軸平行の姿勢か。 */
    boolean fast, axis;
    /** 斜めの姿勢で描く範囲（{@link PixelOps.PaintOp#bounded} と同じ。外接矩形のうち四角形に触れない画素は評価しない）。 */
    boolean bounded;
    final double[] bound = new double[8];

    /** 画素 1 つ右へ進んだときの標本の歩み（16.16）と、縮小の標本ごとのずれ（16.16。{@code taps} 個）。 */
    private long du, dv;
    private long[] offX = new long[0], offY = new long[0];
    /** 軸平行のときの列ごと（{@code taps} 個ずつ）・行ごとの値（{@link #seal} が作る。使い回す）。 */
    private final Axis cols = new Axis(), rows = new Axis();

    /** 1 つの軸の、位置ごとの局所の座標・標本の 2 点の添字と重み・画像と被覆率 1 の内側に入るか。 */
    private static final class Axis {
        float[] local = new float[0];
        int[] lo = new int[0], hi = new int[0], weight = new int[0];
        boolean[] inside = new boolean[0], core = new boolean[0];

        void size(int n, int taps) {
            if (local.length < n) {
                local = new float[n];
                inside = new boolean[n];
                core = new boolean[n];
            }
            if (weight.length < n * taps) {
                weight = new int[n * taps];
                lo = new int[n * taps];
                hi = new int[n * taps];
            }
        }

        /** 位置 {@code i}（局所の座標 {@code l}・標本の位置 {@code f}）の値を書く。 */
        void put(int i, float l, long f, int n, long[] off, int taps, float c0, float c1) {
            local[i] = l;
            inside[i] = within(f, n);
            core[i] = l >= c0 && l <= c1;
            for (int t = 0; t < taps; t++) {
                long q = f + off[t];
                int k = i * taps + t;
                lo[k] = low(q, n);
                hi[k] = high(q, n);
                weight[k] = weight(q);
            }
        }
    }

    /** 標本の位置（双一次の左上の点の 16.16）が画像の半画素の外にないか（{@code [-1, n]}。以前の {@code [-0.5, n + 0.5]} の中心）。 */
    private static boolean within(long f, int n) {
        return f >= -(1L << 16) && f <= ((long) n << 16);
    }

    private static int low(long f, int n) {
        return Math.clamp(f >> 16, 0, n - 1);
    }

    private static int high(long f, int n) {
        return Math.clamp((f >> 16) + 1, 0, n - 1);
    }

    private static int weight(long f) {
        return (int) ((f >> 8) & 0xFF);
    }

    private static long fixed(double v) {
        return Math.round(v * ONE);
    }

    /** 行 {@code dy}（画素の中心）の、画素 0 の標本の x（16.16）。 */
    private long rowU(double dy) {
        return fixed(sx * (inv.a() * 0.5 + inv.c() * dy + inv.e() - px0) - 0.5);
    }

    private long rowV(double dy) {
        return fixed(sy * (inv.b() * 0.5 + inv.d() * dy + inv.f() - py0) - 0.5);
    }

    @Override
    void seal() {
        du = fixed(sx * inv.a());
        dv = fixed(sy * inv.b());
        if (offX.length < taps) {
            offX = new long[taps];
            offY = new long[taps];
        }
        for (int t = 0; t < taps; t++) {
            float k = taps == 1 ? 0f : (t + 0.5f) / taps - 0.5f;
            offX[t] = fixed(k * stepX);
            offY[t] = fixed(k * stepY);
        }
        if (!(fast && axis)) return;
        int nx = x1 - x0, ny = y1 - y0;
        cols.size(nx, taps);
        rows.size(ny, taps);
        long u0 = rowU(y0 + 0.5); // 軸平行: 行の始めの x は行に依らず、y の歩みは 0
        for (int x = x0; x < x1; x++) {
            cols.put(x - x0, (float) inv.applyX(x + 0.5, y0 + 0.5), u0 + x * du, sw, offX, taps, cx0, cx1);
        }
        for (int y = y0; y < y1; y++) {
            rows.put(y - y0, (float) inv.applyY(x0 + 0.5, y + 0.5), rowV(y + 0.5), sh, offY, taps, cy0, cy1);
        }
    }

    @Override
    void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
        for (int y = ay0; y < ay1; y++) {
            double dy = y + 0.5;
            if (fast && axis) {
                axisRow(y, dy, ax0, ax1);
                continue;
            }
            int xa = ax0, xb = ax1;
            if (bounded) {
                if (!PixelOps.touchSpan(bound, y, ax0, ax1, s.span)) continue;
                xa = s.span[0];
                xb = s.span[1];
            }
            long u0 = rowU(dy), v0 = rowV(dy);
            for (int x = xa; x < xb; x++) {
                double dx = x + 0.5;
                float lx = (float) inv.applyX(dx, dy), ly = (float) inv.applyY(dx, dy);
                float box = fast && lx >= cx0 && lx <= cx1 && ly >= cy0 && ly <= cy1 ? 1f : boxCoverage(lx, ly);
                if (box <= 0f) continue;
                long u = u0 + x * du, v = v0 + x * dv;
                if (!within(u, sw) || !within(v, sh)) continue;
                int c = taps == 1 ? sample(u, v) : average(u, v);
                put(y * w + x, dx, dy, c == 0 ? 0 : SoftShapes.scalePremul(c, box));
            }
        }
    }

    /** 軸平行の行 {@code y}: 列と行の値を引いて、画素ごとには標本の 4 点を混ぜるだけ。 */
    private void axisRow(int y, double dy, int ax0, int ax1) {
        int r = y - y0;
        if (!rows.inside[r]) return;
        float ly = rows.local[r];
        boolean coreRow = rows.core[r];
        int base = y * w;
        for (int x = ax0; x < ax1; x++) {
            int c = x - x0;
            if (!cols.inside[c]) continue;
            float box = coreRow && cols.core[c] ? 1f : boxCoverage(cols.local[c], ly);
            if (box <= 0f) continue;
            int color = taps == 1 ? mixAt(c, r) : averageAt(c, r);
            put(base + x, x + 0.5, dy, color == 0 ? 0 : SoftShapes.scalePremul(color, box));
        }
    }

    /** 不透明度とクリップを掛けて重ねる（{@link PixelOps#paintPixels} と同じ式）。 */
    private void put(int i, double dx, double dy, int c) {
        if (c == 0) return;
        float k = opacity;
        if (clipped) {
            k *= clip.coverage(dx, dy);
            if (k <= 0f) return;
        }
        if (k < 1f) c = SoftShapes.scalePremul(c, k);
        px[i] = SoftShapes.over(c, px[i]);
    }

    private float boxCoverage(float lx, float ly) {
        return SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, ex0, ey0, ex1, ey1, rx, ry), scale);
    }

    /** 標本の位置 {@code (u, v)}（16.16）の双一次。 */
    private int sample(long u, long v) {
        int xa = low(u, sw), xb = high(u, sw), ra = low(v, sh) * sw, rb = high(v, sh) * sw;
        return LayerComposite.mix(src[ra + xa], src[ra + xb], src[rb + xa], src[rb + xb], weight(u), weight(v));
    }

    /** 縮小: 標本 {@code taps × taps} 個の平均（行が外、列が内の順に足す）。 */
    private int average(long u, long v) {
        int a = 0, r = 0, g = 0, b = 0;
        for (int j = 0; j < taps; j++) {
            for (int i = 0; i < taps; i++) {
                int c = sample(u + offX[i], v + offY[j]);
                a += c >>> 24;
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
        }
        return average(a, r, g, b);
    }

    /** 色ごとの和 {@code taps × taps} 個の平均（四捨五入）。 */
    private int average(int a, int r, int g, int b) {
        int n = taps * taps, half = n >> 1;
        return ((a + half) / n << 24) | ((r + half) / n << 16) | ((g + half) / n << 8) | (b + half) / n;
    }

    /** 軸平行・標本 1 つ: 列 {@code c}・行 {@code r} の 2 点ずつを混ぜる（{@link #sample} と同じ値）。 */
    private int mixAt(int c, int r) {
        int ra = rows.lo[r] * sw, rb = rows.hi[r] * sw, xa = cols.lo[c], xb = cols.hi[c];
        return LayerComposite.mix(src[ra + xa], src[ra + xb], src[rb + xa], src[rb + xb], cols.weight[c], rows.weight[r]);
    }

    /** 軸平行の縮小: 列 {@code c}・行 {@code r} の標本 {@code taps × taps} 個の平均（{@link #average(long, long)} と同じ値）。 */
    private int averageAt(int c, int r) {
        int a = 0, rr = 0, g = 0, b = 0;
        for (int j = 0; j < taps; j++) {
            int kr = r * taps + j, ra = rows.lo[kr] * sw, rb = rows.hi[kr] * sw, wy = rows.weight[kr];
            for (int i = 0; i < taps; i++) {
                int kc = c * taps + i, xa = cols.lo[kc], xb = cols.hi[kc];
                int s = LayerComposite.mix(src[ra + xa], src[ra + xb], src[rb + xa], src[rb + xb], cols.weight[kc], wy);
                a += s >>> 24;
                rr += (s >> 16) & 0xFF;
                g += (s >> 8) & 0xFF;
                b += s & 0xFF;
            }
        }
        return average(a, rr, g, b);
    }
}
