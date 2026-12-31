package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.text.font.GlyphBitmap;
import java.util.Arrays;

/**
 * 画素を書く命令（形の塗り・字形）の本体と、行ごとの画素塗りの部品。{@code SoftwareRenderBackend} は記録だけを行い、画素の書き込みはここ
 * （グラデーションは {@link GradientOp}、画像は {@link ImageOp}）。
 *
 * <p>形の塗りは、値が変わらない所を 1 度だけ計算する（BX-401）: 上下の縁の行の直線の部分は半分ごとに 1 点（{@link Ring#flat}）、左右の縁だけの行は
 * 帯に 1 行（{@link Ring#band}）。どちらも、画素ごとに計算したのとビットで一致する。</p>
 */
public final class PixelOps {
    /** 4 つの角の半径が全て 0。 */
    public static final float[] ZERO4 = new float[4];

    private PixelOps() {}

    /** 行の中で一定の区間（{@link Ring#flat}）を 1 点で済ませる最小の幅と、中心の上に 1 画素ずつ残す列の数の上限（画素）。 */
    private static final int FLAT_MIN = 6, FLAT_MIDDLE_MAX = 12;

    /** 1 行の区間の数の上限（形の値の区間〔軸平行は行ごと、斜めは局所の矩形を写した四角形〕、行の中で一定の区間 2 つ、描く範囲の外の左右 2 つ）。 */
    static final int MAX_SPANS = Math.max(Ring.MAX_ROW, Ring.MAX_RECTS) + 4;

    /** 描く範囲の四角形と行の帯の比較に足す余裕（device px）。範囲を広げる向きにだけ足す（飛ばす画素を減らす向き）。 */
    private static final double TOUCH_EPS = 1e-4;

    /**
     * 描く範囲（局所の矩形を姿勢で写した凸の四角形 {@code q}。頂点 4 つの x, y）に、画素の正方形 {@code [x, x+1] × [y, y+1]} が触れる
     * 画素の区間を {@code [ax0, ax1)} の中で求め、{@code out[0], out[1]} に書く。無ければ false。軸平行の姿勢では外接矩形
     * （{@code SceneRasterizer#paintRange} の床・天井）と同じ区間になる。斜めの姿勢では、外接矩形の隅（四角形に触れない画素）を除く（BX-270）。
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
    public static void boundQuad(Matrix2D pose, double x0, double y0, double x1, double y1, double[] q) {
        q[0] = pose.applyX(x0, y0); q[1] = pose.applyY(x0, y0);
        q[2] = pose.applyX(x1, y0); q[3] = pose.applyY(x1, y0);
        q[4] = pose.applyX(x1, y1); q[5] = pose.applyY(x1, y1);
        q[6] = pose.applyX(x0, y1); q[7] = pose.applyY(x0, y1);
    }

    /** 形の塗り（シェーダー＋形の値から導く近道の区間）の命令。 */
    public static final class PaintOp extends Op {
        Matrix2D pose, inv;

        public void inv(Matrix2D v) { inv = v; }

        public void pose(Matrix2D v) { pose = v; }
        Clip clip;

        public void clip(Clip v) { clip = v; }
        boolean clipped;

        public void clipped(boolean v) { clipped = v; }
        float opacity;

        public void opacity(float v) { opacity = v; }
        Shader shader;

        public void shader(Shader v) { shader = v; }
        /** 形の値（{@link Ring}）。軸平行の姿勢で近道を使うなら {@link #rowRing}（行ごとの区間は {@link Ring#row}）。 */
        Ring ring;

        public void ring(Ring v) { ring = v; }
        boolean rowRing;

        public void rowRing(boolean v) { rowRing = v; }
        /** 斜めの姿勢の近道の領域（形の値の局所の矩形を画面へ写した四角形。頂点 4 つの x, y）と色（0 は飛ばす）。 */
        int nq;

