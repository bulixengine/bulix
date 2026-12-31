package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.FilterScratch.Plane;

/**
 * CPU のガウスぼかし（BX-302 ②。計画書 §1.20 決定 CO）: 事前乗算の ARGB の整数のまま、使い回す作業用の面（{@link FilterScratch}）の間を往復して
 * 横と縦に分けてかける。画素ごと・回ごとに配列を作らない（以前は浮動小数点の作業面を 1 回に 7 枚作った）。
 *
 * <ul>
 *   <li>σ &lt; 12（画素）の軸は画面の格子のまま、片側 {@code ceil(3σ)} 点（最大 40）のガウスの重み（和を 65536 にした整数）で畳む。</li>
 *   <li>σ ≥ 12 の軸は、格子を {@code 1/2^k}（{@code σ/2^k ≥ 6} を保つ最大の {@code k}。最大 1/8）に縮めた画素（升の平均。升は画面の
 *       原点から切るので、範囲に依らず同じ値）をぼかし、双一次で画面の格子へ戻す。面積が 1/4〜1/64 になる。縮めた格子の σ は、縮めと戻しが
 *       足す分散（縮めた画素の 1/4）を引いた {@code √((σ/2^k)² − ¼)} で、12 未満なら同じガウス、12 以上（σ ≥ 96）なら 3 回のボックスぼかし
 *       （Filter Effects 1 が認める近似。幅は {@code floor(σ·3√(2π)/4 + ½)}。縮めた格子の小さな幅では丸めで σ が 1 割近く小さくなるので、
 *       12 未満では使わない）。</li>
 * </ul>
 * 縁の規則: 格子の外は端の画素、面の矩形の外は透明。縮めた格子は縮める軸の両側に 1 升の縁（画面の端の画素だけを縮めた升。BX-313G）を持ち、
 * 格子の外はその升を繰り返す。以前は縮めた格子の端の升（中身と透明の混ざった平均）を外へ繰り返し、縁の近くの中身を濃くした。
 * 結果はスレッドの数に依らない。状態を持たない。
 */
public final class Blur {
    private Blur() {}

    /** この σ（画素）以上の軸は縮めた格子でボックスぼかしにする。 */
    static final float BOX_SIGMA = 12f;
    /** 縮めた格子の σ の下限（これを割らない所まで縮める）。 */
    static final float MIN_LOD_SIGMA = 6f;
    /** 縮める倍率の上限。 */
    static final int MAX_LOD = 8;
    /** 矩形の外の行（{@link Plane#row} は負にもなるので、取りえない値）。 */
    static final int NO_ROW = Integer.MIN_VALUE;
    /** ガウスの重みの和（整数の固定小数点）。 */
    private static final int ONE = 1 << 16;

    /** σ の軸を縮める倍率（1・2・4・8）。 */
    static int lod(float sigma) {
        if (sigma < BOX_SIGMA) return 1;
        int f = 1;
        while (f < MAX_LOD && sigma / (2 * f) >= MIN_LOD_SIGMA) f *= 2;
        return f;
    }

