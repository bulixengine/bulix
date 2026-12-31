package io.github.bulixengine.core.l4_paint.software.tile;

import io.github.bulixengine.core.l4_paint.emit.Clip;
import io.github.bulixengine.core.l4_paint.emit.SoftShapes;
import io.github.bulixengine.core.l4_paint.model.BlendMode;
import io.github.bulixengine.core.l1_base.raster.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.software.pixel.Blur;
import io.github.bulixengine.core.l4_paint.software.pixel.PixelBlend;

/**
 * 保つ層の合成の画素の処理（BX-300・BX-304。計画書 §1.20 決定 CI・CO ④）: 画面の 1 枚のタイル（{@value TileSurface#SIZE}×{@value TileSurface#SIZE}・
 * 行の幅 {@value TileSurface#SIZE} の作業用の画素。L1 に収まる 16 KB）へ、段（画面と同じ座標の疎なタイルの面 {@link TileSurface}）の同じタイルと、
 * 保つ層（{@link Plane}。層の局所の座標の面を姿勢で写す）を重ねる。並べ方と並列は {@link TileCompositor}。状態を持たない。
 *
 * <p>見た目は Chrome の合成と同じ: 層は画素の中心を逆に写した点を双一次で読み（層の画素の縁は透明の余白なので外は透明。整数の平行移動は写さずに
 * 読む）、クリップ（祖先の切り抜き）の被覆率と不透明度を掛け、混合で重ねる。読む点は 16.16 の固定小数で行の上を足していき、行のうち層に掛かる区間
 * だけを読む。区間の始まりと読む点の初めの値は層の範囲の左端から決めるので、どのタイル・どの描き直す範囲で重ねても画素はビットで同じ
 * （差分のフレームと全面のフレームが一致する）。区間の内側の 4 点が全て層の中に入る所は端の丸めと外の判定を飛ばして読む（境界抜きの内側の道）。</p>
 */
public final class LayerComposite {
    private static final int SIZE = TileSurface.SIZE, SHIFT = TileSurface.SHIFT, MASK = SIZE - 1;

    private LayerComposite() {
    }

    /** 重ねる保つ層 1 枚（姿勢の逆・不透明度・混合・クリップ・画面の範囲）。フレームごとに {@link #set} で設定し直して使い回す。 */
    static final class Plane {
        TileSurface src;
        /** 整数の平行移動（写さずに読む）と、その移動量（画面 → 層）。 */
        boolean shift;
        int tx, ty;
        double ia, ib, ic, id, ie, jf;
        long du, dv;
        float opacity;
        /** クリップの無いときの不透明度の重み（{@link SoftShapes#scalePremul} と同じ {@code round(opacity × 256)}。256 なら掛けない）。 */
        int alpha256;
        BlendMode blend;
        boolean normal;
        Clip clip;
        boolean clipped;
        /** クリップの被覆率が 1 の画素の範囲 {@code [cx0, cx1) × [cy0, cy1)}（画素の中心がクリップの内側の矩形に入る。被覆率を求めない。BX-303）。 */
        int cx0, cy0, cx1, cy1;
        /** 重ねる画面の範囲 {@code [x0, x1) × [y0, y1)}。 */
        int x0, y0, x1, y1;

        /** 層の面 {@code src} を姿勢 {@code toDst}（層の画素 → 画面）で画面の範囲 {@code bounds} へ重ねる設定（姿勢が逆に写せなければ偽）。 */
        boolean set(TileSurface src, Matrix2D toDst, float opacity, BlendMode blend, Clip clip, int[] bounds) {
            if (bounds == null || opacity <= 0f || bounds[2] <= bounds[0] || bounds[3] <= bounds[1]) return false;
            Matrix2D inv = toDst.invert();
            if (inv == null || !inv.isFinite()) return false;
            this.src = src;
            ia = inv.a();
            ib = inv.b();
            ic = inv.c();
            id = inv.d();
            ie = inv.e();
            jf = inv.f();
            shift = ia == 1.0 && ib == 0.0 && ic == 0.0 && id == 1.0 && ie == Math.rint(ie) && jf == Math.rint(jf);
            tx = (int) ie;
            ty = (int) jf;
            du = fixed(ia);
            dv = fixed(ib);
            this.opacity = opacity;
            alpha256 = opacity >= 1f ? 256 : Math.round(opacity * 256f);
            this.blend = blend;
            normal = blend == null || blend == BlendMode.NORMAL;
            this.clip = clip;
            clipped = clip != null && !clip.parts().isEmpty();
            // 画素 x の被覆率は中心 x + 0.5 が内側の矩形 [ix0, ix1] に入れば 1（Clip#coverage の初めの判定と同じ）
            boolean inside = clipped && clip.ix0() <= clip.ix1() && clip.iy0() <= clip.iy1();
            cx0 = inside ? (int) Math.max(Integer.MIN_VALUE + 1, Math.ceil(clip.ix0() - 0.5)) : 0;
            cx1 = inside ? (int) Math.min(Integer.MAX_VALUE - 1, Math.floor(clip.ix1() - 0.5)) + 1 : 0;
            cy0 = inside ? (int) Math.max(Integer.MIN_VALUE + 1, Math.ceil(clip.iy0() - 0.5)) : 0;
            cy1 = inside ? (int) Math.min(Integer.MAX_VALUE - 1, Math.floor(clip.iy1() - 0.5)) + 1 : 0;
            x0 = bounds[0];
            y0 = bounds[1];
            x1 = bounds[2];
            y1 = bounds[3];
            return true;
        }

