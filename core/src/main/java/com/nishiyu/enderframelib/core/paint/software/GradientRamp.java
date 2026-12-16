package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.Arrays;

/**
 * 多段の勾配（{@link ShaderGradient}。1 つの命令。M9-3B ②）を、位置 {@code u} から事前乗算の色を引く表にしたもの（M3g-4 ③。計画書 §1.20
 * 決定 CO）。1 画素に {@code u} を 1 度だけ求め（円錐は 7 次の {@code float} の {@link #atan2}）、表を引く。
 *
 * <p><b>表</b>: 区間（停止点 {@code k}〜{@code k+1}）ごとに {@code t}（0〜1）を {@link #SEG} の升に分けた色（事前乗算）を持ち、升の中は線形に補う
 * （区間の中の事前乗算の色は {@code t} に線形なので、補っても丸めの差 1 以内）。格子を区間の {@code t} に置くので、ある位置の色はその位置を塗る
 * 区間だけで決まり、同じ色の並びを違う停止点の書き方で書いた勾配は同じ画素になる（WPT の {@code gradient-move-stops}）。どの区間が塗るかは、
 * 停止点が覆う {@code u} の範囲を {@link #CELLS} の升に分けた索引で引く。停止点が掛かる升（と、その両隣の端の近く）と補間のヒントのある区間の
 * 升は「正確」で、画素ごとに区間を二分探索で求めて区間の式を解く（{@link #exactColor}。シェーダーと同じ {@link ShaderGradient#segmentAt}・
 * {@link ShaderGradient#t}）。範囲の外は端の色。表は索引が指す区間の分だけ作る（細かく刻んだ区間は正確の升だけで表を使わない）。</p>
 *
 * <p>以前は区間（2 色）ごとの命令を束ね直し、区間の重なる縁の幅を区間ごとに重ねて塗っていた（シェーダーの区間ごとの描画と同じ式に合わせる
 * ため）。命令が 1 つになり、重なる幅も無くなった。</p>
 *
 * <p>命令の置き場（{@link PixelOps.GradientOp}）が 1 つ持ち、記録の後・実行の前に呼び出しスレッドで 1 度作る（{@link #build}）。作った後は
 * 読むだけなので、タイルを並列に描くスレッドで分け合う。表の配列は使い回す。不透明の 2 色の区間の表は整数の固定小数で足す（{@link #fillTable}。
 * {@link #colorAtT} とビットで一致する）。</p>
 */
final class GradientRamp {
    /** どの区間が塗るかを引く升の数。 */
    static final int CELLS = 512;
    /** 区間ごとの色の表の升の数（{@code t} の 0〜1。2 の冪で、{@link #fillTable} の固定小数の桁）。 */
    private static final int SEG_BITS = 9;
    static final int SEG = 1 << SEG_BITS;
    /** 升の端の余白（升の幅に対する割合）。{@code u} から升の番号を求める丸めで隣の升に入る画素が、停止点の向こうの区間の表を引かない。 */
    private static final float MARGIN = 0.01f;

    private ShaderGradient g;
    private int kind;
    private float a0, a1, a2, b0, period, origin;
    /** 敷き詰め（座標を最初のタイルへ畳む。{@link ShaderGradient.Tiling}）。ずれを足した座標系の値。 */
    private ShaderGradient.Tiling tiling = ShaderGradient.Tiling.NONE;
    /** 局所の 1 単位が何画素か（継ぎ目を混ぜる幅。{@link #colorAtPoint}）。 */
    private float scale = 1f;
    private float lo, inv;
    private int constLo, constHi;
    /** 升 {@code i} を塗るただ 1 つの区間（表を引く）。−1 は正確の升（画素ごとに区間の式を解く）。 */
    private final int[] only = new int[CELLS];
    /** 区間 {@code k} の表の始まり（{@code table} の番号）。−1 は表を作っていない。 */
    private int[] tableAt = new int[4];
    /** 区間の表（{@code t = j / SEG} の色。事前乗算）を {@code tableAt[k] + j} に持つ。 */
    private int[] table = new int[4 * (SEG + 1)];

    /** 勾配 {@code gradient}（座標を {@code (dx, dy)} ずらして読む）の表を作る（局所の 1 単位を 1 画素とする）。 */
    void build(ShaderGradient gradient, float dx, float dy) {
        build(gradient, dx, dy, 1f);
    }

