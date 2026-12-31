package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.ClipPart;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import java.util.List;

/**
 * 形の値（BX-253）: 外の角丸矩形から内の角丸矩形（穴）を抜いた輪と、輪の塗り（単色、または枠線の辺ごとの色）。シェーダーが描くのと同じ形から
 * 近道の区間を導く: 外の形の被覆率 1 の内側のうち穴の縁が届かない所は塗りの色で埋め、穴の被覆率 1 の内側は飛ばし、残り（外の縁・穴の縁・
 * 辺の継ぎ目）だけをシェーダーで評価する。描き方ごとに領域を手で組まない（計画書 §1.12 決定 BJ ⑦）。
 *
 * <p>呼び出し側の約束: 外の形の被覆率が 1 で穴の被覆率が 0 の画素では、シェーダーは塗りの色（辺ごとの色なら、継ぎ目から {@code e} 以上
 * 離れた画素でその辺の色）を返し、穴の被覆率が 1 の画素では 0 を返す。被覆率は {@link SoftShapes#coverage}（{@code scale} は姿勢の平均の拡縮）。</p>
 *
 * <p>余白 {@code e = 0.5 / scale + 3e-3}（局所の単位）: 縁から {@code e} 以上内側なら被覆率は 1、外側なら 0。円の角と直角は行と円の交点で
 * 厳密に解く。楕円の角の距離は一次近似なので、内側は角の最大の半径だけ縮めた十字の 2 帯で、穴の縁が届く範囲は外接矩形を
 * {@code e × (長い半径 / 短い半径) + e} 広げた矩形で囲う（近似の距離が {@code e} を下回る所は、外接矩形から {@code e ×} 半径の比の内に収まる。
 * {@code CpuRasterPartsTest#ellipticalReachStaysWithinTheRatioBound} が守る）。</p>
 *
 * <p>作った後は変えない（帯を塗る複数のスレッドが同じ値を読む）。行ごとの作業表は {@link Scratch}。</p>
 */
public final class Ring {
    /** 近道の領域は無いが、シェーダーが純粋なので溜めて帯で実行してよい、という印。 */
    public static final Ring PURE = new Ring();
    /** 1 行の区間の数の上限（穴を飛ばす 1 つと、穴の左右の 2 片 × 辺 4 つ）。 */
    static final int MAX_ROW = 11;
    /** 斜めの姿勢の局所の矩形の数の上限（穴の十字 2 つと、外の十字 2 つから穴の範囲を抜いた帯 4 つずつ）。 */
    static final int MAX_RECTS = 10;

    private boolean outer, hole, outerRound, holeRound;
    private float ox0, oy0, ox1, oy1, hx0, hy0, hx1, hy1;
    private float[] orx = PixelOps.ZERO4, ory = PixelOps.ZERO4, hrx = PixelOps.ZERO4, hry = PixelOps.ZERO4;
    /** 縁の余白と、穴の縁が届く範囲（外接矩形を広げる量。円と直角の角だけなら {@code e}）。 */
    private float e, holeReach;
    /** 単色の塗り（事前乗算。0 は塗らない）。{@link #colors} があればそちら。 */
    private int color;
    private float[] widths;
    private int[] colors;

    private Ring() {}

    /** 余白 {@code e}（局所の単位）。 */
    static float margin(float scale) {
        return 0.5f / Math.max(scale, 0.01f) + 3e-3f;
    }

    /** 角丸矩形の単色の塗り。 */
    public static Ring fill(float x0, float y0, float x1, float y1, float[] rx, float[] ry, float scale, int pm) {
        Ring r = new Ring();
        r.e = margin(scale);
        r.outer(x0, y0, x1, y1, rx, ry);
        r.color = pm;
        return r;
    }

    /** 穴だけ（ぼかした外側の影: 穴の被覆率 1 の内側を飛ばす。塗りの色は場所で変わるので埋めない）。 */
    public static Ring hole(float hx0, float hy0, float hx1, float hy1, float[] hrx, float[] hry, float scale) {
        Ring r = new Ring();
        r.e = margin(scale);
        r.hole(hx0, hy0, hx1, hy1, hrx, hry);
        return r;
    }

    /** 外の形から穴を抜いた輪の単色の塗り（ぼかしの無い外側の影）。 */
    public static Ring ring(float x0, float y0, float x1, float y1, float[] rx, float[] ry, float hx0, float hy0, float hx1, float hy1,
                     float[] hrx, float[] hry, float scale, int pm) {
        Ring r = fill(x0, y0, x1, y1, rx, ry, scale, pm);
        r.hole(hx0, hy0, hx1, hy1, hrx, hry);
        return r;
    }