        /** 1 画素の手間の重み（並列にする閾値。双一次で読む画素は塗りの約 4 倍）。 */
        int weight() { return shift ? 1 : 4; }
    }

    // ---- 段 ----

    /**
     * 段の面 {@code seg}（画面と同じ座標・同じ格子）のタイル {@code t} を、作業用のタイル {@code s}（{@code bw × bh}）へ src-over で重ねる。
     * 透明なタイルは飛ばし、不透明な単色のタイルは塗りつぶす。
     */
    static void segment(TileSurface seg, int t, int[] s, int bw, int bh) {
        int[] a = seg.tile(t);
        if (a == null) {
            int c = seg.solid(t);
            if (c == 0) return;
            for (int y = 0; y < bh; y++) {
                int o = y << SHIFT, e = o + bw;
                if ((c >>> 24) == 0xFF) java.util.Arrays.fill(s, o, e, c);
                else for (; o < e; o++) s[o] = SoftShapes.over(c, s[o]);
            }
            return;
        }
        for (int y = 0; y < bh; y++) {
            for (int o = y << SHIFT, e = o + bw; o < e; o++) {
                int c = a[o];
                if (c != 0) s[o] = SoftShapes.over(c, s[o]);
            }
        }
    }

    // ---- 層 ----

    /** 並列の 1 本ごとの作業用の配列（タイルの行ごとの区間と読む点。使い回す）。 */
    static final class Lane {
        final double[] span = new double[2];
        final int[] a = new int[SIZE], b = new int[SIZE], ia = new int[SIZE], ib = new int[SIZE];
        final long[] u = new long[SIZE], v = new long[SIZE];
    }

    /** 写す層を読む帯の幅（タイルの列をこの幅ずつ、全部の行で読む）。 */
    static final int BAND = 16;

    /**
     * 保つ層 {@code p} を、画面の {@code (px0, py0)} から {@code bw × bh} のタイルの作業用の画素 {@code s} へ重ねる（層の範囲と交わる所だけ）。
     */
    static void layer(Plane p, int[] s, int px0, int py0, int bw, int bh, Lane lane) {
        int cx0 = Math.max(px0, p.x0), cx1 = Math.min(px0 + bw, p.x1), cy0 = Math.max(py0, p.y0), cy1 = Math.min(py0 + bh, p.y1);
        if (cx1 <= cx0 || cy1 <= cy0) return;
        if (p.shift) shifted(p, s, px0, py0, cx0, cy0, cx1, cy1);
        else mapped(p, s, px0, py0, cx0, cy0, cx1, cy1, lane);
    }