    /**
     * 面 {@code in}（画面の格子）を横 {@code sx}・縦 {@code sy}（画素）でぼかす。{@code dst} が null でなければ（画面の格子の面。{@code in} と
     * 同じ配列でもよい）そこへ書いて、矩形を広がった範囲にして返す。null なら作業用の面へ書いて返す（影の形）。
     */
    static Plane blur(Plane in, float sx, float sy, FilterScratch fs, Plane dst) {
        boolean bx = sx >= 0.05f, by = sy >= 0.05f;
        int fx = bx ? lod(sx) : 1, fy = by ? lod(sy) : 1;
        boolean lowRes = fx > 1 || fy > 1;
        int passes = (bx ? (sx / fx >= BOX_SIGMA ? 3 : 1) : 0) + (by ? (sy / fy >= BOX_SIGMA ? 3 : 1) : 0); // 最後の通りを数える（縮めない時だけ使う）
        Plane cur = in;
        // 縮めた軸の縁の升の数（縮めた格子の升 i は画面の (i − 縁) × 倍率 から）
        int px = fx > 1 ? 1 : 0, py = fy > 1 ? 1 : 0;
        if (lowRes) {
            int gw = ceilDiv(in.gw, fx) + 2 * px, gh = ceilDiv(in.gh, fy) + 2 * py;
            // 矩形が画面の端に触れていれば、その側の縁の升も中身を持つ
            Plane low = fs.plane(fs.free(in, dst), in.x0 <= 0 ? 0 : Math.floorDiv(in.x0, fx) + px, in.y0 <= 0 ? 0 : Math.floorDiv(in.y0, fy) + py,
                    in.x1 >= in.gw ? gw : ceilDiv(in.x1, fx) + px, in.y1 >= in.gh ? gh : ceilDiv(in.y1, fy) + py, gw, gh);
            downscale(in, low, fx, fy, px, py);
            cur = low;
        }
        int done = 0;
        for (int axis = 0; axis < 2; axis++) {
            boolean horizontal = axis == 0;
            if (horizontal ? !bx : !by) continue;
            int f = horizontal ? fx : fy;
            float sigma = (horizontal ? sx : sy) / f;
            if (f > 1) sigma = (float) Math.sqrt(Math.max(0.0, (double) sigma * sigma - 0.25)); // 縮めと戻しが足す分散を引く
            if (sigma < BOX_SIGMA) {
                int taps = (int) Math.min(40, Math.ceil(3f * sigma));
                int[] k = weights(sigma, taps, fs);
                Plane out = target(cur, horizontal, taps, taps, ++done == passes && !lowRes, dst, fs);
                if (horizontal) gaussH(cur, out, k, taps);
                else gaussV(cur, out, k, taps, fs);
                cur = out;
                continue;
            }
            int d = (int) Math.floor(sigma * 3.0 * Math.sqrt(2 * Math.PI) / 4.0 + 0.5);
            for (int r = 0; r < 3; r++) {
                // 各回の (前へ, 後ろへ) の広がり。奇数は対称、偶数は片側へずらした 2 回と、反対側へずらした d+1 の 1 回
                int before = d % 2 == 1 || r != 1 ? d / 2 : d / 2 - 1;
                int after = d % 2 == 1 || r != 0 ? d / 2 : d / 2 - 1;
                int width = d % 2 == 0 && r == 2 ? d + 1 : d;
                Plane out = target(cur, horizontal, before, after, false, dst, fs);
                if (horizontal) boxH(cur, out, before, after, width);
                else boxV(cur, out, before, after, width, fs);
                cur = out;
                done++;
            }
        }
        if (lowRes) {
            int gw = in.gw, gh = in.gh;
            int x0 = Math.max(0, (cur.x0 - px) * fx - fx), y0 = Math.max(0, (cur.y0 - py) * fy - fy);
            int x1 = Math.min(gw, (cur.x1 - px) * fx + fx), y1 = Math.min(gh, (cur.y1 - py) * fy + fy);
            Plane out = dst != null ? dst.rect(x0, y0, x1, y1) : fs.plane(fs.free(cur, null), x0, y0, x1, y1, gw, gh);
            upsample(cur, out, fx, fy, px, py);
            return out;
        }
        if (dst != null) return cur == dst ? dst : copy(cur, dst.rect(cur.x0, cur.y0, cur.x1, cur.y1));
        if (cur == in) return copy(in, fs.plane(fs.free(in, null), in.x0, in.y0, in.x1, in.y1, in.gw, in.gh)); // ぼかさない影
        return cur;
    }

    private static int ceilDiv(int a, int b) {
        return -Math.floorDiv(-a, b);
    }

