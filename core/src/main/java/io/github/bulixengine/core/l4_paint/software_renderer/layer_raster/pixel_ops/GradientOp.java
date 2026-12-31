package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import java.util.Arrays;

/**
 * グラデーションで形を塗る命令（多段の勾配 1 つ。BX-323B ②）。実行の前に表 {@link GradientRamp} を作る（BX-302 ③）。
 *
 * <p>軸平行の姿勢では、行ごとに「形と切り抜きの両方の被覆率が 1 の区間」（{@link Ring#coreRow}・{@link Ring#clipRow}）を先に求め、その中は被覆率を
 * 計算せずにまとめて塗る（{@link GradientRamp#paintRow}）。敷き詰めの折り返しは列ごとに 1 度だけ求める（{@link #seal}）。上下の縁の行は、
 * 直線の部分の被覆率が一定なので半分ごとに 1 点で求める。残り（左右の縁・角・継ぎ目）と斜めの姿勢は 1 画素ずつ塗る。どの経路もビットで同じ
 * 画素になる。</p>
 *
 * <p>以前は区間を形全体で 1 つの矩形にしていたので、角丸の箱と角丸の切り抜きでは、角の高さの行が端から端まで 1 画素ずつになった
 * （{@code showcase} の塗りの半分。BX-401）。</p>
 */
public final class GradientOp extends Op {
    Matrix2D pose, inv;

    public void inv(Matrix2D v) { inv = v; }

    public void pose(Matrix2D v) { pose = v; }
    Clip clip;

    public void clip(Clip v) { clip = v; }
    boolean clipped, axis;

    public boolean axis() { return axis; }

    public void axis(boolean v) { axis = v; }

    public void clipped(boolean v) { clipped = v; }
    float opacity, sx0, sy0, sx1, sy1, scale, coreX0, coreX1, coreY0, coreY1;

    public void coreY1(float v) { coreY1 = v; }

    public void coreX1(float v) { coreX1 = v; }

    public void coreY0(float v) { coreY0 = v; }

    public void coreX0(float v) { coreX0 = v; }

    public void scale(float v) { scale = v; }

    public void sy1(float v) { sy1 = v; }

    public void sx1(float v) { sx1 = v; }

    public void sy0(float v) { sy0 = v; }

    public void sx0(float v) { sx0 = v; }

    public void opacity(float v) { opacity = v; }
    /** 多段の勾配（1 つの命令。BX-323B ②）と、座標に足すずれ（描く項目の基準のずれ。BX-209F）。 */
    ShaderGradient gradient;

    public void gradient(ShaderGradient v) { gradient = v; }
    float gdx, gdy;

    public void gdy(float v) { gdy = v; }

    public void gdx(float v) { gdx = v; }
    float[] rx, ry;

    public float[] ry() { return ry; }

    public void ry(float[] v) { ry = v; }

    public float[] rx() { return rx; }

    public void rx(float[] v) { rx = v; }
    /** 軸平行の姿勢の、列ごと・行ごとの局所の座標（逆変換を画素ごとにしない）。 */
    float[] lxs, lys;

    public float[] lys() { return lys; }

    public void lys(float[] v) { lys = v; }

    public float[] lxs() { return lxs; }

    public void lxs(float[] v) { lxs = v; }
    /** 列の中で色が一定なら（{@link GradientRamp#constantAlongColumns}）、列ごとの色。 */
    private int[] colFinal;
    private boolean hasCol;
    /** 斜めの姿勢で描く範囲（{@link PixelOps.PaintOp#bounded} と同じ。BX-270）。外接矩形のうち四角形に触れない画素は評価しない。 */
    boolean bounded;

    public boolean bounded() { return bounded; }

    public void bounded(boolean v) { bounded = v; }
    public final double[] bound = new double[8];
    final GradientRamp ramp = new GradientRamp();
    /** 塗る形（行ごとの被覆率 1 の区間と、縁の行の一定の区間を引く）。 */
    Ring ring;

    public Ring ring() { return ring; }

