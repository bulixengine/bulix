package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.GpuRecords;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

/**
 * 画像 1 枚が欠けずに塗る画素の矩形（BX-405F）: 形の縁・切り抜き・画像の端のどれにも掛からず、矩形のシェーダー（{@code ShaderSources.RECT_FRAGMENT} の
 * op 7）の被覆率が 1 になる画素。不透明な画像なら、この中の画素は下に何があっても画像の色になる。
 *
 * <p>どの画素かはシェーダーと同じ式で決める: 画素の中心が形の縁から内へ {@code 0.5 / 平均の拡大率}（局所の単位）離れていれば被覆率は 1、外へ同じだけ
 * 離れていれば 0。CSS px と画素の倍率が端数の頁では、描く先の端に揃えた形の縁が計算の丸めで {@link #EPS} 画素までずれるので、その分は揃っていると
 * みなす（被覆率の差は 0.001 より小さく、8 ビットの画素に残っている下の色は変わらない）。回した形・角の丸い形・敷き詰めた画像は、塗る画素が無いと
 * 答える（調べないだけで、描き方は変わらない）。使い回す作業用で、割り当てない。</p>
 */
final class PixelCover {
    /** 揃っているとみなす、縁のずれ（画素）。 */
    static final double EPS = 1.0 / 1024;

    /** 欠けずに塗る画素（{@code [x0, x1) × [y0, y1)}。無ければ {@code x1 <= x0} か {@code y1 <= y0}）。 */
    private int x0, y0, x1, y1;

    private void none() { x0 = y0 = x1 = y1 = 0; }

    boolean isEmpty() { return x1 <= x0 || y1 <= y0; }

    /**
     * 画像の図形（{@link RectStream#pushImage} と同じ引数）が欠けずに塗る画素を求める。
     *
     * @return 塗る画素があるか
     */
    boolean of(Matrix2D pose, float bx0, float by0, float bx1, float by1, float px0, float py0, float sx, float sy, float sx0, float sy0, float sx1, float sy1,
               float[] rx, float[] ry, int imgW, int imgH, float stepX, float stepY, Tiling tiling, GpuClip[] clips) {
        none();
        double a = pose.a(), d = pose.d();
        if (pose.b() != 0 || pose.c() != 0 || !(a > 0) || !(d > 0) || sx == 0f || sy == 0f || tiling.tiles() || rounded(rx) || rounded(ry)) return false;
        x0 = y0 = Integer.MIN_VALUE;
        x1 = y1 = Integer.MAX_VALUE;
        double scale = Math.sqrt(a * d), e = pose.e(), f = pose.f();
        inside(a * sx0 + e, a * sx1 + e, 0.5 * a / scale - EPS, d * sy0 + f, d * sy1 + f, 0.5 * d / scale - EPS);
        inside(a * bx0 + e, a * bx1 + e, EPS, d * by0 + f, d * by1 + f, EPS); // 描く四角形
        // 画像の置き場（端から rim の外は透明。シェーダーの imgAt）
        double rimX = Math.min(0.5, 0.498 * stepX), rimY = Math.min(0.5, 0.498 * stepY);
        double u0 = px0 - rimX / sx, u1 = px0 + (imgW + rimX) / sx, v0 = py0 - rimY / sy, v1 = py0 + (imgH + rimY) / sy;
        inside(a * Math.min(u0, u1) + e, a * Math.max(u0, u1) + e, EPS, d * Math.min(v0, v1) + f, d * Math.max(v0, v1) + f, EPS);
        for (int i = 0, n = clips == null ? 0 : clips.length; i < n; i++) clip(clips[i]);
        return !isEmpty();
    }

    /** 画素の中心が、デバイス画素の矩形の縁から内へ {@code inX}・{@code inY} 以上離れた画素に絞る。 */
    private void inside(double left, double right, double inX, double top, double bottom, double inY) {
        x0 = Math.max(x0, (int) Math.ceil(left + inX - 0.5));
        x1 = Math.min(x1, (int) Math.floor(right - inX - 0.5) + 1);
        y0 = Math.max(y0, (int) Math.ceil(top + inY - 0.5));
        y1 = Math.min(y1, (int) Math.floor(bottom - inY - 0.5) + 1);
    }

    private void clip(GpuClip c) {
        Matrix2D v = c.inv();
        if (v.b() != 0 || v.c() != 0 || !(v.a() > 0) || !(v.d() > 0) || !(c.scale() > 0f) || rounded(c.rx()) || rounded(c.ry())) {
            none();
            return;
        }
        inside((c.x0() - v.e()) / v.a(), (c.x1() - v.e()) / v.a(), 0.5 / c.scale() / v.a() - EPS,
                (c.y0() - v.f()) / v.d(), (c.y1() - v.f()) / v.d(), 0.5 / c.scale() / v.d() - EPS);
    }

    private static boolean rounded(float[] r) { return r[0] > 0f || r[1] > 0f || r[2] > 0f || r[3] > 0f; }

    /** 描く範囲（鋏 {@code scissor}〈{@code {x, y, 幅, 高さ}} の列。null は全面 {@code w × h}〉）の全ての画素を塗るか。 */
    boolean spans(int[] scissor, int w, int h) {
        if (isEmpty()) return false;
        if (scissor == null) return holds(0, 0, w, h);
        for (int o = 0; o + 3 < scissor.length; o += 4) {
            if (!holds(scissor[o], scissor[o + 1], scissor[o] + scissor[o + 2], scissor[o + 1] + scissor[o + 3])) return false;
        }
        return true;
    }

    private boolean holds(int left, int top, int right, int bottom) { return left >= x0 && top >= y0 && right <= x1 && bottom <= y1; }

    /** 記録の表 {@code trees} の図形 {@code slot} が色を付けうる画素（描く先 {@code w × h} の中の分）が、全てこの中にあるか。回した図形は調べない（無いと答える）。 */
    boolean hides(GpuRecords trees, int slot, int w, int h) {
        if (trees.transform(slot, 1) != 0f || trees.transform(slot, 2) != 0f) return false;
        double a = trees.transform(slot, 0), d = trees.transform(slot, 3), e = trees.transform(slot, 4), f = trees.transform(slot, 5);
        double l = a * trees.shape(slot, 0) + e, t = d * trees.shape(slot, 1) + f, r = a * trees.shape(slot, 2) + e, b = d * trees.shape(slot, 3) + f;
        // 縁の滑らかな画素: 中心が、縁から外へ（縦横の倍率が同じなら）0.5 画素より近い画素
        double scale = Math.sqrt(Math.abs(a * d)), nearX = 0.5 * Math.abs(a) / scale - EPS, nearY = 0.5 * Math.abs(d) / scale - EPS;
        int from = Math.max(0, (int) Math.floor(Math.min(l, r) - nearX + 0.5)), to = Math.min(w, (int) Math.ceil(Math.max(l, r) + nearX - 0.5));
        int up = Math.max(0, (int) Math.floor(Math.min(t, b) - nearY + 0.5)), down = Math.min(h, (int) Math.ceil(Math.max(t, b) + nearY - 0.5));
        return to <= from || down <= up || holds(from, up, to, down);
    }
}
