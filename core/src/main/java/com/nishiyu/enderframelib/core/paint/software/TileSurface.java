package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Arrays;

/**
 * 保つ画素の疎なタイルの面（M3g-5 ①。計画書 §1.20 決定 CM・§3.5d）: 段と保つ層の画素を {@value #SIZE}×{@value #SIZE} のタイル（1 枚 16 KB の
 * {@code int[]}。G1 の Humongous〈領域の半分を越える確保〉にならない）に分けて持つ。全部が透明なタイルは配列を持たず（0 B）、全部が同じ色の
 * タイルも配列を持たずに色の 1 語だけを持つ。タイルの配列は {@link Pool} から借りて返す（画素は描画器の作業用の画素に描いてから {@link #put} で
 * 詰める。タイルの格子は差分描画の {@link DamageRegion} の格子と同じ）。
 *
 * <p>以前は段を描いた範囲の大きさの 1 枚の画素（{@code RetainedSegments} の器）、保つ層を窓の大きさの 1 枚の画素で持ち、900×600 で 1 枚が
 * 0.5〜10 MB の Humongous の確保になり、透明な余白と単色の背景も 1 画素 4 B で持った。</p>
 *
 * <p>描画は 1 スレッド（{@link #composite} の中の行の並列だけが読む）。スレッドセーフではない。</p>
 */
final class TileSurface {
    static final int SIZE = 64, SHIFT = 6, AREA = SIZE * SIZE;

    /**
     * 空きのタイルの配列（描画器ごとに 1 つ。保つ層と段の全ての面で分け合う）。返すときは中身を消さない（{@link #put} が全部を書くか、
     * 塗りつぶしてから重ねる）。フレームの終わりに {@link #trim} で、そのフレームに借りた数（次のフレームも同じだけ借りる見込み）まで絞る。
     * 上限は画面 1 枚分のタイル: 全面で描き直すフレームは画面の全部のタイルを段へ詰めてから動く範囲の外を放すので、全面のフレームが続く間
     * （層の並びが毎フレーム変わる :hover の往復など）はそれだけ持ち越さないと毎フレーム確保し直す（差分のフレームに戻れば絞る）。
     */
    static final class Pool {
        /** フレームをまたいで持ち越す空きの数の上限（{@link #trim}）。 */
        private final int keep;
        private int[][] free = new int[16][];
        private int count, taken;

        Pool(int keep) {
            this.keep = Math.max(0, keep);
        }

        /** 画面 {@code w}×{@code h} の 1 枚分のタイルまで持ち越す空き。 */
        static Pool forScreen(int w, int h) {
            return new Pool(((Math.max(1, w) + SIZE - 1) >> SHIFT) * ((Math.max(1, h) + SIZE - 1) >> SHIFT));
        }

        int[] take() {
            taken++;
            if (count == 0) return new int[AREA];
            int[] a = free[--count];
            free[count] = null;
            return a;
        }

        void give(int[] a) {
            if (count == free.length) free = Arrays.copyOf(free, count * 2);
            free[count++] = a;
        }

        /** フレームの終わり: 空きを、このフレームに借りた数（上限まで）に減らす（それより多い分は放す）。 */
        void trim() {
            int n = Math.min(keep, taken);
            while (count > n) free[--count] = null;
            taken = 0;
        }

        /** 空きの配列のバイト（計測と上限）。 */
        long bytes() { return 4L * AREA * count; }

        int idle() { return count; }
    }

    final int width, height, cols, rows;
    private final Pool pool;
    /** タイルごとの画素（{@link #AREA} 語。行の幅は {@link #SIZE}。無ければ {@link #solid} の色）。 */
    private final int[][] px;
    /** 画素を持たないタイルの色（事前乗算。0 は透明）。 */
    private final int[] solid;
    /** 画素を持つタイルの数。 */
    private int filled;

