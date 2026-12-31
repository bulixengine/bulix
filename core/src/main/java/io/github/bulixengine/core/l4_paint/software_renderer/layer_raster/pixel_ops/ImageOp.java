package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.LayerComposite;

/**
 * 画像を箱に貼る命令（BX-313K の重さ「中」の不具合）。以前は形の塗りの命令（{@link PixelOps.PaintOp}）へ画素ごとのシェーダーを渡し、全ての画素で逆変換・
 * 箱の距離・標本の位置の床と端の切り詰めを解き直し、色ごとに浮動小数で混ぜて丸め、タイルにも分けなかった（CPU の 1 画素 29〜51 ns。単色の
 * 60〜100 倍）。
 *
 * <p><b>標本の位置</b>は画像の画素の 16.16 の固定小数で、行 {@code y} の画素 {@code x} は {@code 行の始め(y) + x × 1 画素の歩み}（行の
 * 始めと歩みは逆変換から倍精度で 1 度だけ求めて丸める。タイルの切れ目に依らない）。整数部が双一次の左上の点、小数部の上 8 ビットが重み
 * （{@link LayerComposite#sample} と同じ）で、混ぜるのはタイルの面・縮めたぼかしと同じ {@link LayerComposite#mix}。</p>
 *
 * <p>近道は値の等しい所だけを省く（{@code fast}。{@code SceneRasterizer.Switches#fastSolid} を切ると画素ごとの式をそのまま解き、
 * 比べる基準になる）:</p>
 * <ul>
 *   <li>軸平行の姿勢では、標本の x は列だけ、y は行だけで決まる（行の始めの x 成分と、x の歩みの y 成分が 0）ので、点と重みを列と行ごとに
 *       1 度だけ求める（{@link #seal}）。</li>
 *   <li>角の丸みと縁の半画素から十分に内側（{@link Ring#coreBox}）は箱の被覆率が 1 で、距離を解かない。</li>
 * </ul>
 * <p><b>敷き詰め</b>（{@link #tiling}。背景・マスクの層と枠画像の辺。BX-323B ②）は、局所の位置を最初のタイルへ畳んでから標本を取る（{@link TileFold}。
 * シェーダーの op 7 と同じ式）。継ぎ目・隙間の境から半画素の内は両側の標本（隙間は透明）を被覆率で混ぜる。軸平行なら畳み方も列と行ごとに 1 度だけ
 * 求める。</p>
 * <p>画素は互いに独立で、元の画像は読むだけなので帯ごとに並列に描く。</p>
 */
public final class ImageOp extends Op {
    private static final double ONE = 65536.0;
    private static final long HALF = 1L << 15;

    /** 元の画像の画素（事前乗算）と大きさ。 */
    int[] src;

    public void src(int[] v) { src = v; }
    int sw, sh;

    public void sh(int v) { sh = v; }

    public void sw(int v) { sw = v; }
    /** 画像を置いた左上（局所）と、局所の 1 単位あたりの画像の画素。 */
    float px0, py0, sx, sy;

    public void sy(float v) { sy = v; }

    public void sx(float v) { sx = v; }

    public void py0(float v) { py0 = v; }

    public void px0(float v) { px0 = v; }
    /** 敷き詰めの格子（{@link Tiling#NONE} なら畳まない）。画像は最初のタイル（{@link #px0}・{@link #py0} に置いた 1 枚）に貼る。 */
    Tiling tiling = Tiling.NONE;

    public void tiling(Tiling v) { tiling = v; }
    /** 縮小のときの 1 方向の標本の数（1 なら双一次 1 回）と、標本の間隔（画像の画素）。 */
    int taps;

    public void taps(int v) { taps = v; }
    float stepX, stepY;

    public void stepY(float v) { stepY = v; }

    public void stepX(float v) { stepX = v; }
    /** 混ぜずに最も近い画素を取るか（{@code image-rendering}。{@link #taps} は 1 で、{@link #offX}・{@link #offY} は {@link #nearestShift}。BX-397）。 */
    boolean nearest;

    public void nearest(boolean v) { nearest = v; }
    /** 箱（局所。角の丸み {@link #rx}・{@link #ry}）と、被覆率の縁の幅を決める拡大率。 */
    float ex0, ey0, ex1, ey1, scale;

    public void scale(float v) { scale = v; }