    public void ring(Ring v) { ring = v; }
    /** 列ごとの、畳んだ位置の項（{@link GradientRamp#columnTerm}）と、続けて塗れる列の範囲（{@code [cutA[i], cutB[i])}。継ぎ目の列を除く）。 */
    private float[] cols = new float[0];
    private int[] cutA = new int[8], cutB = new int[8];
    private int cuts;
    /** 行をまとめて塗れるか（{@link #cols} がある）と、行の中で色が一定か。 */
    private boolean rows, rowConst;

    /** 表を作り、列ごとに決まる値（色が一定なら色、そうでなければ畳んだ位置の項）を先に求める（実行の前に呼び出しスレッドで 1 度）。 */
    @Override
    public void seal() {
        ramp.build(gradient, gdx, gdy, scale);
        hasCol = false;
        rows = false;
        rowConst = axis && ramp.constantAlongRows();
        if (!axis || rowConst) return;
        int n = x1 - x0;
        if (ramp.constantAlongColumns()) {
            if (colFinal == null || colFinal.length < n) colFinal = new int[n];
            hasCol = true;
            for (int i = 0; i < n; i++) colFinal[i] = ramp.colorAtPoint(lxs[i], lys[0]);
            return;
        }
        if (!ramp.rowable()) return;
        rows = true;
        if (cols.length < n) cols = new float[n];
        columns(n);
    }

    /** 列ごとの項 {@link #cols} と、項が単調に続く列の範囲を求める。継ぎ目・隙間の近くの列は範囲に入れない（1 画素ずつ両側の色を混ぜる）。 */
    private void columns(int n) {
        Tiling t = ramp.tiling();
        boolean folds = t.stepX() > 0f;
        cuts = 0;
        boolean open = false;
        int dir = 0;
        for (int i = 0; i < n; i++) {
            float x = lxs[i];
            if (folds) {
                float d = Tiling.fold(x, t.x(), t.stepX()), size = t.w(), half = 0.5f / ramp.scale();
                x = d < size && Math.min(d, size - d) >= half ? t.x() + d : Float.NaN;
            }
            cols[i] = ramp.columnTerm(x);
            if (Float.isNaN(x)) { open = false; continue; }
            int step = open ? Float.compare(cols[i], cols[i - 1]) : 0;
            boolean radialTurn = !ramp.linear() && open && cols[i - 1] < 0f != cols[i] < 0f; // 放射は中心で折り返す（左右の反転では正から負）
            if (!open || radialTurn || step != 0 && dir != 0 && step != dir) {
                if (cuts == cutA.length) { cutA = Arrays.copyOf(cutA, 2 * cuts); cutB = Arrays.copyOf(cutB, 2 * cuts); }
                cutA[cuts++] = x0 + i;
                dir = 0;
                open = true;
            } else if (step != 0) dir = step;
            cutB[cuts - 1] = x0 + i + 1;
        }
    }