    /**
     * 次の通りの書き先（矩形は {@code cur} を軸に沿って前へ {@code before}・後ろへ {@code after} 広げて格子に収めたもの）。最後の通りで
     * {@code dst} の配列を読んでいなければ {@code dst}、そうでなければ読んでいる面と {@code dst} を避けた作業用の面。
     */
    private static Plane target(Plane cur, boolean horizontal, int before, int after, boolean last, Plane dst, FilterScratch fs) {
        int x0 = cur.x0, y0 = cur.y0, x1 = cur.x1, y1 = cur.y1;
        if (horizontal) {
            x0 = Math.max(0, x0 - before);
            x1 = Math.min(cur.gw, x1 + after);
        } else {
            y0 = Math.max(0, y0 - before);
            y1 = Math.min(cur.gh, y1 + after);
        }
        if (last && dst != null && cur.px != dst.px) return dst.rect(x0, y0, x1, y1);
        return fs.plane(fs.free(cur, dst), x0, y0, x1, y1, cur.gw, cur.gh);
    }

    private static Plane copy(Plane from, Plane to) {
        for (int y = from.y0; y < from.y1; y++) System.arraycopy(from.px, from.row(y) + from.x0, to.px, to.row(y) + from.x0, from.w());
        return to;
    }

    /** 片側 {@code taps} 点のガウスの重み（{@code k[|i|]}。和が {@link #ONE}）。 */
    private static int[] weights(float sigma, int taps, FilterScratch fs) {
        int[] k = fs.kernel(taps + 1);
        double sum = 1.0;
        for (int i = 1; i <= taps; i++) sum += 2.0 * Math.exp(-0.5 * i * i / ((double) sigma * sigma));
        int rest = ONE;
        for (int i = 1; i <= taps; i++) {
            k[i] = (int) Math.round(ONE * Math.exp(-0.5 * i * i / ((double) sigma * sigma)) / sum);
            rest -= 2 * k[i];
        }
        k[0] = rest;
        return k;
    }

    /** 0 以上 {@code n} 未満へ寄せる（格子の外は端の画素）。 */
    private static int edge(int p, int n) {
        return p < 0 ? 0 : p >= n ? n - 1 : p;
    }