    /**
     * 整数の平行移動: 層の画素をそのまま読む（読むタイルが変わる所でだけ引き直す）。クリップの内側の矩形の中で不透明度と混合の無い区間は、不透明な
     * 画素を写すだけにする（不透明な単色のタイルは埋める。BX-313K。スクロールの中身の層を毎フレーム重ねる費用）。
     */
    private static void shifted(Plane p, int[] s, int px0, int py0, int cx0, int cy0, int cx1, int cy1) {
        TileSurface src = p.src;
        int sw = src.width, sh = src.height;
        boolean plain = p.alpha256 >= 256 && p.normal;
        for (int y = cy0; y < cy1; y++) {
            int v = y + p.ty;
            if (v < 0 || v >= sh) continue;
            int rowT = (v >> SHIFT) * src.cols, ly = (v & MASK) << SHIFT, so = (y - py0) << SHIFT;
            int x = Math.max(cx0, -p.tx), xe = Math.min(cx1, sw - p.tx);
            boolean rowInside = plain && (!p.clipped || (y >= p.cy0 && y < p.cy1));
            while (x < xe) {
                int u = x + p.tx, t = rowT + (u >> SHIFT);
                int run = Math.min(xe, x + (SIZE - (u & MASK)));
                int[] a = src.tile(t);
                int solid = a == null ? src.solid(t) : 0;
                if (a == null && solid == 0) {
                    x = run;
                    continue;
                }
                if (rowInside && (!p.clipped || (x >= p.cx0 && run <= p.cx1))) {
                    int o = so + x - px0, len = run - x;
                    if (a == null) {
                        if ((solid >>> 24) == 255) java.util.Arrays.fill(s, o, o + len, solid);
                        else for (int k = o, e = o + len; k < e; k++) s[k] = SoftShapes.over(solid, s[k]);
                    } else {
                        copyOver(a, ly | (u & MASK), s, o, len);
                    }
                    x = run;
                    continue;
                }
                for (; x < run; x++, u++) {
                    int c = a == null ? solid : a[ly | (u & MASK)];
                    if (c != 0) put(p, s, so + x - px0, c, x, y);
                }
            }
        }
    }

    /** タイルの行 {@code a[from .. from+len)} を {@code s[o ..]} へ重ねる（不透明な画素は写し、透明な画素は飛ばす）。 */
    private static void copyOver(int[] a, int from, int[] s, int o, int len) {
        for (int k = 0; k < len; k++) {
            int c = a[from + k];
            if (c == 0) continue;
            if ((c >>> 24) == 255) s[o + k] = c;
            else s[o + k] = SoftShapes.over(c, s[o + k]);
        }
    }

    /**
     * 姿勢で写す: まず行ごとに、層の範囲の左端から読む点（16.16 の固定小数）と層に掛かる区間を決め（{@link #clampSpan}）、区間のうちこのタイルの
     * 列と、4 点が全て層の中に入る列（{@link #inner}。端の丸めと外の判定をしない）を {@code lane} に置く。次に、タイルを {@value #BAND} 列の帯
     * ずつ、全部の行で読む（回った層を 64 列の行のまま読むと、行ごとに層の画素の多くの行を渡り、L1 から溢れた。帯にすると読む層の画素が帯の
     * 周りに収まる）。読む点は区間の始めからの整数の足し算なので、帯の分け方で値は変わらない。
     */
    private static void mapped(Plane p, int[] s, int px0, int py0, int cx0, int cy0, int cx1, int cy1, Lane lane) {
        TileSurface src = p.src;
        int sw = src.width, sh = src.height;
        long uMax = (long) sw << 16, vMax = (long) sh << 16, uIn = (long) (sw - 1) << 16, vIn = (long) (sh - 1) << 16;
        double bx = p.x0 + 0.5;
        double[] span = lane.span;
        int[] ra = lane.a, rb = lane.b, ria = lane.ia, rib = lane.ib;
        long[] ru = lane.u, rv = lane.v;
        int rows = cy1 - cy0, live = 0;
        for (int r = 0; r < rows; r++) {
            ra[r] = rb[r] = 0;
            double cy = cy0 + r + 0.5;
            double u0 = p.ia * bx + p.ic * cy + p.ie - 0.5, v0 = p.ib * bx + p.id * cy + p.jf - 0.5;
            span[0] = p.x0;
            span[1] = p.x1;
            if (!clampSpan(u0, p.ia, -1.0, sw, p.x0, span) || !clampSpan(v0, p.ib, -1.0, sh, p.x0, span)) continue;
            int xs = Math.max(p.x0, (int) Math.floor(span[0]) - 1), xe = Math.min(p.x1, (int) Math.ceil(span[1]) + 1);
            int a = Math.max(xs, cx0), b = Math.min(xe, cx1);
            if (a >= b) continue;
            long u = fixed(u0 + p.ia * (xs - p.x0)) + p.du * (a - xs), v = fixed(v0 + p.ib * (xs - p.x0)) + p.dv * (a - xs);
            // 4 点が全て層の中に入る列 [ia, ib)（u ∈ [0, 幅 − 1)・v ∈ [0, 高さ − 1)）
            int n = b - a;
            long from = Math.max(from(u, p.du, 0L, uIn), from(v, p.dv, 0L, vIn));
            long to = Math.min(to(u, p.du, 0L, uIn, n), to(v, p.dv, 0L, vIn, n));
            ra[r] = a;
            rb[r] = b;
            ria[r] = a + (int) Math.min(n, from);
            rib[r] = Math.max(ria[r], a + (int) Math.max(0L, to));
            ru[r] = u;
            rv[r] = v;
            live++;
        }
        if (live == 0) return;
        for (int band = cx0; band < cx1; band += BAND) {
            int bandEnd = Math.min(cx1, band + BAND);
            for (int r = 0; r < rows; r++) {
                int x = Math.max(ra[r], band), end = Math.min(rb[r], bandEnd);
                if (x >= end) continue;
                int y = cy0 + r, so = (y - py0) << SHIFT;
                long u = ru[r] + p.du * (x - ra[r]), v = rv[r] + p.dv * (x - ra[r]);
                for (int e = Math.min(end, ria[r]); x < e; x++, u += p.du, v += p.dv) edge(p, s, so, px0, x, y, u, v, uMax, vMax);
                int ie = Math.min(end, rib[r]);
                if (ie > x) {
                    inner(p, s, so, px0, x, ie, y, u, v);
                    u += p.du * (ie - x);
                    v += p.dv * (ie - x);
                    x = ie;
                }
                for (; x < end; x++, u += p.du, v += p.dv) edge(p, s, so, px0, x, y, u, v, uMax, vMax);
            }
        }
    }