    public void ey1(float v) { ey1 = v; }

    public void ex1(float v) { ex1 = v; }

    public void ey0(float v) { ey0 = v; }

    public void ex0(float v) { ex0 = v; }
    float[] rx, ry;

    public void ry(float[] v) { ry = v; }

    public void rx(float[] v) { rx = v; }
    /** 被覆率 1 の内側（局所）。 */
    float cx0, cy0, cx1, cy1;

    public void cy1(float v) { cy1 = v; }

    public void cx1(float v) { cx1 = v; }

    public void cy0(float v) { cy0 = v; }

    public void cx0(float v) { cx0 = v; }
    Matrix2D inv;

    public void inv(Matrix2D v) { inv = v; }
    Clip clip;

    public void clip(Clip v) { clip = v; }
    boolean clipped;

    public void clipped(boolean v) { clipped = v; }
    float opacity;

    public void opacity(float v) { opacity = v; }
    /** 近道を使うか（{@code SceneRasterizer.Switches#fastSolid}）と、軸平行の姿勢か。 */
    boolean fast, axis;

    public boolean axis() { return axis; }

    public void axis(boolean v) { axis = v; }

    public void fast(boolean v) { fast = v; }
    /** 斜めの姿勢で描く範囲（{@link PixelOps.PaintOp#bounded} と同じ。外接矩形のうち四角形に触れない画素は評価しない）。 */
    boolean bounded;

    public boolean bounded() { return bounded; }

    public void bounded(boolean v) { bounded = v; }
    public final double[] bound = new double[8];

    /** 画素 1 つ右へ進んだときの標本の歩み（{@link #fine}）と、縮小の標本ごとのずれ（16.16。{@code taps} 個）。 */
    private long du, dv;
    /** 置き場の端の外で、まだ描く幅（{@link #rim}）。 */
    private long rimX, rimY;
    private long[] offX = new long[0], offY = new long[0];
    /** 軸平行のときの列ごと（{@code taps} 個ずつ）・行ごとの値（{@link #seal} が作る。使い回す）。 */
    private final Axis cols = new Axis(), rows = new Axis();
    /** 軸平行の列・行を畳んだか（{@link #seal} が決める）。 */
    private boolean tiledX, tiledY;

    /**
     * 1 つの軸の、位置ごとの局所の座標・標本の 2 点の添字と重み・画像と被覆率 1 の内側に入るか。敷き詰めの軸は畳んだ位置の標本（A）と、継ぎ目・
     * 隙間の境の向こうの標本（B。{@code loB}・{@code hiB}・{@code weightB}）と B の比 {@code seam}（256 段。0 なら A だけ）と、A・B が隙間でないか。
     */
    private static final class Axis {
        float[] local = new float[0];
        int[] lo = new int[0], hi = new int[0], weight = new int[0];
        int[] loB = new int[0], hiB = new int[0], weightB = new int[0], seam = new int[0];
        boolean[] inside = new boolean[0], core = new boolean[0], okA = new boolean[0], okB = new boolean[0];

        void size(int n, int taps, boolean tiled) {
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
            if (tiled && seam.length < n) {
                seam = new int[n];
                okA = new boolean[n];
                okB = new boolean[n];
            }
            if (tiled && weightB.length < n * taps) {
                weightB = new int[n * taps];
                loB = new int[n * taps];
                hiB = new int[n * taps];
            }
        }

        /** 位置 {@code i}（局所の座標 {@code l}・標本の位置 {@code f}）の値を書く。 */
        void put(int i, float l, long f, int n, long rim, long[] off, int taps, boolean nearest, float c0, float c1) {
            local[i] = l;
            inside[i] = within(f, n, rim);
            core[i] = l >= c0 && l <= c1;
            samples(i, f, n, off, taps, nearest, lo, hi, weight);
        }

        /** 敷き詰めの軸の位置 {@code i}: 畳み方 {@code fold} の A（標本の位置 {@code fa}）と B（{@code fb}）を書く。 */
        void putTiled(int i, float l, TileFold fold, long fa, long fb, int n, long rim, long[] off, int taps, boolean nearest,
                      float c0, float c1) {
            local[i] = l;
            core[i] = l >= c0 && l <= c1;
            okA[i] = fold.okA && within(fa, n, rim);
            seam[i] = fold.weight256();
            okB[i] = seam[i] > 0 && fold.okB && within(fb, n, rim);
            inside[i] = okA[i] || okB[i];
            samples(i, fa, n, off, taps, nearest, lo, hi, weight);
            if (seam[i] > 0) samples(i, fb, n, off, taps, nearest, loB, hiB, weightB);
        }