    /** 勾配の表を作る。{@code pixelsPerUnit} は局所の 1 単位が何画素か（敷き詰めの継ぎ目を半画素の幅で混ぜる）。 */
    void build(ShaderGradient gradient, float dx, float dy, float pixelsPerUnit) {
        g = gradient;
        scale = pixelsPerUnit > 0f ? pixelsPerUnit : 1f;
        kind = g.kind();
        a0 = g.shifted(0, dx, dy);
        a1 = g.shifted(1, dx, dy);
        a2 = g.shifted(2, dx, dy);
        b0 = g.g3();
        period = g.repeatPeriod();
        origin = g.repeatOrigin();
        ShaderGradient.Tiling t = g.tiling();
        tiling = t.tiles() ? new ShaderGradient.Tiling(t.x() + dx, t.y() + dy, t.stepX(), t.stepY(), t.w(), t.h()) : ShaderGradient.Tiling.NONE;
        float[] pos = g.positions();
        int n = pos.length;
        float uLo = pos[0], uHi = pos[n - 1];
        float pad = Math.max(1e-6f, 0.004f * (uHi - uLo));
        lo = uLo - pad;
        float hi = uHi + pad, step = (hi - lo) / CELLS;
        inv = CELLS / (hi - lo);
        constLo = exactColor(lo - pad);
        constHi = exactColor(hi + pad);
        if (tableAt.length < n - 1) tableAt = new int[Math.max(n - 1, tableAt.length * 2)];
        Arrays.fill(tableAt, 0, n - 1, -1);
        int used = 0;
        float[] hints = g.hints();
        for (int i = 0; i < CELLS; i++) {
            float ua = lo + (i - MARGIN) * step, ub = lo + (i + 1 + MARGIN) * step;
            int k = g.segmentAt(ua);
            if (k != g.segmentAt(ub) || hints[k] != 1f || !(pos[k + 1] > pos[k])) {
                only[i] = -1; // 停止点が掛かる・ヒントで曲がる・幅 0（区間の式を解く）
                continue;
            }
            only[i] = k;
            if (tableAt[k] < 0) {
                if (table.length < (used + 1) * (SEG + 1)) table = Arrays.copyOf(table, Math.max((used + 1) * (SEG + 1), table.length * 2));
                tableAt[k] = used * (SEG + 1);
                fillTable(g.colors()[k], g.colors()[k + 1], table, tableAt[k]);
                used++;
            }
        }
    }

    /**
     * 色 {@code c0}〜{@code c1} の区間（ヒント無し）の表（{@code t = j / SEG} の色。{@code SEG + 1} 色）を {@code table[at..]} に書く。不透明の
     * 2 色は、{@link #colorAtT} の {@code float} の式が途中で丸めない（{@code t = j / 512} と成分の差の積・和は 18 ビットに収まり、アルファは 1 で
     * 割る）ので、{@code round(v0 + (v1 − v0) j / 512) = (v0·512 + (v1 − v0)·j + 256) >> 9} を固定小数で 1 色ずつ足して求める（ビットで一致）。
     */
    static void fillTable(int c0, int c1, int[] table, int at) {
        if ((c0 >>> 24) != 255 || (c1 >>> 24) != 255) {
            for (int j = 0; j <= SEG; j++) table[at + j] = colorAtT(c0, c1, j == SEG ? 1f : j / (float) SEG);
            return;
        }
        int r0 = (c0 >> 16) & 0xFF, g0 = (c0 >> 8) & 0xFF, b0 = c0 & 0xFF;
        int dr = ((c1 >> 16) & 0xFF) - r0, dg = ((c1 >> 8) & 0xFF) - g0, db = (c1 & 0xFF) - b0;
        int r = (r0 << SEG_BITS) + SEG / 2, g = (g0 << SEG_BITS) + SEG / 2, b = (b0 << SEG_BITS) + SEG / 2;
        for (int j = 0; j <= SEG; j++, r += dr, g += dg, b += db) {
            table[at + j] = 0xFF000000 | (r >> SEG_BITS) << 16 | (g >> SEG_BITS) << 8 | (b >> SEG_BITS);
        }
    }