    /** 端の列: 外の判定をして端の画素で丸めて読む。 */
    private static void edge(Plane p, int[] s, int so, int px0, int x, int y, long u, long v, long uMax, long vMax) {
        if (u <= -65536L || v <= -65536L || u >= uMax || v >= vMax) return;
        int c = sample(p.src, u, v);
        if (c != 0) put(p, s, so + x - px0, c, x, y);
    }

    /** 内側の列 {@code [x, xe)}: 4 点が全て層の中に入る（丸めと外の判定をしない）。同じタイルを続けて読む間は引き直さない。 */
    private static void inner(Plane p, int[] s, int so, int px0, int x, int xe, int y, long u, long v) {
        TileSurface src = p.src;
        int cols = src.cols, lastT = -1, solid = 0;
        int[] a = null;
        for (; x < xe; x++, u += p.du, v += p.dv) {
            int ux = (int) (u >> 16), vy = (int) (v >> 16);
            int c00, c10, c01, c11;
            if ((ux & MASK) != MASK && (vy & MASK) != MASK) {
                int t = (vy >> SHIFT) * cols + (ux >> SHIFT);
                if (t != lastT) {
                    lastT = t;
                    a = src.tile(t);
                    solid = a == null ? src.solid(t) : 0;
                }
                if (a == null) {
                    if (solid != 0) put(p, s, so + x - px0, solid, x, y);
                    continue;
                }
                int o = ((vy & MASK) << SHIFT) | (ux & MASK);
                c00 = a[o];
                c10 = a[o + 1];
                c01 = a[o + SIZE];
                c11 = a[o + SIZE + 1];
            } else {
                c00 = src.get(ux, vy);
                c10 = src.get(ux + 1, vy);
                c01 = src.get(ux, vy + 1);
                c11 = src.get(ux + 1, vy + 1);
            }
            int c = c00 == c10 && c00 == c01 && c00 == c11 ? c00 : Blur.bilinear(c00, c10, c01, c11, (int) ((u >> 8) & 0xFF), (int) ((v >> 8) & 0xFF));
            if (c != 0) put(p, s, so + x - px0, c, x, y);
        }
    }

    /** {@code lo ≤ s + ds × k < hi} を満たす {@code k ≥ 0} の区間 {@code [from, to)} の始まり（0 以上）。 */
    static long from(long s, long ds, long lo, long hi) {
        if (ds == 0) return 0L;
        if (ds > 0) return Math.max(0L, Math.ceilDiv(lo - s, ds));
        return Math.max(0L, Math.floorDiv(s - hi, -ds) + 1);
    }

    /** {@code lo ≤ s + ds × k < hi} を満たす {@code k} の区間 {@code [from, to)} の終わり（{@code n} 以下。空なら始まり以下）。 */
    static long to(long s, long ds, long lo, long hi, int n) {
        if (ds == 0) return s >= lo && s < hi ? n : 0L;
        if (ds > 0) return Math.min(n, Math.ceilDiv(hi - s, ds));
        return Math.min(n, Math.floorDiv(s - lo, -ds) + 1);
    }

    /** 1 画素を不透明度とクリップの被覆率を掛けて作業用のタイルへ重ねる（被覆率が 1 の範囲はクリップの無い層と同じ式）。 */
    private static void put(Plane p, int[] s, int o, int c, int x, int y) {
        if (p.clipped && (x < p.cx0 || x >= p.cx1 || y < p.cy0 || y >= p.cy1)) {
            float k = p.opacity * p.clip.coverage(x + 0.5, y + 0.5);
            if (k <= 0f) return;
            if (k < 1f) c = SoftShapes.scalePremul(c, k);
        } else if (p.alpha256 < 256) {
            c = SoftShapes.scale256(c, p.alpha256);
        }
        s[o] = p.normal ? SoftShapes.over(c, s[o]) : PixelBlend.blend(p.blend, c, s[o]);
    }

