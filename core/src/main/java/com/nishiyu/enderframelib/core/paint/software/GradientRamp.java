package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.Arrays;

/**
 * 同じ形（種類・形の値・基準のずれ・繰り返し）の勾配の区間の連なり（多段の勾配。{@link ShaderGradient} の 1 区間が 2 色）を、位置 {@code u}
 * から事前乗算の色を引く 1 本の表に畳んだもの（M3g-4 ③。計画書 §1.20 決定 CO）。以前は区間ごとに命令を作り、6 色の円錐の勾配は画素ごとに
 * {@code atan2} を 5 回解いていた。今は 1 画素に {@code u} を 1 度だけ求め（円錐は 7 次の {@code float} の {@link #atan2}）、表を引く。
 *
 * <p><b>表</b>: 区間ごとに {@code t}（0〜1）を {@link #SEG} の升に分けた色（事前乗算）を持ち、升の中は線形に補う（区間の中の事前乗算の色は
 * {@code t} に線形なので、補っても丸めの差 1 以内）。格子を区間の {@code t} に置くので、ある位置の色はその位置を塗る区間だけで決まり、同じ色の
 * 並びを違う停止点の書き方で書いた勾配は同じ画素になる（以前は連なり全体の範囲を升に分け、最後の区間の有無で升の境目がずれて 1 違った。
 * WPT の {@code gradient-move-stops}）。どの区間が塗るかは、連なりが覆う {@code u} の範囲を {@link #CELLS} の升に分けた索引で引く。区間の端・
 * 捨てる幅・2 つの区間が重なる所・補間のヒントのある区間が掛かる升は「正確」の印を持ち、画素ごとに塗る区間を数え、1 つ（ヒントの曲線の上で
 * ない）ならその区間の表、2 つ以上なら区間の式を順に解いて、区間ごとに被覆率と不透明度を掛けて重ねる（{@link #paint}。以前の区間ごとの命令と
 * GPU の区間ごとの描画と同じ式で、2 つの区間が重なる幅〈{@code t} の ±0.001〉の縁の画素も同じ色。{@code atan2} は解き直さない）。範囲の外は
 * 全ての区間が端の色に切り詰めるか捨てるので一定の色。</p>
 *
 * <p>命令の置き場（{@link PixelOps.GradientOp}）が 1 つ持ち、記録の後・実行の前に呼び出しスレッドで 1 度作る（{@link #build}）。作った後は
 * 読むだけなので、タイルを並列に描くスレッドで分け合う。表の配列は使い回す。命令ごと・フレームごとに作るので、作る費用を小さく保つ:
 * 不透明の 2 色の区間の表は整数の固定小数で足し（{@link #fillTable}）、索引は区間の状態が変わる升を二分探索で求めて、変わらない範囲を
 * 1 度だけ解いて埋める（{@link #index}）。どちらも升ごとに解いた値とビットで一致する。</p>
 */
final class GradientRamp {
    /** どの区間が塗るかを引く升の数。 */
    static final int CELLS = 512;
    /** 区間ごとの色の表の升の数（{@code t} の 0〜1。2 の冪で、{@link #fillTable} の固定小数の桁）。 */
    private static final int SEG_BITS = 9;
    static final int SEG = 1 << SEG_BITS;
    /** 区間の端で捨てる幅（シェーダーと同じ {@code t < −0.001}・{@code t > 1.001}）。 */
    private static final float EDGE = 0.001f;

    private int kind;
    private float a0, a1, a2, b0, period, origin;
    private ShaderGradient[] segs = new ShaderGradient[4];
    private int n;
    private float lo, inv;
    private int constLo, constHi;
    /** 範囲の外（手前・先）で 2 つ以上の区間が塗るか（区間ごとに重ねる）。 */
    private boolean multiLo, multiHi;
    /** 升 {@code i} を塗るただ 1 つの区間（無ければ −1）。{@code exact[i]} なら画素ごとに塗る区間を数える。 */
    private final int[] only = new int[CELLS];
    private final boolean[] exact = new boolean[CELLS];
    /** 区間 {@code k} の {@code t = j / SEG} の色（事前乗算）を {@code k * (SEG + 1) + j} に持つ。 */
    private int[] table = new int[4 * (SEG + 1)];
    /** 索引を作るときの、区間の状態が変わる升の番号の作業場（{@link #index}）。 */
    private int[] events = new int[4 * 4 + 2];

    /** 区間 {@code g}（座標を {@code (dx, dy)} ずらして読む）が、作った表と同じ形か（同じなら {@link #build} の連なりに足してよい）。 */
    static boolean sameShape(ShaderGradient a, float adx, float ady, ShaderGradient b, float bdx, float bdy) {
        if (a.kind() != b.kind() || a.repeatPeriod() != b.repeatPeriod() || a.repeatOrigin() != b.repeatOrigin()) return false;
        if (a.kind() == ShaderGradient.RADIAL && a.gradB()[0] != b.gradB()[0]) return false;
        for (int i = 0; i < 3; i++) if (a.shiftedA(i, adx, ady) != b.shiftedA(i, bdx, bdy)) return false;
        return true;
    }