        private static void samples(int i, long f, int n, long[] off, int taps, boolean nearest, int[] lo, int[] hi, int[] weight) {
            for (int t = 0; t < taps; t++) {
                long q = f + off[t];
                if (nearest) q &= -(1L << 16); // 重みが 0 になり、混ぜても元の画素のまま
                int k = i * taps + t;
                lo[k] = low(q, n);
                hi[k] = high(q, n);
                weight[k] = weight(q);
            }
        }
    }

    /** 標本の位置（双一次の左上の点の 16.16。画像の始めは -0.5）が、画像の置き場の端から {@code rim} の外にないか。 */
    private static boolean within(long f, int n, long rim) {
        return f >= -HALF - rim && f <= ((long) n << 16) - HALF + rim;
    }

    /**
     * 置き場の端の外で、まだ描く幅（画像の画素。16.16）: 画面の半画素（端が画素の途中にあるときだけ、その画素を描く）。縮めた画像では画像の半画素。
     * 以前は拡げた画像でも画像の半画素で、範囲の外へ 1 画素広く描く GPU では {@code object-fit: contain} の絵がはみ出した（BX-397）。
     */
    private static long rim(float step) {
        return fixed(Math.min(0.5, 0.498 * step));
    }

    /**
     * 最も近い画素を取るときに標本の位置（双一次の左上の点の 16.16）へ足す量（整数部が、その点の入る画素になる。シェーダーの {@code imgAt} と同じ）。
     * 画素の境にちょうど載る点は、少し手前へ寄せて、丸めの向きに依らず手前の画素に決める（Chrome と同じ）。寄せる量は画像の 1/256 画素か、画面の
     * 1/16 画素の小さい方: 大きく拡げた画像では、画像の 1/256 画素が画面の 1 画素を超える。
     */
    private static long nearestShift(float step) {
        return HALF - fixed(Math.min(1.0 / 256.0, step / 16.0));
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

    /**
     * 行の始めの標本の位置と歩み（小数 32 桁）。16.16 の歩みを足し重ねると、丸めが画素の数だけ積もる: 1 × 1 の画像を 784px に拡げると右端が 3px 縮み、
     * 大きく拡げた画像の画素の境もずれた（BX-397）。
     */
    private static long fine(double v) {
        return Math.round(v * ONE * ONE);
    }

    /** 標本の位置（{@link #fine}）を 16.16 へ丸める。ちょうど半分の値は、小数 32 桁の誤差に依らず上へ決める（畳んだタイルと 1 枚ずつの画像が揃う）。 */
    private static long coarse(long f) {
        return (f + HALF + 64) >> 16;
    }

    /** 局所の x {@code l} の標本の位置（16.16。{@link #rowU} と同じ式。境の向こうの標本 B に使う）。 */
    private long fixedU(float l) {
        return coarse(fine(sx * ((double) l - px0) - 0.5));
    }

    private long fixedV(float l) {
        return coarse(fine(sy * ((double) l - py0) - 0.5));
    }

    /**
     * 畳む前の標本の位置 {@code f}（{@link #fine}。敷き詰めない画像と同じ値）を、局所の位置 {@code l} を畳んだ {@code folded}
     * のタイルへ移して 16.16 に丸める: 間隔 {@code step} の整数倍（局所 → 画像の画素は {@code k}）を引く。畳んだ局所の位置から求め直すと float の丸めで 16.16 の
     * 下の桁がずれ、隙間なく並ぶタイルが 1 枚ずつの画像と 1 段違った（WPT の background-repeat-round-roundup）。
     */
    private static long folded(long f, float l, float folded, float step, float k) {
        long periods = Math.round(((double) l - folded) / step);
        return coarse(f - fine(periods * (double) step * k));
    }

    /** 行 {@code dy}（画素の中心）の、画素 0 の標本の x（{@link #fine}）。 */
    private long rowU(double dy) {
        return fine(sx * (inv.a() * 0.5 + inv.c() * dy + inv.e() - px0) - 0.5);
    }

    private long rowV(double dy) {
        return fine(sy * (inv.b() * 0.5 + inv.d() * dy + inv.f() - py0) - 0.5);
    }

    @Override
    public void seal() {
        du = fine(sx * inv.a());
        dv = fine(sy * inv.b());
        rimX = rim(stepX);
        rimY = rim(stepY);
        if (offX.length < taps) {
            offX = new long[taps];
            offY = new long[taps];
        }
        for (int t = 0; t < taps; t++) {
            float k = taps == 1 ? 0f : (t + 0.5f) / taps - 0.5f;
            offX[t] = nearest ? nearestShift(stepX) : fixed(k * stepX);
            offY[t] = nearest ? nearestShift(stepY) : fixed(k * stepY);
        }
        if (!(fast && axis)) return;
        int nx = x1 - x0, ny = y1 - y0;
        boolean tx = tiledX = tiling.stepX() > 0f, ty = tiledY = tiling.stepY() > 0f;
        cols.size(nx, taps, tx);
        rows.size(ny, taps, ty);
        long u0 = rowU(y0 + 0.5); // 軸平行: 行の始めの x は行に依らず、y の歩みは 0
        TileFold fold = tx || ty ? new TileFold() : null;
        for (int x = x0; x < x1; x++) {
            float l = (float) inv.applyX(x + 0.5, y0 + 0.5);
            if (tx) {
                fold.set(l, tiling.x(), tiling.stepX(), tiling.w(), scale);
                if (nearest) fold.nearest();
                cols.putTiled(x - x0, l, fold, folded(u0 + x * du, l, fold.a, tiling.stepX(), sx), fixedU(fold.b), sw, rimX, offX, taps, nearest, cx0, cx1);
            } else {
                cols.put(x - x0, l, coarse(u0 + x * du), sw, rimX, offX, taps, nearest, cx0, cx1);
            }
        }
        for (int y = y0; y < y1; y++) {
            float l = (float) inv.applyY(x0 + 0.5, y + 0.5);
            if (ty) {
                fold.set(l, tiling.y(), tiling.stepY(), tiling.h(), scale);
                if (nearest) fold.nearest();
                rows.putTiled(y - y0, l, fold, folded(rowV(y + 0.5), l, fold.a, tiling.stepY(), sy), fixedV(fold.b), sh, rimY, offY, taps, nearest, cy0, cy1);
            } else {
                rows.put(y - y0, l, coarse(rowV(y + 0.5)), sh, rimY, offY, taps, nearest, cy0, cy1);
            }
        }
    }

    @Override
    public void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
        boolean tiled = tiling.tiles();
        TileFold fx = tiled && !(fast && axis) ? new TileFold() : null, fy = fx != null ? new TileFold() : null;
        for (int y = ay0; y < ay1; y++) {
            double dy = y + 0.5;
            if (fast && axis) {
                axisRow(y, dy, ax0, ax1, tiled);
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
                if (tiled) {
                    fx.set(lx, tiling.x(), tiling.stepX(), tiling.w(), scale);
                    fy.set(ly, tiling.y(), tiling.stepY(), tiling.h(), scale);
                    if (nearest) {
                        fx.nearest();
                        fy.nearest();
                    }
                    long ua = tiling.stepX() > 0f ? folded(u, lx, fx.a, tiling.stepX(), sx) : coarse(u);
                    long va = tiling.stepY() > 0f ? folded(v, ly, fy.a, tiling.stepY(), sy) : coarse(v);
                    int c = tiledColor(fx, fy, ua, va);
                    put(y * w + x, dx, dy, c == 0 ? 0 : SoftShapes.scalePremul(c, box));
                    continue;
                }
                u = coarse(u);
                v = coarse(v);
                if (!within(u, sw, rimX) || !within(v, sh, rimY)) continue;
                int c = taps == 1 ? sample(u, v) : average(u, v);
                put(y * w + x, dx, dy, c == 0 ? 0 : SoftShapes.scalePremul(c, box));
            }
        }
    }

