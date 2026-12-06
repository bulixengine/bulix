package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;

import com.nishiyu.enderframelib.core.paint.emit.Clip;

import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.font.GlyphBitmap;

/** 画素を書く命令（形の塗り・グラデーション・字形）の本体と、行ごとの画素塗りの部品。{@link SoftwareRenderBackend} は記録だけを行い、画素の書き込みはここ。 */
final class PixelOps {
    private PixelOps() {}

    /** 1 行の区間の数の上限（形の値の区間〔軸平行は行ごと、斜めは局所の矩形を写した四角形〕と、描く範囲の外の左右 2 つ）。 */
    static final int MAX_SPANS = Math.max(Ring.MAX_ROW, Ring.MAX_RECTS) + 2;

    /** 描く範囲の四角形と行の帯の比較に足す余裕（device px）。範囲を広げる向きにだけ足す（飛ばす画素を減らす向き）。 */
    private static final double TOUCH_EPS = 1e-4;

    /**
     * 描く範囲（局所の矩形を姿勢で写した凸の四角形 {@code q}。頂点 4 つの x, y）に、画素の正方形 {@code [x, x+1] × [y, y+1]} が触れる
     * 画素の区間を {@code [ax0, ax1)} の中で求め、{@code out[0], out[1]} に書く。無ければ false。軸平行の姿勢では外接矩形
     * （{@link SceneRasterizer#paintRange} の床・天井）と同じ区間になる。斜めの姿勢では、外接矩形の隅（四角形に触れない画素）を除く（M3e-2）。
     */
    static boolean touchSpan(double[] q, int y, int ax0, int ax1, int[] out) {
        double top = y - TOUCH_EPS, bottom = y + 1 + TOUCH_EPS, lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double ax = q[2 * i], ay = q[2 * i + 1];
            if (ay >= top && ay <= bottom) { lo = Math.min(lo, ax); hi = Math.max(hi, ax); }
            int j = (i + 1) & 3;
            double bx = q[2 * j], by = q[2 * j + 1];
            for (int k = 0; k < 2; k++) { // 辺と帯の上下の線の交点（凸なので、帯の中の x の範囲は頂点と交点で決まる）
                double line = k == 0 ? top : bottom;
                if ((ay - line) * (by - line) < 0) {
                    double x = ax + (line - ay) * (bx - ax) / (by - ay);
                    lo = Math.min(lo, x); hi = Math.max(hi, x);
                }
            }
        }
        if (hi < lo) return false;
        int a = Math.max(ax0, (int) Math.floor(lo - TOUCH_EPS)), b = Math.min(ax1, (int) Math.floor(hi + TOUCH_EPS) + 1);
        if (b <= a) return false;
        out[0] = a; out[1] = b;
        return true;
    }

    /** 局所の矩形 {@code (x0, y0)-(x1, y1)} を姿勢 {@code pose} で写した四角形を {@code q} に書く（{@link #touchSpan} の入力）。 */
    static void boundQuad(Matrix2D pose, double x0, double y0, double x1, double y1, double[] q) {
        q[0] = pose.applyX(x0, y0); q[1] = pose.applyY(x0, y0);
        q[2] = pose.applyX(x1, y0); q[3] = pose.applyY(x1, y0);
        q[4] = pose.applyX(x1, y1); q[5] = pose.applyY(x1, y1);
        q[6] = pose.applyX(x0, y1); q[7] = pose.applyY(x0, y1);
    }

    /** 形の塗り（シェーダー＋形の値から導く近道の区間）の命令。 */
    static final class PaintOp extends Op {
        Matrix2D pose, inv;
        Clip clip;
        boolean clipped;
        float opacity;
        Shader shader;
        /** 形の値（{@link Ring}）。軸平行の姿勢で近道を使うなら {@link #rowRing}（行ごとの区間は {@link Ring#row}）。 */
        Ring ring;
        boolean rowRing;
        /** 斜めの姿勢の近道の領域（形の値の局所の矩形を画面へ写した四角形。頂点 4 つの x, y）と色（0 は飛ばす）。 */
        int nq;
        final double[] quad = new double[8 * MAX_SPANS];
        final int[] quadColor = new int[MAX_SPANS];
        private final float[] rects = new float[4 * Ring.MAX_RECTS];
        private final int[] rectColor = new int[Ring.MAX_RECTS];
        /**
         * 斜めの姿勢で描く範囲（局所の範囲を写した四角形 {@link #bound}）を持つか（M3e-2）。外接矩形のうち、画素の正方形が四角形に
         * 触れない画素はシェーダーを呼ばずに飛ばす。軸平行の姿勢が外接矩形で切るのと同じ規則を姿勢によらず使う（近道の切り替えによらない
         * 命令の意味。前は斜めの姿勢だけ外接矩形の隅まで評価し、局所の範囲の外へにじむシェーダー〔拡大した画像の双一次補間〕が描いていた）。
         */
        boolean bounded;
        final double[] bound = new double[8];

        /** 行を区間に分けるか（近道の領域か、描く範囲を持つ）。偽なら全画素を評価する。 */
        boolean spanned() { return bounded || rowRing || nq > 0; }

        @Override
        void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
            boolean any = spanned();
            for (int y = ay0; y < ay1; y++) {
                double dy = y + 0.5;
                if (!any) {
                    paintPixels(px, w, y, dy, ax0, ax1, inv, clip, clipped, opacity, shader);
                    continue;
                }
                int ns = rowSpans(y, dy, ax0, ax1, s);
                int cur = ax0;
                int base = y * w;
                for (int i = 0; i < ns; i++) {
                    int a = Math.max(s.a[i], cur), b = Math.min(s.b[i], ax1);
                    if (b <= a) continue;
                    if (a > cur) paintPixels(px, w, y, dy, cur, a, inv, clip, clipped, opacity, shader);
                    int c = s.c[i];
                    if (c != 0) {
                        if ((c >>> 24) == 255) java.util.Arrays.fill(px, base + a, base + b, c);
                        else for (int x = a; x < b; x++) px[base + x] = SoftShapes.over(c, px[base + x]);
                    }
                    cur = b;
                }
                if (cur < ax1) paintPixels(px, w, y, dy, cur, ax1, inv, clip, clipped, opacity, shader);
            }
        }
        /** 行 y の「塗りだけ／飛ばす」区間 [s.a, s.b) と色 s.c（0 は飛ばす）を開始位置の昇順で書き、数を返す（外は画素ごとに評価。診断も同じ区間で数える）。 */
        int rowSpans(int y, double dy, int ax0, int ax1, Scratch s) {
            int ns = 0;
            if (bounded) { // 描く範囲の外（左右）は飛ばす。行が範囲に触れなければ行の全体を飛ばす
                if (!touchSpan(bound, y, ax0, ax1, s.span)) { s.a[0] = ax0; s.b[0] = ax1; s.c[0] = 0; return 1; }
                if (s.span[0] > ax0) { s.a[ns] = ax0; s.b[ns] = s.span[0]; s.c[ns] = 0; ns++; }
                if (s.span[1] < ax1) { s.a[ns] = s.span[1]; s.b[ns] = ax1; s.c[ns] = 0; ns++; }
            }
            if (rowRing) ns = ringRow(dy, ax0, ax1, s, ns);
            for (int k = 0; k < nq; k++) {
                if (quadRow(k, dy, ax0, ax1, s.a, s.b, ns)) { s.c[ns] = quadColor[k]; ns++; }
            }
            for (int i = 1; i < ns; i++) { // 開始位置の昇順（区間は多くて数個）
                int a = s.a[i], b = s.b[i], c = s.c[i], j = i - 1;
                while (j >= 0 && s.a[j] > a) { s.a[j + 1] = s.a[j]; s.b[j + 1] = s.b[j]; s.c[j + 1] = s.c[j]; j--; }
                s.a[j + 1] = a; s.b[j + 1] = b; s.c[j + 1] = c;
            }
            return ns;
        }

        /**
         * 形の値の近道を命令に写す。軸平行の姿勢なら行ごとに区間を解き（{@link #ringRow}）、斜めの姿勢なら局所の矩形を画面の四角形にする。
         */
        void regions(Ring ring, float opacity, boolean axis) {
            this.ring = ring;
            if (axis) {
                rowRing = ring.regions();
                return;
            }
            int n = ring.rects(rects, rectColor);
            for (int k = 0; k < n; k++) quad(rects[4 * k], rects[4 * k + 1], rects[4 * k + 2], rects[4 * k + 3], rectColor[k], opacity);
        }

        /**
         * 行（中心の高さ {@code dy}）の形の値の区間を画素の区間にして {@code s.a, s.b, s.c} の {@code ns} 番目から書き、数を返す。端から 1e-3
         * 内側の中心だけを数え、色つきの区間はクリップの被覆率 1 の内側に限る（{@link #quadRow} と同じ規則）。
         */
        private int ringRow(double dy, int x0, int x1, Scratch s, int ns) {
            int m = ring.row(inv.applyY(x0 + 0.5, dy), s);
            for (int i = 0; i < m; i++) {
                int c = s.rc[i];
                double p = pose.applyX(s.lo[i], 0), q = pose.applyX(s.hi[i], 0);
                double lo = Math.min(p, q) + 1e-3, hi = Math.max(p, q) - 1e-3;
                if (clipped && c != 0) {
                    if (dy < clip.iy0() || dy > clip.iy1()) continue;
                    lo = Math.max(lo, clip.ix0()); hi = Math.min(hi, clip.ix1());
                }
                if (hi < lo) continue;
                int a = Math.max(x0, (int) Math.ceil(lo - 0.5)), b = Math.min(x1, (int) Math.floor(hi - 0.5) + 1);
                if (b <= a) continue;
                s.a[ns] = a; s.b[ns] = b; s.c[ns] = scaled(c, opacity); ns++;
            }
            return ns;
        }

        private void quad(float x0, float y0, float x1, float y1, int color, float opacity) {
            if (!(x1 > x0) || !(y1 > y0)) return;
            int o = 8 * nq;
            corner(o, x0, y0); corner(o + 2, x1, y0); corner(o + 4, x1, y1); corner(o + 6, x0, y1);
            quadColor[nq++] = scaled(color, opacity);
        }

        private static int scaled(int color, float opacity) { return color == 0 || opacity >= 1f ? color : SoftShapes.scalePremul(color, opacity); }

        private void corner(int o, float x, float y) { quad[o] = pose.applyX(x, y); quad[o + 1] = pose.applyY(x, y); }

        /**
         * 四角形 {@code k} が高さ {@code dy} の行で画素の中心を含む区間を {@code a[ns], b[ns]} に書く。無ければ false。端から 1e-3 内側
         * （縦も横も）の中心だけを数える。色つきの領域はクリップの被覆率 1 の内側に限る（クリップ自身の判定と同じ比較）。
         */
        private boolean quadRow(int k, double dy, int x0, int x1, int[] a, int[] b, int ns) {
            int o = 8 * k;
            double top = Math.min(Math.min(quad[o + 1], quad[o + 3]), Math.min(quad[o + 5], quad[o + 7]));
            double bottom = Math.max(Math.max(quad[o + 1], quad[o + 3]), Math.max(quad[o + 5], quad[o + 7]));
            if (dy < top + 1e-3 || dy > bottom - 1e-3) return false;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) & 3;
                double ax = quad[o + 2 * i], ay = quad[o + 2 * i + 1], bx = quad[o + 2 * j], by = quad[o + 2 * j + 1];
                if ((dy < ay) == (dy < by)) continue; // 辺が行の高さを跨がない（凸なので跨ぐ辺は 0 か 2）
                double x = ax + (dy - ay) * (bx - ax) / (by - ay);
                lo = Math.min(lo, x); hi = Math.max(hi, x);
            }
            lo += 1e-3; hi -= 1e-3;
            if (clipped && quadColor[k] != 0) {
                if (dy < clip.iy0() || dy > clip.iy1()) return false;
                lo = Math.max(lo, clip.ix0()); hi = Math.min(hi, clip.ix1());
            }
            if (hi < lo) return false;
            int s = Math.max(x0, (int) Math.ceil(lo - 0.5)), e = Math.min(x1, (int) Math.floor(hi - 0.5) + 1);
            if (e <= s) return false;
            a[ns] = s; b[ns] = e;
            return true;
        }
    }

    static void paintPixels(int[] px, int w, int y, double dy, int xa, int xb, Matrix2D inv, Clip clip, boolean clipped,
                                    float opacity, Shader shader) {
        for (int x = xa; x < xb; x++) {
            double dx = x + 0.5;
            int c = shader.shade((float) inv.applyX(dx, dy), (float) inv.applyY(dx, dy));
            if (c == 0) continue;
            float k = opacity;
            if (clipped) {
                k *= clip.coverage(dx, dy);
                if (k <= 0f) continue;
            }
            if (k < 1f) c = SoftShapes.scalePremul(c, k);
            int i = y * w + x;
            px[i] = SoftShapes.over(c, px[i]);
        }
    }

    /**
     * グラデーションで形を塗る命令。同じ形の勾配の区間が続けて記録されたら 1 つの命令に束ね（{@link #add}）、実行の前に 1 本の表
     * {@link GradientRamp} に畳む（M3g-4 ③）。画素ごとに位置を 1 度だけ求めて表を引く。
     */
    static final class GradientOp extends Op {
        Matrix2D inv;
        Clip clip;
        boolean clipped, axis;
        float opacity, sx0, sy0, sx1, sy1, scale, fIx0, fIx1, fIy0, fIy1;
        /** 束ねた区間（同じ形。{@link GradientRamp#sameShape}）と、座標に足すずれ（描く項目の基準のずれ。M3b-4.30f）。 */
        ShaderGradient[] segs = new ShaderGradient[4];
        int segCount;
        float gdx, gdy;
        float[] rx, ry, lxs, lys;
        int spLo, spHi;
        int[] colFinal;
        float[] colU;
        boolean hasCol;
        /** 斜めの姿勢で描く範囲（{@link PaintOp#bounded} と同じ。M3e-2）。外接矩形のうち四角形に触れない画素は評価しない。 */
        boolean bounded;
        final double[] bound = new double[8];
        final GradientRamp ramp = new GradientRamp();

        /** 区間 {@code g} を束ねる（記録の時）。 */
        void add(ShaderGradient g) {
            if (segCount == segs.length) segs = java.util.Arrays.copyOf(segs, segCount * 2);
            segs[segCount++] = g;
        }

        /**
         * 区間 {@code g}（ずれ {@code (dx, dy)}）を、この命令に束ねてよいか: 同じ勾配の続きの区間（最後の区間の終わりから始まり、手前を閉じる。
         * 別の背景の層の勾配は形が同じでも束ねない。層ごとに縁の被覆率を掛けて重ねるので）で、形・範囲・姿勢・角・クリップ・不透明度が同じ。
         */
        boolean accepts(ShaderGradient g, float dx, float dy, int[] r, Matrix2D inv, float x0, float y0, float x1, float y1,
                        float[] rx, float[] ry, Clip clip, float opacity) {
            return segCount > 0 && GradientRamp.continues(segs[segCount - 1], g) && GradientRamp.sameShape(segs[0], gdx, gdy, g, dx, dy)
                    && this.x0 == r[0] && this.y0 == r[1]
                    && this.x1 == r[2] && this.y1 == r[3] && sx0 == x0 && sy0 == y0 && sx1 == x1 && sy1 == y1 && this.opacity == opacity
                    && inv.equals(this.inv) && java.util.Arrays.equals(this.rx, rx) && java.util.Arrays.equals(this.ry, ry)
                    && java.util.Objects.equals(this.clip, clip);
        }

        /** 表を作り、列の中で色が一定なら列ごとの位置と色を先に求める（実行の前に呼び出しスレッドで 1 度）。 */
        @Override
        void seal() {
            ramp.build(segs, segCount, gdx, gdy);
            hasCol = false;
            if (axis && spHi > spLo && ramp.constantAlongColumns()) {
                if (colFinal == null || colFinal.length < spHi - spLo) {
                    colFinal = new int[spHi - spLo];
                    colU = new float[spHi - spLo];
                }
                hasCol = true;
                for (int x = spLo; x < spHi; x++) {
                    float u = ramp.position(lxs[x - x0], lys[0]);
                    colU[x - spLo] = u;
                    colFinal[x - spLo] = spanColor(ramp.colorAt(u), opacity);
                }
            }
        }

        @Override
        void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
            GradientRamp shader = ramp; // 作った後は読むだけ（タイルのスレッドで分け合う）
            boolean rowConst = axis && shader.constantAlongRows();
            int a = Math.max(ax0, Math.min(ax1, spLo)), b = Math.max(ax0, Math.min(ax1, spHi)); // 内側の列の範囲をタイルに収める
            for (int y = ay0; y < ay1; y++) {
                double dy = y + 0.5;
                if (axis && spHi > spLo) {
                    float lyRow = lys[y - y0];
                    if (lyRow >= fIy0 && lyRow <= fIy1 && (!clipped || (dy >= clip.iy0() && dy <= clip.iy1()))) {
                        int base = y * w;
                        paintGradientPixels(px, w, y, dy, ax0, a, inv, clip, clipped, opacity, shader, sx0, sy0, sx1, sy1, rx, ry, scale, fIx0, fIx1, fIy0, fIy1);
                        if (hasCol) {
                            for (int x = a; x < b; x++) {
                                float u = colU[x - spLo];
                                if (shader.layered(u)) px[base + x] = shader.paint(u, px[base + x], 1f, opacity);
                                else {
                                    int c = colFinal[x - spLo];
                                    if (c != 0) px[base + x] = SoftShapes.over(c, px[base + x]);
                                }
                            }
                        } else if (rowConst) {
                            if (b > a) {
                                float u = shader.position(lxs[a - x0], lyRow);
                                if (shader.layered(u)) {
                                    for (int x = a; x < b; x++) px[base + x] = shader.paint(u, px[base + x], 1f, opacity);
                                } else {
                                    int c = spanColor(shader.colorAt(u), opacity);
                                    if (c != 0) {
                                        if ((c >>> 24) == 255) java.util.Arrays.fill(px, base + a, base + b, c);
                                        else for (int x = a; x < b; x++) px[base + x] = SoftShapes.over(c, px[base + x]);
                                    }
                                }
                            }
                        } else {
                            for (int x = a; x < b; x++) px[base + x] = shader.paint(shader.position(lxs[x - x0], lyRow), px[base + x], 1f, opacity);
                        }
                        paintGradientPixels(px, w, y, dy, b, ax1, inv, clip, clipped, opacity, shader, sx0, sy0, sx1, sy1, rx, ry, scale, fIx0, fIx1, fIy0, fIy1);
                        continue;
                    }
                }
                int xa = ax0, xb = ax1;
                if (bounded) {
                    if (!touchSpan(bound, y, ax0, ax1, s.span)) continue;
                    xa = s.span[0]; xb = s.span[1];
                }
                paintGradientPixels(px, w, y, dy, xa, xb, inv, clip, clipped, opacity, shader, sx0, sy0, sx1, sy1, rx, ry, scale, fIx0, fIx1, fIy0, fIy1);
            }
        }
    }

    /** 被覆率 1・クリップ 1 の画素の最終の色（事前乗算の {@code premul} に不透明度を掛けたもの）。0 は塗らない。画素ごとの経路と同じ式。 */
    static int spanColor(int premul, float opacity) {
        if (premul == 0) return 0;
        return opacity < 1f ? SoftShapes.scalePremul(premul, opacity) : premul;
    }

    static void paintGradientPixels(int[] px, int w, int y, double dy, int xa, int xb, Matrix2D inv, Clip clip, boolean clipped,
                                            float opacity, GradientRamp shader,
                                            float x0, float y0, float x1, float y1, float[] rx, float[] ry, float scale,
                                            float ix0, float ix1, float iy0, float iy1) {
        for (int x = xa; x < xb; x++) {
            double dx = x + 0.5;
            float lx = (float) inv.applyX(dx, dy), ly = (float) inv.applyY(dx, dy);
            float cov = lx >= ix0 && lx <= ix1 && ly >= iy0 && ly <= iy1 ? 1f
                    : SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, rx, ry), scale);
            if (cov <= 0f) continue;
            float k = opacity;
            if (clipped) {
                k *= clip.coverage(dx, dy);
                if (k <= 0f) continue;
            }
            int i = y * w + x;
            px[i] = shader.paint(shader.position(lx, ly), px[i], cov, k);
        }
    }

    /** 字形を画素の格子に貼る命令。 */
    static final class GlyphOp extends Op {
        GlyphBitmap g;
        int bx, by;
        int[] lut;
        Clip clip;
        boolean clipped;
        float opacity;

        @Override
        void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
            for (int y = ay0; y < ay1; y++) {
                double dy = y + 0.5;
                int row = y - by, base = y * w;
                for (int x = ax0; x < ax1; x++) {
                    int cov = g.coverageAt(x - bx, row);
                    if (cov == 0) continue;
                    int c = lut[cov];
                    if (c == 0) continue;
                    float k = opacity;
                    if (clipped) {
                        k *= clip.coverage(x + 0.5, dy);
                        if (k <= 0f) continue;
                    }
                    if (k < 1f) c = SoftShapes.scalePremul(c, k);
                    px[base + x] = SoftShapes.over(c, px[base + x]);
                }
            }
        }
    }

}