    /**
     * 角丸の枠線: 外の形・内の形（{@code innerEmpty} なら穴なし）・辺の幅（上・右・下・左）と色（事前乗算。null は塗らない: 破線・点線）。
     * 辺の色は「辺からの距離 ÷ 幅」が一番小さい辺で、継ぎ目の両側はシェーダーが混ぜる（{@link SoftShapes#joinPremul}）。
     */
    public static Ring border(float x0, float y0, float x1, float y1, float[] rx, float[] ry, boolean innerEmpty, float hx0, float hy0, float hx1,
                       float hy1, float[] hrx, float[] hry, float[] widths, int[] colors, float scale) {
        Ring r = fill(x0, y0, x1, y1, rx, ry, scale, 0);
        if (!innerEmpty) r.hole(hx0, hy0, hx1, hy1, hrx, hry);
        if (colors == null) return r;
        int one = 0;
        boolean seen = false, uniform = true;
        for (int i = 0; i < 4; i++) {
            if (widths[i] <= 0f) continue;
            if (!seen) { one = colors[i]; seen = true; } else if (one != colors[i]) uniform = false;
        }
        if (uniform) { // 幅のある辺が全て同じ色なら継ぎ目でも同じ色（joinPremul は near == far でその色）: 単色の輪
            r.color = one;
            return r;
        }
        r.widths = widths;
        r.colors = colors;
        return r;
    }

    private void outer(float x0, float y0, float x1, float y1, float[] rx, float[] ry) {
        outer = true;
        ox0 = x0; oy0 = y0; ox1 = x1; oy1 = y1; orx = rx; ory = ry;
        outerRound = round(x0, y0, x1, y1, rx, ry);
    }

    private void hole(float x0, float y0, float x1, float y1, float[] rx, float[] ry) {
        hole = true;
        hx0 = x0; hy0 = y0; hx1 = x1; hy1 = y1; hrx = rx; hry = ry;
        holeRound = round(x0, y0, x1, y1, rx, ry);
        float hx = (x1 - x0) * 0.5f, hy = (y1 - y0) * 0.5f, ratio = 1f;
        for (int i = 0; i < 4; i++) {
            float a = Math.min(rx[i], hx), b = Math.min(ry[i], hy); // SoftShapes.sdRoundRect と同じ切り詰め
            if (a > 0f && b > 0f && a != b) ratio = Math.max(ratio, Math.max(a, b) / Math.min(a, b));
        }
        holeReach = holeRound ? e : e * ratio + e;
    }

    /** 角が全て円（縦横の半径が同じで半辺以下）か直角。 */
    private static boolean round(float x0, float y0, float x1, float y1, float[] rx, float[] ry) {
        float hx = (x1 - x0) * 0.5f, hy = (y1 - y0) * 0.5f;
        for (int i = 0; i < 4; i++) {
            if (rx[i] != ry[i] || rx[i] > hx || ry[i] > hy) return false;
        }
        return true;
    }

    /** 近道の領域を持つか（塗りか穴）。 */
    boolean regions() {
        return hole || solid();
    }

    private boolean solid() {
        return outer && (colors != null || color != 0);
    }

    // ------------------------------------------------------------------ 軸平行の姿勢: 行ごとの区間

    /**
     * 局所の高さ {@code ly} の行の区間（局所の x）を {@code s.lo, s.hi} に、色（事前乗算。0 は飛ばす）を {@code s.rc} に書き、数を返す。
     * 区間は重ならない。
     */
    int row(double ly, Scratch s) {
        int n = 0;
        double[] t = s.tmp;
        if (hole && core(hx0, hy0, hx1, hy1, hrx, hry, holeRound, ly, t)) { s.lo[n] = t[0]; s.hi[n] = t[1]; s.rc[n] = 0; n++; }
        if (!solid() || !core(ox0, oy0, ox1, oy1, orx, ory, outerRound, ly, t)) return n;
        double l = t[0], r = t[1];
        if (hole && reach(ly, t)) {
            n = piece(ly, l, Math.min(r, t[0]), s, n);
            return piece(ly, Math.max(l, t[1]), r, s, n);
        }
        return piece(ly, l, r, s, n);
    }