    @Override
    public void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
        for (int y = ay0; y < ay1; y++) {
            double dy = y + 0.5;
            if (axis) {
                axisRow(y, dy, ax0, ax1, s);
                continue;
            }
            int xa = ax0, xb = ax1;
            if (bounded) {
                if (!PixelOps.touchSpan(bound, y, ax0, ax1, s.span)) continue;
                xa = s.span[0]; xb = s.span[1];
            }
            edge(y, dy, xa, xb);
        }
    }

    /** 軸平行の姿勢の 1 行。 */
    private void axisRow(int y, double dy, int ax0, int ax1, Scratch s) {
        float ly = lys[y - y0];
        if (clipped) Ring.clipRow(clip, dy, s);
        boolean core = ring.coreRow(ly, s.tmp);
        int a = ax0, b = ax0;
        if ((!clipped || s.clipLo <= s.clipHi) && (core || ring.flat(ly, s.tmp))) {
            double p = pose.applyX(s.tmp[0], 0), q = pose.applyX(s.tmp[1], 0), lo = Math.min(p, q) + 1e-3, hi = Math.max(p, q) - 1e-3;
            if (clipped) { lo = Math.max(lo, s.clipLo); hi = Math.min(hi, s.clipHi); }
            a = Math.max(ax0, Math.min(ax1, (int) Math.ceil(lo - 0.5)));
            b = Math.max(a, Math.min(ax1, (int) Math.floor(hi - 0.5) + 1));
        }
        edge(y, dy, ax0, a);
        if (b > a && core) inside(y, ly, a, b, 1f, s);
        else if (b > a) { // 縁の行の直線の部分: 被覆率は半分ごとに一定
            int m = Math.max(a, Math.min(b, (int) Math.floor(pose.applyX(ring.middle(), 0) - 0.5) - 1)), n = Math.min(b, m + 4);
            flatPart(y, ly, a, m, s);
            edge(y, dy, m, n);
            flatPart(y, ly, n, b, s);
        }
        edge(y, dy, b, ax1);
    }

    /** 縁の行の、被覆率が一定の {@code [a, b)}（1 点で求める）。 */
    private void flatPart(int y, float ly, int a, int b, Scratch s) {
        if (b <= a) return;
        float cov = SoftShapes.coverage(SoftShapes.sdRoundRect(lxs[a - x0], ly, sx0, sy0, sx1, sy1, rx, ry), scale);
        if (cov > 0f) inside(y, ly, a, b, cov, s);
    }

    /** 被覆率 {@code cov} が一定でクリップの内側の {@code [a, b)}。 */
    private void inside(int y, float ly, int a, int b, float cov, Scratch s) {
        int base = y * w;
        if (rowConst) {
            PixelOps.fill(px, base + a, base + b, tint(ramp.colorAtPoint(lxs[a - x0], ly), cov));
            return;
        }
        if (hasCol) {
            boolean plain = cov >= 1f && opacity >= 1f;
            for (int x = a; x < b; x++) {
                int c = plain ? colFinal[x - x0] : tint(colFinal[x - x0], cov);
                if (c != 0) px[base + x] = SoftShapes.over(c, px[base + x]);
            }
            return;
        }
        float fy = rows && cov >= 1f ? foldY(ly) : Float.NaN;
        int cur = a;
        if (!Float.isNaN(fy)) {
            for (int i = 0; i < cuts; i++) {
                int ca = Math.max(cur, cutA[i]), cb = Math.min(b, cutB[i]);
                if (cb <= ca) continue;
                for (int x = cur; x < ca; x++) px[base + x] = ramp.paintColor(ramp.colorAtPoint(lxs[x - x0], ly), px[base + x], 1f, opacity);
                ramp.paintRow(cols, x0, fy, px, base, ca, cb, opacity, s);
                cur = cb;
            }
        }
        for (int x = cur; x < b; x++) px[base + x] = ramp.paintColor(ramp.colorAtPoint(lxs[x - x0], ly), px[base + x], cov, opacity);
    }

    /** 色 {@code c}（事前乗算）に被覆率と不透明度を掛けた色。 */
    private int tint(int c, float cov) {
        c = SoftShapes.scalePremul(c, cov);
        return c != 0 && opacity < 1f ? SoftShapes.scalePremul(c, opacity) : c;
    }

    /** 最初のタイルへ畳んだ縦の位置（継ぎ目・隙間の近くの行は NaN）。 */
    private float foldY(float y) {
        Tiling t = ramp.tiling();
        if (!(t.stepY() > 0f)) return y;
        float d = Tiling.fold(y, t.y(), t.stepY()), size = t.h();
        return d < size && Math.min(d, size - d) >= 0.5f / ramp.scale() ? t.y() + d : Float.NaN;
    }

    /** {@code [a, b)} を 1 画素ずつ塗る（縁・角・斜めの姿勢）。 */
    private void edge(int y, double dy, int a, int b) {
        int base = y * w;
        for (int x = a; x < b; x++) {
            double dx = x + 0.5;
            float lx = (float) inv.applyX(dx, dy), ly = (float) inv.applyY(dx, dy);
            float cov = lx >= coreX0 && lx <= coreX1 && ly >= coreY0 && ly <= coreY1 ? 1f
                    : SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, sx0, sy0, sx1, sy1, rx, ry), scale);
            if (cov <= 0f) continue;
            float k = opacity;
            if (clipped) {
                k *= clip.coverage(dx, dy);
                if (k <= 0f) continue;
            }
            px[base + x] = ramp.paintColor(ramp.colorAtPoint(lx, ly), px[base + x], cov, k);
        }
    }
}