    /** 軸平行の行 {@code y}: 列と行の値を引いて、画素ごとには標本の 4 点を混ぜるだけ（敷き詰めは継ぎ目の画素だけ 2〜4 標本を混ぜる）。 */
    private void axisRow(int y, double dy, int ax0, int ax1, boolean tiled) {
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
            int color = tiled ? tiledAt(c, r) : taps == 1 ? mixAt(c, r) : averageAt(c, r);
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

    /**
     * 敷き詰めの画素（斜めの姿勢）: 畳んだ A（標本の位置 {@code ua}・{@code va}）と、境の向こうの B を被覆率で混ぜる（シェーダーの op 7 と同じ並び）。
     */
    private int tiledColor(TileFold fx, TileFold fy, long ua, long va) {
        int wx = fx.weight256(), wy = fy.weight256();
        long ub = wx > 0 ? fixedU(fx.b) : 0L, vb = wy > 0 ? fixedV(fy.b) : 0L;
        int top = sampleAt(ua, fx.okA, va, fy.okA);
        if (wx > 0) top = SoftShapes.mix256(top, sampleAt(ub, fx.okB, va, fy.okA), wx);
        if (wy <= 0) return top;
        int low = sampleAt(ua, fx.okA, vb, fy.okB);
        if (wx > 0) low = SoftShapes.mix256(low, sampleAt(ub, fx.okB, vb, fy.okB), wx);
        return SoftShapes.mix256(top, low, wy);
    }

    /** 標本の位置 {@code (u, v)}（16.16）の標本（どちらかの軸が隙間・画像の半画素の外なら透明）。 */
    private int sampleAt(long u, boolean okX, long v, boolean okY) {
        if (!okX || !okY || !within(u, sw, rimX) || !within(v, sh, rimY)) return 0;
        return taps == 1 ? sample(u, v) : average(u, v);
    }

    /** 軸平行の敷き詰め: 列 {@code c}・行 {@code r} の A と、継ぎ目の画素だけ B を混ぜる（{@link #tiledColor} と同じ値）。 */
    private int tiledAt(int c, int r) {
        int wx = tiledX ? cols.seam[c] : 0, wy = tiledY ? rows.seam[r] : 0;
        boolean ax = !tiledX || cols.okA[c], ay = !tiledY || rows.okA[r];
        int top = ax && ay ? pick(c, false, r, false) : 0;
        if (wx > 0) top = SoftShapes.mix256(top, cols.okB[c] && ay ? pick(c, true, r, false) : 0, wx);
        if (wy <= 0) return top;
        int low = ax && rows.okB[r] ? pick(c, false, r, true) : 0;
        if (wx > 0) low = SoftShapes.mix256(low, cols.okB[c] && rows.okB[r] ? pick(c, true, r, true) : 0, wx);
        return SoftShapes.mix256(top, low, wy);
    }

    /** 軸平行の列 {@code c} の A か B（{@code bx}）と、行 {@code r} の A か B（{@code by}）の標本（{@code taps × taps} なら平均）。 */
    private int pick(int c, boolean bx, int r, boolean by) {
        int[] cl = bx ? cols.loB : cols.lo, ch = bx ? cols.hiB : cols.hi, cw = bx ? cols.weightB : cols.weight;
        int[] rl = by ? rows.loB : rows.lo, rh = by ? rows.hiB : rows.hi, rw = by ? rows.weightB : rows.weight;
        if (taps == 1) {
            int ra = rl[r] * sw, rb = rh[r] * sw, xa = cl[c], xb = ch[c];
            return LayerComposite.mix(src[ra + xa], src[ra + xb], src[rb + xa], src[rb + xb], cw[c], rw[r]);
        }
        int a = 0, rr = 0, g = 0, b = 0;
        for (int j = 0; j < taps; j++) {
            int kr = r * taps + j, ra = rl[kr] * sw, rb = rh[kr] * sw, wy = rw[kr];
            for (int i = 0; i < taps; i++) {
                int kc = c * taps + i, xa = cl[kc], xb = ch[kc];
                int v = LayerComposite.mix(src[ra + xa], src[ra + xb], src[rb + xa], src[rb + xb], cw[kc], wy);
                a += v >>> 24;
                rr += (v >> 16) & 0xFF;
                g += (v >> 8) & 0xFF;
                b += v & 0xFF;
            }
        }
        return average(a, rr, g, b);
    }

    /** 標本の位置 {@code (u, v)}（16.16）の双一次。 */
    private int sample(long u, long v) {
        if (nearest) return src[low(v + offY[0], sh) * sw + low(u + offX[0], sw)];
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