        public void nq(int v) { nq = v; }
        final double[] quad = new double[8 * MAX_SPANS];
        final int[] quadColor = new int[MAX_SPANS];
        private final float[] rects = new float[4 * Ring.MAX_RECTS];
        private final int[] rectColor = new int[Ring.MAX_RECTS];
        /**
         * 斜めの姿勢で描く範囲（局所の範囲を写した四角形 {@link #bound}）を持つか（BX-270）。外接矩形のうち、画素の正方形が四角形に
         * 触れない画素はシェーダーを呼ばずに飛ばす。軸平行の姿勢が外接矩形で切るのと同じ規則を姿勢によらず使う（近道の切り替えによらない
         * 命令の意味。前は斜めの姿勢だけ外接矩形の隅まで評価し、局所の範囲の外へにじむシェーダー〔拡大した画像の双一次補間〕が描いていた）。
         */
        boolean bounded;

        public boolean bounded() { return bounded; }

        public void bounded(boolean v) { bounded = v; }
        public final double[] bound = new double[8];

        /** 行を区間に分けるか（近道の領域か、描く範囲を持つ）。偽なら全画素を評価する。 */
        boolean spanned() { return bounded || rowRing || nq > 0; }

        @Override
        public void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
            boolean any = spanned();
            int band = 0, bandSpans = 0, bandEdges = 0; // 控えてある行の番号（Ring.band。0 は無し）と、その区間・縁の画素の数
            for (int y = ay0; y < ay1; y++) {
                double dy = y + 0.5;
                if (rowRing && !bounded) {
                    if (clipped) Ring.clipRow(clip, dy, s);
                    boolean inside = !clipped || ax0 + 0.5 >= s.clipLo && ax1 - 0.5 <= s.clipHi;
                    int k = inside ? ring.band((float) inv.applyY(ax0 + 0.5, dy)) : 0;
                    if (k != 0) {
                        if (k != band) {
                            bandSpans = rowSpans(y, dy, ax0, ax1, s);
                            bandEdges = edges(dy, ax0, ax1, bandSpans, s);
                            band = bandEdges < 0 ? 0 : k;
                        }
                        if (band != 0) {
                            replay(y * w, ax0, ax1, bandSpans, bandEdges, s);
                            continue;
                        }
                    } else {
                        band = 0;
                    }
                }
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
                    fill(px, base + a, base + b, c);
                    cur = b;
                }
                if (cur < ax1) paintPixels(px, w, y, dy, cur, ax1, inv, clip, clipped, opacity, shader);
            }
        }

        /** 区間の外の画素（縁）の列と色を {@link Scratch#edgeX}・{@link Scratch#edgeC} に控え、数を返す。収まらなければ −1。 */
        private int edges(double dy, int ax0, int ax1, int ns, Scratch s) {
            int n = 0, cur = ax0;
            for (int i = 0; i <= ns; i++) {
                int a = i < ns ? Math.max(s.a[i], cur) : ax1, b = i < ns ? Math.min(s.b[i], ax1) : ax1;
                if (i < ns && b <= a) continue;
                if (n + a - cur > s.edgeX.length) return -1;
                for (int x = cur; x < a; x++) {
                    int c = shader.shade((float) inv.applyX(x + 0.5, dy), (float) inv.applyY(x + 0.5, dy));
                    if (opacity < 1f) c = SoftShapes.scalePremul(c, opacity);
                    if (c != 0) { s.edgeX[n] = x; s.edgeC[n++] = c; }
                }
                cur = b;
            }
            return n;
        }

        /** 控えた行（区間 {@code ns} と縁の画素 {@code ne}）を、{@code base} から始まる行へ塗る。 */
        private void replay(int base, int ax0, int ax1, int ns, int ne, Scratch s) {
            int cur = ax0;
            for (int i = 0; i < ns; i++) {
                int a = Math.max(s.a[i], cur), b = Math.min(s.b[i], ax1), c = s.c[i];
                if (b <= a) continue;
                cur = b;
                fill(px, base + a, base + b, c);
            }
            for (int i = 0; i < ne; i++) px[base + s.edgeX[i]] = SoftShapes.over(s.edgeC[i], px[base + s.edgeX[i]]);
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
        public void regions(Ring ring, float opacity, boolean axis) {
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
                if (clipped && c != 0) { lo = Math.max(lo, s.clipLo); hi = Math.min(hi, s.clipHi); }
                if (hi < lo) continue;
                int a = Math.max(x0, (int) Math.ceil(lo - 0.5)), b = Math.min(x1, (int) Math.floor(hi - 0.5) + 1);
                if (b <= a) continue;
                s.a[ns] = a; s.b[ns] = b; s.c[ns] = scaled(c, opacity); ns++;
            }
            return flat(dy, x0, x1, s, ns);
        }

        /**
         * 値が行の中で一定の区間（{@link Ring#flat}）を、半分ごとに 1 点だけ評価した色の区間にする。中心の上の数画素は、どちらの半分の角で距離を
         * 測るかが丸めで変わるので、区間にせず 1 画素ずつ評価させる。
         */
        private int flat(double dy, int x0, int x1, Scratch s, int ns) {
            double ly = inv.applyY(x0 + 0.5, dy);
            if (!ring.flat(ly, s.tmp)) return ns;
            double p = pose.applyX(s.tmp[0], 0), q = pose.applyX(s.tmp[1], 0), lo = Math.min(p, q), hi = Math.max(p, q);
            if (clipped) { lo = Math.max(lo, s.clipLo); hi = Math.min(hi, s.clipHi); }
            if (hi < lo) return ns;
            int a = Math.max(x0, (int) Math.ceil(lo - 0.5)), b = Math.min(x1, (int) Math.floor(hi - 0.5) + 1);
            if (b - a < FLAT_MIN) return ns;
            double m0 = pose.applyX(ring.middle(), 0), m1 = pose.applyX(ring.holeMiddle(), 0);
            int c0 = Math.max(a, Math.min(b, (int) Math.floor(Math.min(m0, m1) - 0.5) - 1));
            int c1 = Math.max(a, Math.min(b, (int) Math.ceil(Math.max(m0, m1) - 0.5) + 2));
            if (c1 - c0 > FLAT_MIDDLE_MAX) return ns;
            ns = constant(a, c0, dy, s, ns);
            return constant(c1, b, dy, s, ns);
        }

        private int constant(int a, int b, double dy, Scratch s, int ns) {
            if (b <= a) return ns;
            int c = shader.shade((float) inv.applyX(a + 0.5, dy), (float) inv.applyY(a + 0.5, dy));
            s.a[ns] = a; s.b[ns] = b; s.c[ns] = scaled(c, opacity);
            return ns + 1;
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

    /** 画素の並び {@code [from, to)} に 1 色を重ねる（0 は塗らない）。 */
    static void fill(int[] px, int from, int to, int c) {
        if (c == 0) return;
        if ((c >>> 24) == 255) Arrays.fill(px, from, to, c);
        else for (int i = from; i < to; i++) px[i] = SoftShapes.over(c, px[i]);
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

    /** 被覆率 1・クリップ 1 の画素の最終の色（事前乗算の {@code premul} に不透明度を掛けたもの）。0 は塗らない。画素ごとの経路と同じ式。 */
    static int spanColor(int premul, float opacity) {
        if (premul == 0) return 0;
        return opacity < 1f ? SoftShapes.scalePremul(premul, opacity) : premul;
    }

    /** 字形を画素の格子に貼る命令。 */
    public static final class GlyphOp extends Op {
        GlyphBitmap g;

        public void g(GlyphBitmap v) { g = v; }
        int bx, by;

        public void by(int v) { by = v; }

        public void bx(int v) { bx = v; }
        int[] lut;

        public void lut(int[] v) { lut = v; }
        Clip clip;

        public void clip(Clip v) { clip = v; }
        boolean clipped;

        public void clipped(boolean v) { clipped = v; }
        float opacity;

        public void opacity(float v) { opacity = v; }

        @Override
        public void run(int ax0, int ay0, int ax1, int ay1, Scratch s) {
            for (int y = ay0; y < ay1; y++) {
                double dy = y + 0.5;
                int row = (y - by) * g.width() - bx, base = y * w;
                // 行の全体が切り抜きの内側で不透明なら、表の色を重ねるだけ
                if (opacity >= 1f && (!clipped || dy >= clip.iy0() && dy <= clip.iy1() && ax0 + 0.5 >= clip.ix0() && ax1 - 0.5 <= clip.ix1())) {
                    byte[] cv = g.coverage();
                    int[] l = lut, o = px;
                    for (int x = ax0; x < ax1; x++) {
                        int v = cv[row + x];
                        if (v != 0) o[base + x] = SoftShapes.over(l[v & 0xFF], o[base + x]);
                    }
                    continue;
                }
                for (int x = ax0; x < ax1; x++) {
                    int cov = g.coverage()[row + x] & 0xFF;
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
