package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import java.util.Arrays;

/**
 * 多段の勾配（{@link ShaderGradient}。1 つの命令。BX-323B ②）を、位置 {@code u} から事前乗算の色を引く表にしたもの（BX-302 ③。計画書 §1.20
 * 決定 CO）。1 画素に {@code u} を 1 度だけ求め（円錐は 7 次の {@code float} の {@link ShaderGradient#atan2}）、表を引く。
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
 * <p><b>行</b>: 軸平行の姿勢の線形と放射は、1 行をまとめて塗る（{@link #paintRow}。BX-401）。位置は行の中で単調なので、同じ表を引く範囲を二分探索で
 * 切り、範囲ごとに「位置 → 升と重み → 混ぜる」の短い繰り返しに分ける。分けた繰り返しは C2 が SIMD にし、1 画素ずつの式とビットで一致する。</p>
 *
 * <p>命令（{@link GradientOp}）が 1 つ持ち、記録の後・実行の前に呼び出しスレッドで 1 度作る（{@link #build}）。作った後は
 * 読むだけなので、帯を並列に描くスレッドで分け合う。表の配列は使い回す。不透明の 2 色の区間の表は整数の固定小数で足す（{@link #fillTable}。
 * {@link ShaderGradient#colorAtT} とビットで一致する）。</p>
 */
final class GradientRamp {
    /** どの区間が塗るかを引く升の数。 */
    static final int CELLS = 512;
    /** 区間ごとの色の表の升の数（{@code t} の 0〜1。2 の冪で、{@link #fillTable} の固定小数の桁）。 */
    private static final int SEG_BITS = 9;
    static final int SEG = 1 << SEG_BITS;
    /** 升の端の余白（升の幅に対する割合）。{@code u} から升の番号を求める丸めで隣の升に入る画素が、停止点の向こうの区間の表を引かない。 */
    private static final float MARGIN = 0.01f;
    /** 工程を分けて塗る最小の幅（画素）。短い範囲は 1 画素ずつの方が速い。 */
    private static final int RUN_MIN = 8;