    /**
     * {@code next} が同じ勾配の {@code prev} の次の区間か: {@code prev} が先を閉じ、{@code next} が手前を閉じ、{@code next} の始まりが {@code prev} の
     * 終わり（{@code Gradients#shaderGradients} が続けて出す区間）。
     */
    static boolean continues(ShaderGradient prev, ShaderGradient next) {
        if ((prev.bounds() & ShaderGradient.UPPER_CLOSED) == 0 || (next.bounds() & ShaderGradient.LOWER_CLOSED) == 0) return false;
        float[] p = prev.gradB(), n = next.gradB();
        float end = p[1] + 1f / p[2];
        return Math.abs(n[1] - end) <= 1e-4f * Math.max(1f, Math.abs(end));
    }

    /** 区間 {@code segs[0..n)}（どれも同じ形。座標を {@code (dx, dy)} ずらして読む）の表を作る。 */
    void build(ShaderGradient[] segments, int count, float dx, float dy) {
        if (segs.length < count) segs = new ShaderGradient[Math.max(count, segs.length * 2)];
        System.arraycopy(segments, 0, segs, 0, count);
        for (int i = count; i < n; i++) segs[i] = null;
        n = count;
        if (table.length < n * (SEG + 1)) table = new int[Math.max(n * (SEG + 1), table.length * 2)];
        for (int k = 0; k < n; k++) fillTable(segs[k], table, k * (SEG + 1));
        ShaderGradient g = segs[0];
        kind = g.kind();
        a0 = g.shiftedA(0, dx, dy);
        a1 = g.shiftedA(1, dx, dy);
        a2 = g.shiftedA(2, dx, dy);
        b0 = g.gradB()[0];
        period = g.repeatPeriod();
        origin = g.repeatOrigin();
        float uLo = Float.MAX_VALUE, uHi = -Float.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            float[] b = segs[k].gradB();
            uLo = Math.min(uLo, b[1]);
            uHi = Math.max(uHi, b[1] + 1f / b[2]);
        }
        // 範囲の外は、どの区間も捨てる幅を越えて端の色に切り詰めるか捨てる（一定の色）
        float pad = Math.max(1e-6f, 0.004f * (uHi - uLo));
        lo = uLo - pad;
        float hi = uHi + pad;
        inv = CELLS / (hi - lo);
        constLo = exactColor(lo - pad);
        constHi = exactColor(hi + pad);
        multiLo = painters(lo - pad) > 1;
        multiHi = painters(hi + pad) > 1;
        if (events.length < 4 * n + 2) events = new int[4 * n + 2];
        index(segs, n, lo, (hi - lo) / CELLS, only, exact, events);
    }

    /**
     * 区間 {@code s} の表（{@code t = j / SEG} の色。{@code SEG + 1} 色）を {@code table[at..]} に書く。不透明の 2 色でヒントの無い区間は、
     * {@link #colorAtT} の {@code float} の式が途中で丸めない（{@code t = j / 512} と成分の差の積・和は 18 ビットに収まり、アルファは 1 で
     * 割る）ので、{@code round(v0 + (v1 − v0) j / 512) = (v0·512 + (v1 − v0)·j + 256) >> 9} を固定小数で 1 色ずつ足して求める（ビットで一致）。
     */
    static void fillTable(ShaderGradient s, int[] table, int at) {
        int c0 = s.color0(), c1 = s.color1();
        if ((c0 >>> 24) != 255 || (c1 >>> 24) != 255 || s.gradB()[3] != 1f) {
            for (int j = 0; j <= SEG; j++) table[at + j] = colorAtT(s, j == SEG ? 1f : j / (float) SEG);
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
     * 索引（升 {@code i} の {@code u} の範囲 {@code [lo + i·step, lo + (i+1)·step]} を塗るただ 1 つの区間 {@code only[i]}、または画素ごとに
     * 数える印 {@code exact[i]}）を作る。区間 {@code k} の状態 {@code S_k(i) = state(segs[k], lo + i·step)} は {@code i} について単調に
     * 増える（{@code u} が {@code i} に単調・{@code t} が {@code u} に単調〈幅の逆数は 0 以上〉・状態は {@code t} に単調）ので、状態が変わる
     * 番号を区間ごとに二分探索で求め、全ての区間の状態が変わらない番号の範囲の升は 1 度だけ解いて埋める（境目を跨ぐ升は升ごとに解く。
     * 升ごとに解いた {@link #indexCell} とビットで一致する）。幅の逆数が負の区間があれば（単調でない）升ごとに解く。
     */
    static void index(ShaderGradient[] segs, int n, float lo, float step, int[] only, boolean[] exact, int[] events) {
        int m = 0;
        events[m++] = 0;
        for (int k = 0; k < n; k++) {
            if (segs[k].gradB()[2] < 0f) {
                for (int i = 0; i < CELLS; i++) indexCell(segs, n, lo, step, i, only, exact);
                return;
            }
            for (int st = CLAMP_LO; st <= DROP_HI; st++) {
                int e = firstAtLeast(segs[k], st, lo, step);
                if (e > 0 && e <= CELLS) events[m++] = e;
            }
        }
        events[m++] = CELLS + 1;
        Arrays.sort(events, 0, m);
        for (int a = 0; a + 1 < m; a++) {
            int p = events[a], q = events[a + 1];
            if (p == q) continue;
            // 状態は番号 [p, q) で一定: 升 p〜q−2 は両端がこの範囲（同じ値）、升 q−1 は先の端が次の範囲へ跨ぐ
            if (p < q - 1) {
                indexCell(segs, n, lo, step, p, only, exact);
                Arrays.fill(only, p + 1, q - 1, only[p]);
                Arrays.fill(exact, p + 1, q - 1, exact[p]);
            }
            if (q - 1 < CELLS) indexCell(segs, n, lo, step, q - 1, only, exact);
        }
    }

    /** 区間 {@code s} の状態が {@code st} 以上になる最初の番号 {@code i}（0〜{@link #CELLS}。ならなければ {@code CELLS + 1}）。 */
    private static int firstAtLeast(ShaderGradient s, int st, float lo, float step) {
        int a = 0, b = CELLS + 1;
        while (a < b) {
            int mid = (a + b) >>> 1;
            if (state(s, lo + mid * step) >= st) b = mid;
            else a = mid + 1;
        }
        return a;
    }

    /** 升 {@code i} の索引を解く（{@link #index}）。 */
    static void indexCell(ShaderGradient[] segs, int n, float lo, float step, int i, int[] only, boolean[] exact) {
        float ua = lo + i * step, ub = lo + (i + 1) * step;
        int one = -1;
        boolean ok = true;
        for (int k = 0; k < n && ok; k++) {
            int sa = state(segs[k], ua), sb = state(segs[k], ub);
            if (sa != sb || (sa == LINEAR && segs[k].gradB()[3] != 1f)) ok = false; // 状態が変わる・ヒントで曲がる
            else if (sa != DROP_LO && sa != DROP_HI) {
                if (one >= 0) ok = false; // 2 つの区間が重なる（重ねる順の式）
                one = k;
            }
        }
        exact[i] = !ok;
        only[i] = ok ? one : -1;
    }

    private static final int DROP_LO = 0, CLAMP_LO = 1, LINEAR = 2, CLAMP_HI = 3, DROP_HI = 4;

    /** 位置 {@code u} での区間 {@code s} の状態（{@code t} について単調に並ぶ）。 */
    private static int state(ShaderGradient s, float u) {
        float[] b = s.gradB();
        float t = (u - b[1]) * b[2];
        int bounds = s.bounds();
        if (t < 0f) return (bounds & ShaderGradient.LOWER_CLOSED) != 0 && t < -EDGE ? DROP_LO : CLAMP_LO;
        if (t > 1f) return (bounds & ShaderGradient.UPPER_CLOSED) != 0 && t > 1f + EDGE ? DROP_HI : CLAMP_HI;
        return LINEAR;
    }

    /** 局所の座標 {@code (x, y)} の位置 {@code u}（繰り返しを畳んだもの）。 */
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

    /** 線形で、色が x に依らない（列の中で一定）。 */
    boolean constantAlongColumns() { return kind == ShaderGradient.LINEAR && a1 == 0f; }

    /** 線形で、色が y に依らない（行の中で一定）。 */
    boolean constantAlongRows() { return kind == ShaderGradient.LINEAR && a0 == 0f; }

    /** 局所の座標 {@code (x, y)} の色（事前乗算。どの区間も塗らなければ 0）。区間ごとに重ねる位置では区間を重ねた色。 */
    int color(float x, float y) {
        return colorAt(position(x, y));
    }

    /** 位置 {@code u} が、区間ごとに重ねる所（正確の升・範囲の外で 2 つ以上の区間が塗る）か。 */
    boolean layered(float u) {
        float f = (u - lo) * inv;
        if (!(f >= 0f)) return f < 0f ? multiLo : true; // NaN は区間の式へ
        if (f >= CELLS) return multiHi;
        return exact[(int) f] && sole(u) < 0;
    }

    /** 位置 {@code u} の色（事前乗算。どの区間も塗らなければ 0）。 */
    int colorAt(float u) {
        float f = (u - lo) * inv;
        if (!(f >= 0f)) return f < 0f ? constLo : exactColor(u);
        if (f >= CELLS) return constHi;
        int i = (int) f;
        int k = exact[i] ? sole(u) : only[i];
        if (k < 0) return exact[i] ? exactColor(u) : 0;
        return fromTable(k, u);
    }

    /** 位置 {@code u} を塗る区間がただ 1 つで、ヒントの曲線の上でなければその番号（無い・2 つ以上・曲線の上なら −1。区間の式を解く）。 */
    private int sole(float u) {
        int k = -1, st = DROP_LO;
        for (int s = 0; s < n; s++) {
            int ss = state(segs[s], u);
            if (ss == DROP_LO || ss == DROP_HI) continue;
            if (k >= 0) return -1;
            k = s;
            st = ss;
        }
        return k >= 0 && st == LINEAR && segs[k].gradB()[3] != 1f ? -1 : k;
    }

    /** 区間 {@code k} の表から引いた位置 {@code u} の色（{@code t} は 0〜1 に切り詰める。端の色は区間の式と同じ値）。 */
    private int fromTable(int k, float u) {
        float[] b = segs[k].gradB();
        float t = Math.clamp((u - b[1]) * b[2], 0f, 1f) * SEG;
        int j = (int) t, base = k * (SEG + 1);
        if (j >= SEG) return table[base + SEG];
        int c0 = table[base + j], c1 = table[base + j + 1];
        if (c0 == c1) return c0;
        return SoftShapes.mix256(c0, c1, (int) ((t - j) * 256f));
    }

    /**
     * 位置 {@code u} の色に被覆率 {@code cov} と強さ {@code k}（不透明度 × クリップの被覆率）を掛けて {@code dst} に重ねた画素。区間ごとに重ねる
     * 所（{@link #layered}）は区間ごとに掛けて重ねる（以前の区間ごとの命令と同じ式）。
     */
    int paint(float u, int dst, float cov, float k) {
        if (!layered(u)) return over(colorAt(u), dst, cov, k);
        for (int s = 0; s < n; s++) dst = over(segmentColor(segs[s], u), dst, cov, k);
        return dst;
    }

    private static int over(int c, int dst, float cov, float k) {
        if (c == 0) return dst;
        c = SoftShapes.scalePremul(c, cov);
        if (c == 0) return dst;
        if (k < 1f) c = SoftShapes.scalePremul(c, k);
        return SoftShapes.over(c, dst);
    }

    /** 位置 {@code u} で塗る区間の数。 */
    private int painters(float u) {
        int m = 0;
        for (int s = 0; s < n; s++) if (segmentColor(segs[s], u) != 0) m++;
        return m;
    }

    /** 区間を順に重ねた位置 {@code u} の色（以前の区間ごとの命令を順に描いたのと同じ式。事前乗算）。 */
    private int exactColor(float u) {
        int out = 0;
        for (int k = 0; k < n; k++) {
            int c = segmentColor(segs[k], u);
            if (c != 0) out = SoftShapes.over(c, out);
        }
        return out;
    }

    /**
     * 区間 {@code s} の位置 {@code u} の色（事前乗算。捨てるなら 0）。シェーダーと同じ順（{@code t} を求める・捨てる・切り詰める・ヒント・
     * 事前乗算で補間してアルファで割る）で解き、ストレートの色を事前乗算に戻す（以前の画素ごとの経路と同じ丸め）。
     */
    private static int segmentColor(ShaderGradient s, float u) {
        float[] b = s.gradB();
        float t = (u - b[1]) * b[2];
        int bounds = s.bounds();
        if (((bounds & ShaderGradient.LOWER_CLOSED) != 0 && t < -EDGE) || ((bounds & ShaderGradient.UPPER_CLOSED) != 0 && t > 1f + EDGE)) return 0;
        return colorAtT(s, Math.clamp(t, 0f, 1f));
    }

    /** 区間 {@code s} の {@code t}（0〜1 に切り詰めた値）の色（事前乗算。ヒントを掛けて補う）。 */
    static int colorAtT(ShaderGradient s, float t) {
        float[] b = s.gradB();
        if (b[3] != 1f) t = (float) Math.pow(t, b[3]);
        int c1 = s.color0(), c2 = s.color1();
        float alpha1 = (c1 >>> 24) / 255f, alpha2 = (c2 >>> 24) / 255f;
        float a = alpha1 + (alpha2 - alpha1) * t;
        if (a <= 0f) return 0;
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
    private static final float HALF_PI = (float) (Math.PI / 2), PI = (float) Math.PI;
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
        float r = z * (C1 + z2 * (C3 + z2 * (C5 + z2 * C7)));
        if (ay > ax) r = HALF_PI - r;
        if (x < 0f) r = PI - r;
        return Math.copySign(r, y); // −0 の y も標準と同じ（−π）
    }
}