    /** 外の形の、行 {@code ly} で被覆率が 1 の区間。無ければ false。 */
    boolean coreRow(double ly, double[] out) { return core(ox0, oy0, ox1, oy1, orx, ory, outerRound, ly, out); }

    /**
     * 距離の {@code float} の丸めが余白 {@code e} より十分に小さい大きさか。箱が桁違いに大きいと（高さ 2^31 など）、行ごとに丸めが違い、行や列で
     * 一定にならない。
     */
    private boolean steady() {
        float m = Math.max(Math.max(Math.abs(ox0), Math.abs(ox1)), Math.max(Math.abs(oy0), Math.abs(oy1)));
        if (hole) m = Math.max(m, Math.max(Math.max(Math.abs(hx0), Math.abs(hx1)), Math.max(Math.abs(hy0), Math.abs(hy1))));
        return m * 0x1p-20f < e;
    }

    /** 縁の近くの行か（行の中の大半で、縁からの距離が行だけで決まる）。 */
    private static boolean near(double ly, float y0, float y1, float e) {
        return ly > y0 - e && ly < y0 + e || ly > y1 - e && ly < y1 + e;
    }

    /**
     * 上下の縁の行で、値が x に依らない区間（角の列と辺の継ぎ目を避けた直線の部分）。左右の半分ごとに 1 点を評価して埋めてよい（角の半径が左右で
     * 違うと距離の丸めが違うので、中心 {@link #middle} で分ける）。無ければ false。
     */
    boolean flat(double ly, double[] out) {
        if (!solid() || !steady()) return false;
        if (!near(ly, oy0, oy1, e) && !(hole && near(ly, hy0, hy1, e))) return false;
        double l = ox0 + Math.max(orx[0], orx[3]) + 3 * e, r = ox1 - Math.max(orx[1], orx[2]) - 3 * e;
        if (hole) {
            l = Math.max(l, hx0 + Math.max(hrx[0], hrx[3]) + 3 * e);
            r = Math.min(r, hx1 - Math.max(hrx[1], hrx[2]) - 3 * e);
        }
        if (colors != null) {
            float wt = widths[0], wr = widths[1], wb = widths[2], wl = widths[3];
            double inf = Double.POSITIVE_INFINITY, vt = wt > 0f ? (ly - oy0) / wt : inf, vb = wb > 0f ? (oy1 - ly) / wb : inf;
            int side = vt <= vb ? 0 : 2, o = side ^ 2;
            double vs = Math.min(vt, vb), vo = Math.max(vt, vb);
            if (vs == inf || vo != inf && vo - vs < gap(side, o)) return false;
            if (wl > 0f) l = Math.max(l, ox0 + wl * (vs + gap(side, 3)) + e);
            if (wr > 0f) r = Math.min(r, ox1 - wr * (vs + gap(side, 1)) - e);
        }
        out[0] = l; out[1] = r;
        return r > l;
    }

    /** {@link #flat} を分ける横の中心（{@link SoftShapes#sdRoundRect} の角の選び方と同じ式。穴の中心は外と違うことがある）。 */
    float middle() { return (ox0 + ox1) * 0.5f; }

    float holeMiddle() { return hole ? (hx0 + hx1) * 0.5f : middle(); }

    /**
     * 値が行に依らない行（左右の縁の直線の部分。角の行を避ける）か: 上の半分なら 1、下の半分なら 2、違えば 0。単色の塗りだけ（辺ごとの色は
     * 継ぎ目が行で動く）。同じ番号の行は、どの列も同じ値になる。
     */
    int band(float ly) {
        if (!solid() || colors != null || !steady()) return 0;
        double t = oy0 + Math.max(ory[0], ory[1]) + 3 * e, b = oy1 - Math.max(ory[2], ory[3]) - 3 * e;
        if (hole) {
            t = Math.max(t, hy0 + Math.max(hry[0], hry[1]) + 3 * e + holeReach);
            b = Math.min(b, hy1 - Math.max(hry[2], hry[3]) - 3 * e - holeReach);
        }
        if (ly < t || ly > b) return 0;
        boolean low = ly > (oy0 + oy1) * 0.5f, holeLow = hole ? ly > (hy0 + hy1) * 0.5f : low;
        return low == holeLow ? low ? 2 : 1 : 0;
    }