    TileSurface(int width, int height, Pool pool) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        this.cols = (this.width + SIZE - 1) >> SHIFT;
        this.rows = (this.height + SIZE - 1) >> SHIFT;
        this.pool = pool;
        this.px = new int[cols * rows][];
        this.solid = new int[cols * rows];
    }

    /** 画素を持つタイルの数（計測と試験）。 */
    int filledTiles() { return filled; }

    /** 単色（透明でない）のタイルの数（計測と試験）。 */
    int solidTiles() {
        int n = 0;
        for (int t = 0; t < solid.length; t++) if (px[t] == null && solid[t] != 0) n++;
        return n;
    }

    /** 持っている画素のバイト（タイルの配列だけ。色の表と参照の表は数えない）。 */
    long bytes() { return 4L * AREA * filled; }

    /** タイル {@code (tx, ty)} が透明か（画素も色も無い）。 */
    boolean isClear(int tx, int ty) {
        int t = ty * cols + tx;
        return px[t] == null && solid[t] == 0;
    }

    /** 全部を透明にする（配列を空きへ返す）。 */
    void clearAll() {
        for (int t = 0; t < px.length; t++) clear(t);
    }

    /** 描き直す範囲 {@code damage}（同じ格子）の汚れたタイルを透明にする。 */
    void clearTiles(DamageRegion damage) {
        if (damage.isEmpty()) return;
        int tx0 = damage.x0() >> SHIFT, ty0 = damage.y0() >> SHIFT;
        int tx1 = Math.min(cols - 1, (damage.x1() - 1) >> SHIFT), ty1 = Math.min(rows - 1, (damage.y1() - 1) >> SHIFT);
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) if (damage.isTileDirty(tx, ty)) clear(ty * cols + tx);
        }
    }

    /** タイル {@code (tx, ty)} を透明にする。 */
    void clearTile(int tx, int ty) {
        clear(ty * cols + tx);
    }

    private void clear(int t) {
        if (px[t] != null) {
            pool.give(px[t]);
            px[t] = null;
            filled--;
        }
        solid[t] = 0;
    }

    /**
     * タイル {@code (tx, ty)} を、作業用の画素 {@code src}（行の幅 {@code sw}。面と同じ座標。面の大きさ以上）の同じ位置の画素にする。全部が同じ
     * 色なら配列を持たずに色だけを持つ。
     */
    void put(int tx, int ty, int[] src, int sw) {
        int t = ty * cols + tx;
        int x0 = tx << SHIFT, y0 = ty << SHIFT, bw = Math.min(SIZE, width - x0), bh = Math.min(SIZE, height - y0);
        int c0 = src[y0 * sw + x0];
        if (uniform(src, sw, x0, y0, bw, bh, c0)) {
            clear(t);
            solid[t] = c0;
            return;
        }
        int[] a = px[t];
        if (a == null) {
            a = px[t] = pool.take();
            filled++;
        }
        for (int y = 0; y < bh; y++) System.arraycopy(src, (y0 + y) * sw + x0, a, y << SHIFT, bw);
    }

    /**
     * タイル {@code (tx, ty)} の上へ、作業用の画素 {@code src}（{@link #put} と同じ形）の同じ位置の画素を src-over で重ねる（段の併合。M3g-5 ②）。
     * 重ねた後も全部が同じ色なら色だけを持つ。
     */
    void over(int tx, int ty, int[] src, int sw) {
        int t = ty * cols + tx;
        if (px[t] == null && solid[t] == 0) {
            put(tx, ty, src, sw);
            return;
        }
        int x0 = tx << SHIFT, y0 = ty << SHIFT, bw = Math.min(SIZE, width - x0), bh = Math.min(SIZE, height - y0);
        if (uniform(src, sw, x0, y0, bw, bh, 0)) return; // 重ねるものが無い
        int[] a = px[t];
        if (a == null) { // 単色のタイルを画素にしてから重ねる
            a = pool.take();
            Arrays.fill(a, solid[t]);
            px[t] = a;
            solid[t] = 0;
            filled++;
        }
        for (int y = 0; y < bh; y++) {
            int so = (y0 + y) * sw + x0, o = y << SHIFT;
            for (int x = 0; x < bw; x++, o++) {
                int c = src[so + x];
                if (c == 0) continue;
                a[o] = (c >>> 24) == 0xFF ? c : SoftShapes.over(c, a[o]);
            }
        }
        int c0 = a[0];
        if (uniform(a, SIZE, 0, 0, bw, bh, c0)) {
            clear(t);
            solid[t] = c0;
        }
    }

    private static boolean uniform(int[] src, int sw, int x0, int y0, int bw, int bh, int c0) {
        for (int y = 0; y < bh; y++) {
            for (int o = (y0 + y) * sw + x0, e = o + bw; o < e; o++) if (src[o] != c0) return false;
        }
        return true;
    }

    /** タイル {@code t}（{@code ty * cols + tx}）の画素（無ければ null。{@link #solid} の色）。 */
    int[] tile(int t) { return px[t]; }

    /** 画素を持たないタイル {@code t} の色。 */
    int solid(int t) { return solid[t]; }

    /** 画素 {@code (x, y)}（面の中。事前乗算）。 */
    int get(int x, int y) {
        int t = (y >> SHIFT) * cols + (x >> SHIFT);
        int[] a = px[t];
        return a == null ? solid[t] : a[((y & (SIZE - 1)) << SHIFT) | (x & (SIZE - 1))];
    }

    /** 面の全部を {@code dst}（{@code width × height} 以上。行の幅 {@code dw}）へ写す（試験と比較）。 */
    void copyTo(int[] dst, int dw) {
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) dst[y * dw + x] = get(x, y);
    }

    /**
     * 面（画面と同じ座標の段）の矩形 {@code [x0, x1) × [y0, y1)} を {@code dst}（画面）へ src-over で重ねる。透明なタイルは飛ばし、不透明な単色の
     * タイルは塗りつぶす。行ごとに並列（{@link Rows}）。
     */
    void composite(Pixmap dst, int x0, int y0, int x1, int y1) {
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(Math.min(width, dst.width()), x1);
        y1 = Math.min(Math.min(height, dst.height()), y1);
        if (x1 <= x0 || y1 <= y0 || (filled == 0 && solidTiles() == 0)) return;
        int[] d = dst.pixels();
        int dw = dst.width();
        final int fx0 = x0, fx1 = x1;
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int row = (y >> SHIFT) * cols, ly = (y & (SIZE - 1)) << SHIFT, base = y * dw;
                for (int tx = fx0 >> SHIFT, txe = (fx1 - 1) >> SHIFT; tx <= txe; tx++) {
                    int t = row + tx;
                    int sx = Math.max(fx0, tx << SHIFT), ex = Math.min(fx1, (tx + 1) << SHIFT);
                    int[] a = px[t];
                    if (a == null) {
                        int c = solid[t];
                        if (c == 0) continue;
                        if ((c >>> 24) == 0xFF) Arrays.fill(d, base + sx, base + ex, c);
                        else for (int o = base + sx, e = base + ex; o < e; o++) d[o] = SoftShapes.over(c, d[o]);
                        continue;
                    }
                    for (int x = sx, o = base + sx, so = ly | (sx & (SIZE - 1)); x < ex; x++, o++, so++) {
                        int c = a[so];
                        if (c == 0) continue;
                        d[o] = (c >>> 24) == 0xFF ? c : SoftShapes.over(c, d[o]);
                    }
                }
            }
        });
    }
}