    private static long fixed(double s) {
        return Math.round(s * 65536.0);
    }

    /**
     * 行の上の 1 次式 {@code s(x) = s0 + ds × (x − x0)} が {@code (lo, hi)} に入る {@code x} の区間を {@code span = {from, to}} と交わす（空なら偽）。
     * 区間の端は丸めの分だけ外へ広げて使い、画素ごとの判定が最後の線を引く。
     */
    private static boolean clampSpan(double s0, double ds, double lo, double hi, int x0, double[] span) {
        if (ds == 0.0) return s0 > lo && s0 < hi;
        double a = x0 + (lo - s0) / ds, b = x0 + (hi - s0) / ds;
        if (a > b) {
            double t = a;
            a = b;
            b = t;
        }
        span[0] = Math.max(span[0], a);
        span[1] = Math.min(span[1], b);
        return span[0] < span[1] + 2;
    }

    /**
     * 事前乗算の画素の双一次補間（範囲の外は端の画素）。項目の画像と文字の拡大縮小が使う。重みは端数を 1/256 に丸めた整数（{@link #weight}）で、
     * 混ぜるのはタイルの面（{@link #sample}）・縮めたぼかしと同じ {@link Blur#bilinear}（BX-313K の重さ「中」の不具合。以前は色ごとに浮動小数で混ぜて丸め、
     * CPU の画像の 1 画素の時間の 3/4 を占めた）。
     */
    public static int bilinear(Pixmap pm, float u, float v) {
        int w = pm.width(), h = pm.height();
        int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1);
        int ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        int[] p = pm.pixels();
        return mix(p[ya * w + xa], p[ya * w + xb], p[yb * w + xa], p[yb * w + xb], weight(u - x0), weight(v - y0));
    }

    /** 端数 {@code f}（0 以上 1 未満）の 1/256 の重み（0〜256。四捨五入）。 */
    static int weight(float f) {
        return (int) (f * 256f + 0.5f);
    }

    /** 4 色を重み {@code wx, wy}（0〜256）で混ぜる。4 色が同じなら混ぜない（混ぜても同じ色）。 */
    public static int mix(int c00, int c10, int c01, int c11, int wx, int wy) {
        if (c00 == c10 && c00 == c01 && c00 == c11) return c00;
        return Blur.bilinear(c00, c10, c01, c11, wx, wy);
    }

    /**
     * タイルの面の双一次補間（16.16 の固定小数の点 {@code (u, v)}。端は端の画素。重みは 1/256 の整数〈{@link Blur#bilinear}〉）。4 点が 1 枚の
     * タイルに収まればタイルを 1 度だけ引き、4 点が同じ色なら混ぜない。
     */
    static int sample(TileSurface pm, long u, long v) {
        int w = pm.width, h = pm.height;
        int x0 = (int) (u >> 16), y0 = (int) (v >> 16);
        int fx = (int) ((u >> 8) & 0xFF), fy = (int) ((v >> 8) & 0xFF);
        int xa = Math.clamp(x0, 0, w - 1), xb = Math.clamp(x0 + 1, 0, w - 1);
        int ya = Math.clamp(y0, 0, h - 1), yb = Math.clamp(y0 + 1, 0, h - 1);
        int c00, c10, c01, c11;
        if ((xa >> SHIFT) == (xb >> SHIFT) && (ya >> SHIFT) == (yb >> SHIFT)) {
            int t = (ya >> SHIFT) * pm.cols + (xa >> SHIFT);
            int[] a = pm.tile(t);
            if (a == null) return pm.solid(t);
            int ra = (ya & MASK) << SHIFT, rb = (yb & MASK) << SHIFT;
            c00 = a[ra | (xa & MASK)];
            c10 = a[ra | (xb & MASK)];
            c01 = a[rb | (xa & MASK)];
            c11 = a[rb | (xb & MASK)];
        } else {
            c00 = pm.get(xa, ya);
            c10 = pm.get(xb, ya);
            c01 = pm.get(xa, yb);
            c11 = pm.get(xb, yb);
        }
        if (c00 == c10 && c00 == c01 && c00 == c11) return c00; // 平らな所は混ぜない
        return Blur.bilinear(c00, c10, c01, c11, fx, fy);
    }

}