    /**
     * 局所の座標 {@code (x, y)} の色（事前乗算）。敷き詰めなら位置を最初のタイルへ畳み（{@link ShaderGradient.Tiling#fold}）、継ぎ目・隙間の境から
     * 半画素の内の画素は両側の色（隣のタイルの端・始まり、隙間は透明）を被覆率で混ぜる（軸ごとに 2 標本、2 軸で最大 4 標本。シェーダーの op 5 と
     * 同じ式）。1 点で取ると、境の上の画素は CPU と GPU の 1 ulp の差で境の別の側の色になった（以前のタイルごとの項目は縁の被覆率で混ぜていた）。
     */
    int colorAtPoint(float x, float y) {
        ShaderGradient.Tiling t = tiling;
        if (t == ShaderGradient.Tiling.NONE) return colorAt(position(x, y));
        float half = 0.5f / scale;
        // 横の 2 標本: 位置（タイルの左上からの。NaN は透明）と重み
        float xa = x, xb = Float.NaN, wxb = 0f;
        if (t.stepX() > 0f) {
            float d = ShaderGradient.Tiling.fold(x, t.x(), t.stepX()), size = t.w();
            boolean gaps = size < t.stepX();
            xa = d < size ? t.x() + d : Float.NaN;
            if (d < size) {
                if (d < half) { wxb = 0.5f - d * scale; xb = gaps ? Float.NaN : t.x() + size; }
                else if (size - d < half) { wxb = 0.5f - (size - d) * scale; xb = gaps ? Float.NaN : t.x(); }
            } else if (d - size < half) { wxb = 0.5f - (d - size) * scale; xb = t.x() + size; }
            else if (t.stepX() - d < half) { wxb = 0.5f - (t.stepX() - d) * scale; xb = t.x(); }
        }
        float ya = y, yb = Float.NaN, wyb = 0f;
        if (t.stepY() > 0f) {
            float d = ShaderGradient.Tiling.fold(y, t.y(), t.stepY()), size = t.h();
            boolean gaps = size < t.stepY();
            ya = d < size ? t.y() + d : Float.NaN;
            if (d < size) {
                if (d < half) { wyb = 0.5f - d * scale; yb = gaps ? Float.NaN : t.y() + size; }
                else if (size - d < half) { wyb = 0.5f - (size - d) * scale; yb = gaps ? Float.NaN : t.y(); }
            } else if (d - size < half) { wyb = 0.5f - (d - size) * scale; yb = t.y() + size; }
            else if (t.stepY() - d < half) { wyb = 0.5f - (t.stepY() - d) * scale; yb = t.y(); }
        }
        int top = mixed(sample(xa, ya), sample(xb, ya), wxb);
        return wyb <= 0f ? top : mixed(top, mixed(sample(xa, yb), sample(xb, yb), wxb), wyb);
    }

    /** 畳んだ位置の色（どちらかが NaN なら透明）。 */
    private int sample(float x, float y) {
        return Float.isNaN(x) || Float.isNaN(y) ? 0 : colorAt(position(x, y));
    }

    /** 事前乗算の 2 色を {@code 1 − w : w} で混ぜる（{@code w ≤ 0} は {@code a}）。 */
    private static int mixed(int a, int b, float w) {
        if (w <= 0f || a == b) return a;
        return SoftShapes.mix256(a, b, Math.min(256, (int) (w * 256f + 0.5f)));
    }

    /** 局所の座標 {@code (x, y)} の位置 {@code u}（繰り返しを畳んだもの。敷き詰めは {@link #colorAtPoint} が畳む）。 */
    float position(float x, float y) {
        float u;
        if (kind == ShaderGradient.LINEAR) {
            u = x * a0 + y * a1 + a2;
        } else if (kind == ShaderGradient.RADIAL) {
            float dx = (x - a0) * a2, dy = (y - a1) * b0;
            u = (float) Math.sqrt(dx * dx + dy * dy);
        } else {
            float v = atan2(x - a0, -(y - a1)) * INV_TWO_PI - a2;
            u = v - (float) Math.floor(v);
        }
        if (period > 0) {
            float d = u - origin;
            u = origin + (d - period * (float) Math.floor(d / period));
        }
        return u;
    }

    /** 線形で、色が y に依らない（列の中で一定。縦の隙間のある敷き詰めは行で塗る・塗らないが分かれるので除く）。 */
    boolean constantAlongColumns() { return kind == ShaderGradient.LINEAR && a1 == 0f && !tiling.gapsY(); }

    /** 線形で、色が x に依らない（行の中で一定。横の隙間のある敷き詰めは除く）。 */
    boolean constantAlongRows() { return kind == ShaderGradient.LINEAR && a0 == 0f && !tiling.gapsX(); }

    /** 位置 {@code u} の色（事前乗算）。 */
    int colorAt(float u) {
        float f = (u - lo) * inv;
        if (!(f >= 0f)) return f < 0f ? constLo : exactColor(u);
        if (f >= CELLS) return constHi;
        int k = only[(int) f];
        return k >= 0 ? fromTable(k, u) : exactColor(u);
    }

    /** 区間 {@code k} の表から引いた位置 {@code u} の色（{@code t} は 0〜1 に切り詰める。端の色は区間の式と同じ値）。 */
    private int fromTable(int k, float u) {
        float[] pos = g.positions();
        float t = Math.clamp((u - pos[k]) / (pos[k + 1] - pos[k]), 0f, 1f) * SEG;
        int j = (int) t, base = tableAt[k];
        if (j >= SEG) return table[base + SEG];
        int c0 = table[base + j], c1 = table[base + j + 1];
        if (c0 == c1) return c0;
        return SoftShapes.mix256(c0, c1, (int) ((t - j) * 256f));
    }