    /** 塗る区間 {@code [a, b]} を書く（辺ごとの色なら辺で分ける）。 */
    private int piece(double ly, double a, double b, Scratch s, int n) {
        if (!(b > a)) return n;
        if (colors == null) return add(a, b, color, s, n);
        double inf = Double.POSITIVE_INFINITY;
        float wt = widths[0], wr = widths[1], wb = widths[2], wl = widths[3];
        double vt = wt > 0f ? (ly - oy0) / wt : inf, vb = wb > 0f ? (oy1 - ly) / wb : inf;
        for (int side = 0; side < 4; side += 2) { // 上と下: 行の中で比が一定。左右の辺とは x で分かれる
            float ws = widths[side];
            if (ws <= 0f) continue;
            double vs = side == 0 ? vt : vb, vo = side == 0 ? vb : vt;
            int o = side ^ 2;
            if (vo != inf && vo - vs < gap(side, o)) continue;
            double xa = a, xb = b;
            if (wl > 0f) xa = Math.max(xa, ox0 + wl * (vs + gap(side, 3)));
            if (wr > 0f) xb = Math.min(xb, ox1 - wr * (vs + gap(side, 1)));
            n = add(xa, xb, colors[side], s, n);
        }
        if (wl > 0f) {
            double xb = b;
            if (wt > 0f) xb = Math.min(xb, ox0 + wl * (vt - gap(3, 0)));
            if (wb > 0f) xb = Math.min(xb, ox0 + wl * (vb - gap(3, 2)));
            if (wr > 0f) xb = Math.min(xb, (ox1 / wr + ox0 / wl - gap(3, 1)) / (1.0 / wr + 1.0 / wl));
            n = add(a, xb, colors[3], s, n);
        }
        if (wr > 0f) {
            double xa = a;
            if (wt > 0f) xa = Math.max(xa, ox1 - wr * (vt - gap(1, 0)));
            if (wb > 0f) xa = Math.max(xa, ox1 - wr * (vb - gap(1, 2)));
            if (wl > 0f) xa = Math.max(xa, (ox1 / wr + ox0 / wl + gap(1, 3)) / (1.0 / wr + 1.0 / wl));
            n = add(xa, b, colors[1], s, n);
        }
        return n;
    }

    /** 辺 {@code a} の色が継ぎ目から {@code e} 以上離れているのに要る、辺 {@code b} との比の差。 */
    private double gap(int a, int b) {
        return (double) SoftShapes.joinGradient(a, b, widths[a], widths[b]) * e;
    }

    private static int add(double a, double b, int c, Scratch s, int n) {
        if (!(b > a)) return n;
        s.lo[n] = a; s.hi[n] = b; s.rc[n] = c;
        return n + 1;
    }

    /**
     * 角丸矩形の行 {@code ly} で被覆率が 1 の区間 {@code [out0, out1]}。無ければ false。円と直角の角は行と円の交点で、楕円の角は角の最大の
     * 半径だけ縮めた十字（縦の直線部分の行では左右の縁まで、それ以外は横に縮めた幅）で求める。
     */
    private boolean core(float x0, float y0, float x1, float y1, float[] rx, float[] ry, boolean round, double ly, double[] out) {
        return core(x0, y0, x1, y1, rx, ry, round, e, ly, out);
    }

    /**
     * 切り抜き {@code clip} の、高さ {@code dy} の行で被覆率が 1 の区間を {@code s.clipLo, s.clipHi} に書く。軸平行の部品は形の値と同じ式で行ごとに
     * 解く（角丸の角の行でも、角の列だけを除いた幅になる。以前は切り抜きの全体で 1 つの矩形だった）。斜めの部品があり、内側の矩形の外の行なら空。
     */
    static void clipRow(Clip clip, double dy, Scratch s) {
        double lo = Double.NEGATIVE_INFINITY, hi = Double.POSITIVE_INFINITY;
        if (dy >= clip.iy0() && dy <= clip.iy1()) { s.clipLo = clip.ix0(); s.clipHi = clip.ix1(); return; }
        List<ClipPart> parts = clip.parts();
        for (int i = 0, n = parts.size(); i < n; i++) {
            ClipPart p = parts.get(i);
            Matrix2D m = p.inv();
            float x0 = p.x0(), y0 = p.y0(), x1 = p.x1(), y1 = p.y1();
            if (m.b() != 0.0 || m.c() != 0.0 || !core(x0, y0, x1, y1, p.rx(), p.ry(), round(x0, y0, x1, y1, p.rx(), p.ry()),
                    margin(p.scale()), m.d() * dy + m.f(), s.tmp)) {
                s.clipLo = 1; s.clipHi = 0;
                return;
            }
            double a = (s.tmp[0] - m.e()) / m.a(), b = (s.tmp[1] - m.e()) / m.a();
            lo = Math.max(lo, Math.min(a, b) + 1e-3);
            hi = Math.min(hi, Math.max(a, b) - 1e-3);
        }
        s.clipLo = lo; s.clipHi = hi;
    }