    /** 横のガウス。{@code out} の行は {@code in} と同じ。 */
    private static void gaussH(Plane in, Plane out, int[] k, int taps) {
        final int gw = in.gw, ix0 = in.x0, ix1 = in.x1;
        final int[] src = in.px, dstPx = out.px;
        Rows.forEach(out.y0, out.y1, (long) out.w() * out.h() * (taps + 1) / 8, (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int ib = in.row(y), ob = out.row(y);
                for (int x = out.x0; x < out.x1; x++) {
                    int sa = 0, sr = 0, sg = 0, sb = 0;
                    if (x - taps >= ix0 && x + taps < ix1) {
                        for (int i = -taps, p = ib + x - taps; i <= taps; i++, p++) {
                            int c = src[p];
                            if (c == 0) continue;
                            int wt = k[i < 0 ? -i : i];
                            sa += wt * (c >>> 24);
                            sr += wt * ((c >> 16) & 0xFF);
                            sg += wt * ((c >> 8) & 0xFF);
                            sb += wt * (c & 0xFF);
                        }
                    } else {
                        for (int i = -taps; i <= taps; i++) {
                            int p = edge(x + i, gw);
                            if (p < ix0 || p >= ix1) continue;
                            int c = src[ib + p];
                            int wt = k[i < 0 ? -i : i];
                            sa += wt * (c >>> 24);
                            sr += wt * ((c >> 16) & 0xFF);
                            sg += wt * ((c >> 8) & 0xFF);
                            sb += wt * (c & 0xFF);
                        }
                    }
                    dstPx[ob + x] = pack16(sa, sr, sg, sb);
                }
            }
        });
    }

    /** 縦のガウス。列のまとまりごとに独立（行を 1 本ずつ連続に読み、列ごとの和を持つ）。{@code out} の列は {@code in} と同じ。 */
    private static void gaussV(Plane in, Plane out, int[] k, int taps, FilterScratch fs) {
        final int gh = in.gh, iy0 = in.y0, iy1 = in.y1;
        final int[] src = in.px, dstPx = out.px;
        final int[] acc = fs.sums(out.w() * 4);
        final int base = out.x0;
        Rows.forEach(out.x0, out.x1, (long) out.w() * out.h() * (taps + 1) / 8, (xa, xb) -> {
            int a0 = (xa - base) * 4, a1 = (xb - base) * 4;
            for (int y = out.y0; y < out.y1; y++) {
                java.util.Arrays.fill(acc, a0, a1, 0);
                for (int i = -taps; i <= taps; i++) {
                    int q = edge(y + i, gh);
                    if (q < iy0 || q >= iy1) continue;
                    int wt = k[i < 0 ? -i : i];
                    int rb = in.row(q);
                    for (int x = xa, j = a0; x < xb; x++, j += 4) {
                        int c = src[rb + x];
                        if (c == 0) continue;
                        acc[j] += wt * (c >>> 24);
                        acc[j + 1] += wt * ((c >> 16) & 0xFF);
                        acc[j + 2] += wt * ((c >> 8) & 0xFF);
                        acc[j + 3] += wt * (c & 0xFF);
                    }
                }
                int ob = out.row(y);
                for (int x = xa, j = a0; x < xb; x++, j += 4) dstPx[ob + x] = pack16(acc[j], acc[j + 1], acc[j + 2], acc[j + 3]);
            }
        });
    }

    /** 重みの和が {@link #ONE} の和を丸めて詰める。 */
    private static int pack16(int a, int r, int g, int b) {
        return (((a + 0x8000) >>> 16) << 24) | (((r + 0x8000) >>> 16) << 16) | (((g + 0x8000) >>> 16) << 8) | ((b + 0x8000) >>> 16);
    }

    /** 和 {@code s} の平均（{@code inv = 2³² / 幅}）を丸める。 */
    private static int avg(int s, long inv) {
        return (int) ((s * inv + 0x80000000L) >>> 32);
    }

    /**
     * 横のボックスぼかし（走る和）。出力 {@code A} は入力の {@code [A − after, A + before]} の和 / {@code width}（{@code out} は {@code in} を前へ
     * {@code before}・後ろへ {@code after} 広げた矩形）。
     */
    private static void boxH(Plane in, Plane out, int before, int after, int width) {
        final int gw = in.gw, ix0 = in.x0, ix1 = in.x1;
        final long inv = Math.round(4294967296.0 / width);
        final int[] src = in.px, dstPx = out.px;
        Rows.forEach(out.y0, out.y1, (long) out.w() * out.h(), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int ib = in.row(y), ob = out.row(y);
                int sa = 0, sr = 0, sg = 0, sb = 0;
                for (int p = out.x0 - 1 - after; p <= out.x0 - 1 + before; p++) { // 出力 x0 − 1 の窓を先に作る
                    int q = edge(p, gw);
                    if (q < ix0 || q >= ix1) continue;
                    int c = src[ib + q];
                    sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
                }
                for (int x = out.x0; x < out.x1; x++) {
                    int add = edge(x + before, gw), sub = edge(x - 1 - after, gw); // 窓の後ろへ入る画素と、前から出る画素
                    if (add >= ix0 && add < ix1) {
                        int c = src[ib + add];
                        sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
                    }
                    if (sub >= ix0 && sub < ix1) {
                        int c = src[ib + sub];
                        sa -= c >>> 24; sr -= (c >> 16) & 0xFF; sg -= (c >> 8) & 0xFF; sb -= c & 0xFF;
                    }
                    dstPx[ob + x] = (avg(sa, inv) << 24) | (avg(sr, inv) << 16) | (avg(sg, inv) << 8) | avg(sb, inv);
                }
            }
        });
    }

    /** 縦のボックスぼかし。列のまとまりごとに独立（列ごとの走る和を持ち、行を 1 本ずつ連続に読み書きする）。 */
    private static void boxV(Plane in, Plane out, int before, int after, int width, FilterScratch fs) {
        final int gh = in.gh, iy0 = in.y0, iy1 = in.y1;
        final long inv = Math.round(4294967296.0 / width);
        final int[] src = in.px, dstPx = out.px;
        final int[] sum = fs.sums(out.w() * 4);
        final int base = out.x0;
        Rows.forEach(out.x0, out.x1, (long) out.w() * out.h(), (xa, xb) -> {
            int a0 = (xa - base) * 4, a1 = (xb - base) * 4;
            java.util.Arrays.fill(sum, a0, a1, 0);
            for (int p = out.y0 - 1 - after; p <= out.y0 - 1 + before; p++) {
                int q = edge(p, gh);
                if (q >= iy0 && q < iy1) addRow(src, in.row(q), xa, xb, sum, a0, 1);
            }
            for (int y = out.y0; y < out.y1; y++) {
                int add = edge(y + before, gh), sub = edge(y - 1 - after, gh);
                if (add >= iy0 && add < iy1) addRow(src, in.row(add), xa, xb, sum, a0, 1);
                if (sub >= iy0 && sub < iy1) addRow(src, in.row(sub), xa, xb, sum, a0, -1);
                int ob = out.row(y);
                for (int x = xa, j = a0; x < xb; x++, j += 4) {
                    dstPx[ob + x] = (avg(sum[j], inv) << 24) | (avg(sum[j + 1], inv) << 16) | (avg(sum[j + 2], inv) << 8) | avg(sum[j + 3], inv);
                }
            }
        });
    }

    private static void addRow(int[] src, int rb, int xa, int xb, int[] sum, int a0, int sign) {
        for (int x = xa, j = a0; x < xb; x++, j += 4) {
            int c = src[rb + x];
            if (c == 0) continue;
            sum[j] += sign * (c >>> 24);
            sum[j + 1] += sign * ((c >> 16) & 0xFF);
            sum[j + 2] += sign * ((c >> 8) & 0xFF);
            sum[j + 3] += sign * (c & 0xFF);
        }
    }

    /**
     * 画面の格子の {@code in} を {@code fx × fy} の升の平均で縮めて {@code out}（縮めた格子。矩形は用意済み）へ書く。縮めた升 {@code (i, j)} は
     * 画面の {@code ((i − px)·fx, (j − py)·fy)} からの升で、画面の外へ出る升（縁の升と、画面の幅が倍率で割り切れない最後の升）は端の画素で
     * 埋めて数える（格子の外は端の画素の規則を縮めた格子でも守る）。
     */
    private static void downscale(Plane in, Plane out, int fx, int fy, int px, int py) {
        final int gw = in.gw, gh = in.gh, count = fx * fy, h2 = count >> 1;
        final int[] src = in.px, dstPx = out.px;
        Rows.forEach(out.y0, out.y1, (long) in.w() * in.h(), (ja, jb) -> {
            for (int j = ja; j < jb; j++) {
                int ys = (j - py) * fy;
                boolean inY = ys >= 0 && ys + fy <= gh;
                int ob = out.row(j);
                for (int i = out.x0; i < out.x1; i++) {
                    int xs = (i - px) * fx;
                    int sa = 0, sr = 0, sg = 0, sb = 0;
                    if (inY && xs >= 0 && xs + fx <= gw) {
                        int ry0 = Math.max(ys, in.y0), ry1 = Math.min(ys + fy, in.y1);
                        int rx0 = Math.max(xs, in.x0), rx1 = Math.min(xs + fx, in.x1);
                        for (int y = ry0; y < ry1; y++) {
                            int rb = in.row(y);
                            for (int x = rx0; x < rx1; x++) {
                                int c = src[rb + x];
                                sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
                            }
                        }
                    } else {
                        for (int y = ys; y < ys + fy; y++) {
                            int qy = edge(y, gh);
                            if (qy < in.y0 || qy >= in.y1) continue;
                            int rb = in.row(qy);
                            for (int x = xs; x < xs + fx; x++) {
                                int qx = edge(x, gw);
                                if (qx < in.x0 || qx >= in.x1) continue;
                                int c = src[rb + qx];
                                sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
                            }
                        }
                    }
                    dstPx[ob + i] = ((sa + h2) / count << 24) | ((sr + h2) / count << 16) | ((sg + h2) / count << 8) | (sb + h2) / count;
                }
            }
        });
    }

    /**
     * 縮めた格子の {@code low} を双一次で画面の格子の {@code out}（矩形は用意済み）へ戻す。画面の画素 {@code x} の中心は縮めた格子の
     * {@code (x + ½)/f − ½ + 縁}（重みは 1/256。倍率が 2 の冪なので割り切れる）。縮めた格子の外は端、矩形の外は透明。行の位置
     * （{@link Plane#row}）は原点が矩形の左上なので負にもなる: 矩形の外の行は {@link #NO_ROW} で表す（以前は -1 で表し、負の位置の行
     * 〈面の上の数行〉を透明として読んだ。画面の上の縁で中身が消えた）。
     */
    private static void upsample(Plane low, Plane out, int fx, int fy, int px, int py) {
        final int lw = low.gw, lh = low.gh;
        final int[] src = low.px, dstPx = out.px;
        Rows.forEach(out.y0, out.y1, (long) out.w() * out.h(), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int ny = 2 * y + 1 - fy, j0 = Math.floorDiv(ny, 2 * fy), wy = (ny - j0 * 2 * fy) * 128 / fy;
                int ja = edge(j0 + py, lh), jb = edge(j0 + 1 + py, lh);
                int ra = ja >= low.y0 && ja < low.y1 ? low.row(ja) : NO_ROW, rb = jb >= low.y0 && jb < low.y1 ? low.row(jb) : NO_ROW;
                int ob = out.row(y);
                for (int x = out.x0; x < out.x1; x++) {
                    int nx = 2 * x + 1 - fx, i0 = Math.floorDiv(nx, 2 * fx), wx = (nx - i0 * 2 * fx) * 128 / fx;
                    int ia = edge(i0 + px, lw), ib = edge(i0 + 1 + px, lw);
                    boolean va = ia >= low.x0 && ia < low.x1, vb = ib >= low.x0 && ib < low.x1;
                    int c00 = ra != NO_ROW && va ? src[ra + ia] : 0, c10 = ra != NO_ROW && vb ? src[ra + ib] : 0;
                    int c01 = rb != NO_ROW && va ? src[rb + ia] : 0, c11 = rb != NO_ROW && vb ? src[rb + ib] : 0;
                    dstPx[ob + x] = (c00 | c10 | c01 | c11) == 0 ? 0 : bilinear(c00, c10, c01, c11, wx, wy);
                }
            }
        });
    }

    /**
     * 事前乗算の 4 色の双一次（重みは 1/256。{@code wx, wy} は 0〜256）。色ごとに {@code top = c00 × (256 − wx) + c10 × wx}（下も同じ）、
     * {@code (top × (256 − wy) + bot × wy + 0x8000) >> 16}。SWAR（BX-304。計画書 §1.20 決定 CO ④）: 1 段目は 4 色を {@code long} の 16 ビットの
     * 区画（≤ 255 × 256）で 1 度に、2 段目は 2 色ずつ 32 ビットの区画（< 2^25）で掛ける。色ごとに計算した値とビットで一致する。
     */
    public static int bilinear(int c00, int c10, int c01, int c11, int wx, int wy) {
        int ix = 256 - wx, iy = 256 - wy;
        long top = spread(c00) * ix + spread(c10) * wx, bot = spread(c01) * ix + spread(c11) * wx;
        long br = (top & LANES32) * iy + (bot & LANES32) * wy + ROUND32;
        long ga = ((top >>> 16) & LANES32) * iy + ((bot >>> 16) & LANES32) * wy + ROUND32;
        int lo = (int) ((br >>> 16) & 0xFF) | (int) ((br >>> 32) & 0xFF0000);
        int hi = (int) ((ga >>> 16) & 0xFF) | (int) ((ga >>> 32) & 0xFF0000);
        return (hi << 8) | lo;
    }

    private static final long LANES32 = 0x0000FFFF0000FFFFL, ROUND32 = 0x0000800000008000L;

    /** ARGB を {@code long} の 16 ビットの区画へ（B は 0、G は 16、R は 32、A は 48 ビット目から）。 */
    private static long spread(int c) {
        long x = c & 0xFFFFFFFFL;
        x = (x | (x << 16)) & 0x0000FFFF0000FFFFL;
        return (x | (x << 8)) & 0x00FF00FF00FF00FFL;
    }
}