    /** 位置 {@code u} の色に被覆率 {@code cov} と強さ {@code k}（不透明度 × クリップの被覆率）を掛けて {@code dst} に重ねた画素。 */
    int paint(float u, int dst, float cov, float k) {
        return paintColor(colorAt(u), dst, cov, k);
    }

    /** 色 {@code c}（事前乗算）に被覆率 {@code cov} と強さ {@code k} を掛けて {@code dst} に重ねた画素。 */
    int paintColor(int c, int dst, float cov, float k) {
        if (c == 0) return dst;
        c = SoftShapes.scalePremul(c, cov);
        if (c == 0) return dst;
        if (k < 1f) c = SoftShapes.scalePremul(c, k);
        return SoftShapes.over(c, dst);
    }

    /** 位置 {@code u} の色をシェーダーと同じ式で解いた値（事前乗算。区間を二分探索で求め、ヒントを掛けて補う）。 */
    private int exactColor(float u) {
        int k = g.segmentAt(u);
        int[] c = g.colors();
        return colorAtT(c[k], c[k + 1], g.t(k, u));
    }

    /**
     * 色 {@code c1}〜{@code c2} の {@code t}（0〜1。ヒントを掛けた後）の色（事前乗算）。シェーダーと同じ順（事前乗算で補間してアルファで
     * 割る）で解き、ストレートの色を事前乗算に戻す（以前の画素ごとの経路と同じ丸め）。{@code t} が NaN なら 0。
     */
    static int colorAtT(int c1, int c2, float t) {
        float alpha1 = (c1 >>> 24) / 255f, alpha2 = (c2 >>> 24) / 255f;
        float a = alpha1 + (alpha2 - alpha1) * t;
        if (!(a > 0f)) return 0;
        int straight = Math.round(a * 255) << 24
                | channel(c1, c2, 16, alpha1, alpha2, t, a) << 16
                | channel(c1, c2, 8, alpha1, alpha2, t, a) << 8
                | channel(c1, c2, 0, alpha1, alpha2, t, a);
        return (straight >>> 24) == 0 ? 0 : Pixmap.premultiply(straight);
    }

    private static int channel(int c1, int c2, int shift, float a1, float a2, float t, float a) {
        float v1 = ((c1 >>> shift) & 0xFF) * a1, v2 = ((c2 >>> shift) & 0xFF) * a2;
        return Math.clamp(Math.round((v1 + (v2 - v1) * t) / a), 0, 255);
    }

    private static final float INV_TWO_PI = (float) (1.0 / (2.0 * Math.PI));
    private static final float HALF_PI = (float) (Math.PI / 2), PI = (float) Math.PI, QUARTER_PI = (float) (Math.PI / 4);
    /** {@code atan(z) ≈ z·(C1 + C3·z² + C5·z⁴ + C7·z⁶)}（{@code 0 ≤ z ≤ 1}。最大の誤差 8.2e-5 rad〈周の 1.3e-5〉の 7 次のミニマックス近似）。 */
    private static final float C1 = 0.99921388f, C3 = -0.32117568f, C5 = 0.14626621f, C7 = -0.03898768f;

    /**
     * {@code atan2(y, x)} の 7 次の {@code float} の近似（円錐の勾配の角度。誤差は周の 1.3e-5 で、色の差は 1 未満）。以前の {@code double} の
     * 2 段の範囲の縮小と 13 次の級数は、円錐の勾配の画素の時間の約 3 割だった。原点は標準と同じ。
     */
    static float atan2(float y, float x) {
        float ax = Math.abs(x), ay = Math.abs(y);
        float mx = Math.max(ax, ay);
        if (mx == 0f) return (float) Math.atan2(y, x); // 符号つきゼロの扱いは標準と同じ（中心の画素の色を変えない）
        float z = Math.min(ax, ay) / mx, z2 = z * z;
        // 斜め 45° ちょうど（正方形の中心からの対角線）は近似の誤差〈8e-5 rad〉の無い値にする。円錐の停止点がそこにあると（from 45deg の 25% 刻み
        // など）、線の上の画素が停止点の手前の色になった（以前は区間が重なる幅が隠していた。M9-3B ②）
        float r = ax == ay ? QUARTER_PI : z * (C1 + z2 * (C3 + z2 * (C5 + z2 * C7)));
        if (ay > ax) r = HALF_PI - r;
        if (x < 0f) r = PI - r;
        return Math.copySign(r, y); // −0 の y も標準と同じ（−π）
    }
}