    private static boolean core(float x0, float y0, float x1, float y1, float[] rx, float[] ry, boolean round, float e, double ly, double[] out) {
        if (ly < y0 + e || ly > y1 - e) return false;
        if (!round) {
            float mrx = SoftShapes.maxOf(rx), mry = SoftShapes.maxOf(ry);
            boolean band = ly >= y0 + mry + e && ly <= y1 - mry - e;
            out[0] = band ? x0 + e : x0 + mrx + e;
            out[1] = band ? x1 - e : x1 - mrx - e;
            return out[0] <= out[1];
        }
        double xl = x0 + e, xr = x1 - e;
        boolean top = ly < (y0 + y1) * 0.5;
        double rl = rx[top ? 0 : 3], rr = rx[top ? 1 : 2];
        if (rl > e && (top ? ly < y0 + rl : ly > y1 - rl)) {
            double dyc = Math.abs(ly - (top ? y0 + rl : y1 - rl)), rd = rl - e, q = rd * rd - dyc * dyc;
            if (q < 0) return false;
            xl = Math.max(xl, x0 + rl - Math.sqrt(q));
        }
        if (rr > e && (top ? ly < y0 + rr : ly > y1 - rr)) {
            double dyc = Math.abs(ly - (top ? y0 + rr : y1 - rr)), rd = rr - e, q = rd * rd - dyc * dyc;
            if (q < 0) return false;
            xr = Math.min(xr, x1 - rr + Math.sqrt(q));
        }
        if (xl > xr) return false;
        out[0] = xl; out[1] = xr;
        return true;
    }

    /**
     * 行 {@code ly} で穴の被覆率が 0 でないかもしれない区間 {@code [out0, out1]}（外は 0 と言える）。無ければ false。円と直角の角は
     * 縁から {@code e} の所で厳密に、楕円の角を含む穴は外接矩形を {@link #holeReach} 広げた矩形で。
     */
    private boolean reach(double ly, double[] out) {
        if (!holeRound) {
            if (ly <= hy0 - holeReach || ly >= hy1 + holeReach) return false;
            out[0] = hx0 - holeReach; out[1] = hx1 + holeReach;
            return true;
        }
        if (ly <= hy0 - e || ly >= hy1 + e) return false;
        boolean top = ly < (hy0 + hy1) * 0.5;
        double rl = hrx[top ? 0 : 3], rr = hrx[top ? 1 : 2], xl = hx0 - e, xr = hx1 + e;
        if (rl > 0 && (top ? ly < hy0 + rl : ly > hy1 - rl)) {
            double dyc = Math.abs(ly - (top ? hy0 + rl : hy1 - rl)), rd = rl + e;
            xl = hx0 + rl - Math.sqrt(Math.max(0, rd * rd - dyc * dyc));
        }
        if (rr > 0 && (top ? ly < hy0 + rr : ly > hy1 - rr)) {
            double dyc = Math.abs(ly - (top ? hy0 + rr : hy1 - rr)), rd = rr + e;
            xr = hx1 - rr + Math.sqrt(Math.max(0, rd * rd - dyc * dyc));
        }
        out[0] = xl; out[1] = xr;
        return true;
    }

    // ------------------------------------------------------------------ 斜めの姿勢: 局所の矩形