    private ShaderGradient g;
    private int kind;
    private float a0, a1, a2, b0, period, origin;
    /** 敷き詰め（座標を最初のタイルへ畳む。{@link Tiling}）。ずれを足した座標系の値。 */
    private Tiling tiling = Tiling.NONE;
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
    /** 升のまとまり（続く升が同じ区間の表を引く範囲）の番号と、まとまりの区間（−1 は 1 画素ずつ {@link #colorAt}）。 */
    private final int[] group = new int[CELLS], groupSeg = new int[CELLS];
    private boolean opaque;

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
        Tiling t = g.tiling();
        tiling = t.tiles() ? new Tiling(t.x() + dx, t.y() + dy, t.stepX(), t.stepY(), t.w(), t.h()) : Tiling.NONE;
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
        int used = 0, groups = 0;
        opaque = true;
        for (int c : g.colors()) opaque &= (c >>> 24) == 255;
        float[] hints = g.hints();
        for (int i = 0; i < CELLS; i++) {
            float ua = lo + (i - MARGIN) * step, ub = lo + (i + 1 + MARGIN) * step;
            int k = g.segmentAt(ua);
            if (k != g.segmentAt(ub) || hints[k] != 1f || !(pos[k + 1] > pos[k])) {
                only[i] = -1; // 停止点が掛かる・ヒントで曲がる・幅 0（区間の式を解く）
                groups = group(i, -1, groups);
                continue;
            }
            groups = group(i, ua >= pos[k] && ub <= pos[k + 1] ? k : -1, groups);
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
     * 2 色は、{@link ShaderGradient#colorAtT} の {@code float} の式が途中で丸めない（{@code t = j / 512} と成分の差の積・和は 18 ビットに収まり、アルファは 1 で
     * 割る）ので、{@code round(v0 + (v1 − v0) j / 512) = (v0·512 + (v1 − v0)·j + 256) >> 9} を固定小数で 1 色ずつ足して求める（ビットで一致）。
     */
    static void fillTable(int c0, int c1, int[] table, int at) {
        if ((c0 >>> 24) != 255 || (c1 >>> 24) != 255) {
            for (int j = 0; j <= SEG; j++) table[at + j] = ShaderGradient.colorAtT(c0, c1, j == SEG ? 1f : j / (float) SEG);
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
     * 局所の座標 {@code (x, y)} の色（事前乗算）。敷き詰めなら位置を最初のタイルへ畳み（{@link Tiling#fold}）、継ぎ目・隙間の境から
     * 半画素の内の画素は両側の色（隣のタイルの端・始まり、隙間は透明）を被覆率で混ぜる（軸ごとに 2 標本、2 軸で最大 4 標本。シェーダーの op 5 と
     * 同じ式）。1 点で取ると、境の上の画素は CPU と GPU の 1 ulp の差で境の別の側の色になった（以前のタイルごとの項目は縁の被覆率で混ぜていた）。
     */
    int colorAtPoint(float x, float y) {
        Tiling t = tiling;
        if (t == Tiling.NONE) return colorAt(position(x, y));
        float half = 0.5f / scale;
        // 横の 2 標本: 位置（タイルの左上からの。NaN は透明）と重み
        float xa = x, xb = Float.NaN, wxb = 0f;
        if (t.stepX() > 0f) {
            float d = Tiling.fold(x, t.x(), t.stepX()), size = t.w();
            boolean gaps = size < t.stepX();
            xa = d < size ? t.x() + d : Float.NaN;
            if (d < size) { // 境は近い方（シェーダーの tileAxis と同じ）
                if (d <= size - d) { if (d < half) { wxb = 0.5f - d * scale; xb = gaps ? Float.NaN : t.x() + size; } }
                else if (size - d < half) { wxb = 0.5f - (size - d) * scale; xb = gaps ? Float.NaN : t.x(); }
            } else if (d - size <= t.stepX() - d) { if (d - size < half) { wxb = 0.5f - (d - size) * scale; xb = t.x() + size; } }
            else if (t.stepX() - d < half) { wxb = 0.5f - (t.stepX() - d) * scale; xb = t.x(); }
        }
        float ya = y, yb = Float.NaN, wyb = 0f;
        if (t.stepY() > 0f) {
            float d = Tiling.fold(y, t.y(), t.stepY()), size = t.h();
            boolean gaps = size < t.stepY();
            ya = d < size ? t.y() + d : Float.NaN;
            if (d < size) { // 境は近い方（シェーダーの tileAxis と同じ）
                if (d <= size - d) { if (d < half) { wyb = 0.5f - d * scale; yb = gaps ? Float.NaN : t.y() + size; } }
                else if (size - d < half) { wyb = 0.5f - (size - d) * scale; yb = gaps ? Float.NaN : t.y(); }
            } else if (d - size <= t.stepY() - d) { if (d - size < half) { wyb = 0.5f - (d - size) * scale; yb = t.y() + size; } }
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

    /** 局所の座標 {@code (x, y)} の位置 {@code u}（繰り返しを畳んだもの。敷き詰めは {@link #colorAtPoint} が畳む。{@link ShaderGradient#position}）。 */
    float position(float x, float y) {
        return ShaderGradient.position(kind, a0, a1, a2, b0, period, origin, x, y);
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

    /** 升 {@code i} を、区間 {@code seg} のまとまりに入れる（前の升と同じ区間なら同じまとまり）。まとまりの数を返す。 */
    private int group(int i, int seg, int n) {
        if (i > 0 && groupSeg[group[i - 1]] == seg) { group[i] = group[i - 1]; return n; }
        groupSeg[n] = seg;
        group[i] = n;
        return n + 1;
    }

    /** 行の核を使えるか（軸平行の姿勢の、繰り返しの無い線形・放射）。 */
    boolean rowable() { return (kind == ShaderGradient.LINEAR || kind == ShaderGradient.RADIAL) && !(period > 0); }

    Tiling tiling() { return tiling; }

    float scale() { return scale; }

    boolean linear() { return kind == ShaderGradient.LINEAR; }

    /** 畳んだ横の位置 {@code x} の、行に依らない項（{@link #position} の式の途中まで）。 */
    float columnTerm(float x) { return kind == ShaderGradient.LINEAR ? x * a0 : (x - a0) * a2; }

    /** 畳んだ縦の位置 {@code y} の、列に依らない項。 */
    private float rowTerm(float y) {
        if (kind == ShaderGradient.LINEAR) return y * a1;
        float dy = (y - a1) * b0;
        return dy * dy;
    }

    /** 列の項と行の項から求めた位置 {@code u}（{@link #position} とビットで同じ）。 */
    private float at(float col, float row) {
        return kind == ShaderGradient.LINEAR ? col + row + a2 : (float) Math.sqrt(col * col + row);
    }

    /** 位置 {@code u} の升のまとまり。範囲の前（と NaN）は −1、後ろは {@link #CELLS}。 */
    private int rangeOf(float u) {
        float f = (u - lo) * inv;
        return !(f >= 0f) ? -1 : f >= CELLS ? CELLS : group[(int) f];
    }

    /**
     * 行の {@code [a, b)}（列の項 {@code cols[x − x0]} が単調な列）を塗る（被覆率 1）。同じ表を引く範囲ごとにまとめ、範囲の前後は端の色で埋め、
     * 停止点が掛かる升と短い範囲は 1 画素ずつ塗る。画素は {@link #colorAtPoint} と {@link #paintColor} を 1 画素ずつ呼ぶのとビットで一致する。
     */
    void paintRow(float[] cols, int x0, float y, int[] px, int base, int a, int b, float opacity, Scratch s) {
        float row = rowTerm(y);
        int i = a;
        while (i < b) {
            int r = rangeOf(at(cols[i - x0], row)), e = b;
            if (rangeOf(at(cols[b - 1 - x0], row)) != r) {
                int in = i, out = b - 1; // in は同じ範囲、out は違う範囲
                while (out - in > 1) {
                    int m = (in + out) >>> 1;
                    if (rangeOf(at(cols[m - x0], row)) == r) in = m; else out = m;
                }
                e = out;
            }
            int seg = r >= 0 && r < CELLS ? groupSeg[r] : -1;
            if (r == CELLS || r == -1 && at(cols[i - x0], row) < lo) {
                int c = PixelOps.spanColor(r < 0 ? constLo : constHi, opacity);
                if ((c >>> 24) == 255) Arrays.fill(px, base + i, base + e, c);
                else if (c != 0) for (int x = i; x < e; x++) px[base + x] = SoftShapes.over(c, px[base + x]);
            } else if (seg < 0 || e - i < RUN_MIN) {
                for (int x = i; x < e; x++) px[base + x] = paintColor(colorAt(at(cols[x - x0], row)), px[base + x], 1f, opacity);
            } else {
                run(cols, i - x0, row, e - i, seg, s);
                if (opaque && opacity >= 1f) store(s.rowJ, s.rowW, table, tableAt[seg], px, base + i, e - i);
                else blend(s.rowJ, s.rowW, table, tableAt[seg], px, base + i, e - i, opacity >= 1f ? 256 : Math.round(opacity * 256f));
            }
            i = e;
        }
    }

    /** 位置 → 表の升 {@code s.rowJ} と重み {@code s.rowW}（{@link #fromTable} と同じ式。工程ごとの繰り返しは C2 が SIMD にする）。 */
    private void run(float[] cols, int at, float row, int n, int seg, Scratch s) {
        s.row(n);
        float[] t = s.rowT;
        int[] j = s.rowJ, w = s.rowW;
        float p = g.positions()[seg], d = g.positions()[seg + 1] - p, c = a2;
        if (kind == ShaderGradient.LINEAR) for (int x = 0; x < n; x++) t[x] = (cols[at + x] + row + c - p) / d * SEG;
        else for (int x = 0; x < n; x++) t[x] = ((float) Math.sqrt(cols[at + x] * cols[at + x] + row) - p) / d * SEG;
        for (int x = 0; x < n; x++) j[x] = (int) t[x];
        for (int x = 0; x < n; x++) w[x] = (int) ((t[x] - j[x]) * 256f);
    }

    /** 不透明の区間: 表の隣り合う 2 色を混ぜて書く。 */
    private static void store(int[] j, int[] w, int[] table, int at, int[] px, int o, int n) {
        for (int x = 0; x < n; x++) px[o + x] = SoftShapes.mix256(table[at + j[x]], table[at + j[x] + 1], w[x]);
    }

    /** 透明のある区間か不透明度 {@code f / 256}: 混ぜた色を重ねる。 */
    private static void blend(int[] j, int[] w, int[] table, int at, int[] px, int o, int n, int f) {
        for (int x = 0; x < n; x++) {
            int c = SoftShapes.mix256(table[at + j[x]], table[at + j[x] + 1], w[x]);
            if (f < 256) c = SoftShapes.scale256(c, f);
            px[o + x] = SoftShapes.over(c, px[o + x]);
        }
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
        return g.colorAt(u);
    }
}