    /**
     * 斜めの姿勢の領域: 局所の矩形（x0, y0, x1, y1 を 4 つずつ）を {@code r} に、色を {@code c}（0 は飛ばす）に書き、数を返す。
     * 被覆率 1 の内側は角の最大の半径だけ縮めた十字の 2 帯、穴の縁が届く範囲は外接矩形を {@link #holeReach} 広げた矩形。
     * 辺ごとの色は、外と穴の角の列を避けた辺の帯（継ぎ目から {@code e} 以上離れる）。重なりは同じ色。
     */
    int rects(float[] r, int[] c) {
        int n = 0;
        if (hole) {
            n = cross(hx0, hy0, hx1, hy1, hrx, hry, 0, r, c, n);
        }
        if (!solid()) return n;
        if (colors != null) {
            if (!hole) return n;
            float wt = widths[0], wr = widths[1], wb = widths[2], wl = widths[3];
            float l = Math.max(ox0 + Math.max(orx[0], wl), hx0 + hrx[0]) + e, rt = Math.min(ox1 - Math.max(orx[1], wr), hx1 - hrx[1]) - e;
            n = rect(l, oy0 + e, rt, Math.min(hy0, oy0 + wt) - e, colors[0], r, c, n);
            float lb = Math.max(ox0 + Math.max(orx[3], wl), hx0 + hrx[3]) + e, rb = Math.min(ox1 - Math.max(orx[2], wr), hx1 - hrx[2]) - e;
            n = rect(lb, Math.max(hy1, oy1 - wb) + e, rb, oy1 - e, colors[2], r, c, n);
            float t = Math.max(oy0 + Math.max(ory[0], wt), hy0 + hry[0]) + e, bt = Math.min(oy1 - Math.max(ory[3], wb), hy1 - hry[3]) - e;
            n = rect(ox0 + e, t, Math.min(hx0, ox0 + wl) - e, bt, colors[3], r, c, n);
            float tr = Math.max(oy0 + Math.max(ory[1], wt), hy0 + hry[1]) + e, br = Math.min(oy1 - Math.max(ory[2], wb), hy1 - hry[2]) - e;
            return rect(Math.max(hx1, ox1 - wr) + e, tr, ox1 - e, br, colors[1], r, c, n);
        }
        float mrx = SoftShapes.maxOf(orx), mry = SoftShapes.maxOf(ory);
        n = minusHole(ox0 + e, oy0 + mry + e, ox1 - e, oy1 - mry - e, r, c, n);
        return minusHole(ox0 + mrx + e, oy0 + e, ox1 - mrx - e, oy1 - e, r, c, n);
    }

    /** 角丸矩形の被覆率 1 の内側の十字の 2 帯。 */
    private int cross(float x0, float y0, float x1, float y1, float[] rx, float[] ry, int col, float[] r, int[] c, int n) {
        float mrx = SoftShapes.maxOf(rx), mry = SoftShapes.maxOf(ry);
        n = rect(x0 + e, y0 + mry + e, x1 - e, y1 - mry - e, col, r, c, n);
        return mry > 0f || mrx > 0f ? rect(x0 + mrx + e, y0 + e, x1 - mrx - e, y1 - e, col, r, c, n) : n;
    }

    /** 塗りの矩形から穴の縁が届く範囲を抜いた帯（上・下・左・右）。 */
    private int minusHole(float x0, float y0, float x1, float y1, float[] r, int[] c, int n) {
        if (!hole) return rect(x0, y0, x1, y1, color, r, c, n);
        float ex0 = hx0 - holeReach, ey0 = hy0 - holeReach, ex1 = hx1 + holeReach, ey1 = hy1 + holeReach;
        if (ex0 >= x1 || ex1 <= x0 || ey0 >= y1 || ey1 <= y0) return rect(x0, y0, x1, y1, color, r, c, n);
        n = rect(x0, y0, x1, Math.min(y1, ey0), color, r, c, n);
        n = rect(x0, Math.max(y0, ey1), x1, y1, color, r, c, n);
        float my0 = Math.max(y0, ey0), my1 = Math.min(y1, ey1);
        n = rect(x0, my0, Math.min(x1, ex0), my1, color, r, c, n);
        return rect(Math.max(x0, ex1), my0, x1, my1, color, r, c, n);
    }

    private static int rect(float x0, float y0, float x1, float y1, int col, float[] r, int[] c, int n) {
        if (!(x1 > x0) || !(y1 > y0)) return n;
        r[4 * n] = x0; r[4 * n + 1] = y0; r[4 * n + 2] = x1; r[4 * n + 3] = y1;
        c[n] = col;
        return n + 1;
    }

    // ------------------------------------------------------------------ グラデーション

    /**
     * 被覆率 1 の内側の矩形 {@code {x0, y0, x1, y1}}（角の最大の半径と余白だけ縮めた外の形。グラデーションの命令が行と列で使う）。
     */
    public float[] coreBox() {
        float mrx = SoftShapes.maxOf(orx), mry = SoftShapes.maxOf(ory);
        return new float[]{ox0 + mrx + e, oy0 + mry + e, ox1 - mrx - e, oy1 - mry - e};
    }
}
