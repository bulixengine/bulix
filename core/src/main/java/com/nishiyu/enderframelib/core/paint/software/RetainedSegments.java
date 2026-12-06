package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Arrays;

/**
 * 保つ層の段の画素（M3g-4 ①③。計画書 §1.20 決定 CI〜CK・§3.5d）: 段（保つ層の間の描画順の区間。画面の座標）ごとに、描いた範囲の大きさの
 * 画素だけを持つ。段へは画面の大きさの作業用の画素（{@link #work}。1 枚を全ての段で使い、作業用のプールは画面と分け合う）に描き、段を出るときに
 * 描いた範囲を段の画素へ移して作業用の画素を透明へ戻す（{@link #close}）。
 *
 * <p>段の画素の範囲は描いた範囲の和で、全面を描くフレームで描いた範囲に縮める。差分のフレームは、描き直す範囲のタイルを段の画素から消し
 * （{@link #begin}）、作業用の画素の不透明でない画素だけを移す（描き直す範囲の外の作業用の画素は透明なので、範囲の外の段の画素は前のまま）。
 * 画素の器は範囲より大きくてよい（面積は範囲の {@link #SLACK} 倍まで。範囲は器の左上から置く）。全面のフレームの頭で全ての段の器を
 * 空きの列へ戻し、段は描いた範囲に合う器を空きの列から選ぶ（層割りが変わると段の番号がずれるので、番号ごとには使い回せない）。差分の
 * フレームで範囲が広がった段の前の器も空きの列へ戻す。空きの列はフレームの終わりに画面 1 枚分のバイトまで減らして持ち越す（ホバーの往復で
 * 全面のフレームが続いても器を作り直さない）。</p>
 * 以前は段ごとに画面の大きさの画素と作業用のプールを持った（900×600 の animation_test で段 16 枚 33 MB。描いた範囲は 5.0 MB）。</p>
 *
 * <p>描画は 1 スレッドで、スレッドセーフではない。</p>
 */
final class RetainedSegments {
    private final int w, h;
    /** 段へ描く作業用の画素（画面の大きさ。段の間は全面が透明で、描いた範囲は空）。 */
    final CpuRaster work;
    /** 器の面積の上限（範囲の面積の倍数）。 */
    static final int SLACK = 2;
    /** 段ごとの画素の器（無ければ null）と、その画面の座標の範囲 {@code [x0, x1) × [y0, y1)}（器の左上から置く。空なら null）。 */
    private Pixmap[] px = new Pixmap[4];
    private int[][] at = new int[4][];
    /** 空きの器（段に付いていない画素。{@link #freeCount} 個）。 */
    private Pixmap[] free = new Pixmap[8];
    private int freeCount;
    private int count;
    /** 作業用の画素に描いている段（無ければ -1）。 */
    private int open = -1;
    /** このフレームは全面を描く（段の範囲を描いた範囲から数え直す）。 */
    private boolean full;

    RetainedSegments(int w, int h, PixmapPool pool, FilterScratch fx) {
        this.w = w;
        this.h = h;
        this.work = new CpuRaster(w, h, pool, fx);
    }

    /**
     * フレームの頭（走査の前）: 全面なら全ての段の範囲を空にし（画素は次に描いた範囲が同じ大きさなら使い回す）、差分なら描き直す範囲
     * {@code damage}（画面の座標のタイル）を段の画素から消す。
     */
    void begin(boolean full, DamageRegion damage) {
        this.full = full;
        // 前の走査が並びの変化で段を閉じずに終わった（同じフレームを全面で描き直す）: 作業用の画素に描いた分を捨てる
        if (open >= 0 && work.isRootAllocated()) work.clearDirty();
        open = -1;
        for (int e = 0; e < count; e++) {
            int[] b = at[e];
            if (px[e] == null || b == null) continue;
            if (full) {
                release(e);
            } else if (!damage.isEmpty() && damage.intersects(b[0], b[1], b[2], b[3])) {
                clearTiles(px[e], b, damage);
            }
        }
    }

    /** 段 {@code e} へ描き始める（前に描いていた段があれば閉じる）。描く先は {@link #work}。 */
    CpuRaster open(int e) {
        if (open == e) return work;
        close();
        while (count <= e) {
            if (count == px.length) {
                px = Arrays.copyOf(px, count * 2);
                at = Arrays.copyOf(at, count * 2);
            }
            px[count] = null;
            at[count++] = null;
        }
        open = e;
        return work;
    }

    /** 描いている段を閉じる: 作業用の画素に描いた範囲を段の画素へ移し（範囲が広がれば画素を作り直す）、作業用の画素を透明へ戻す。 */
    void close() {
        int e = open;
        open = -1;
        if (e < 0 || !work.isRootAllocated()) return;
        int[] d = work.dirtyBounds();
        if (d == null) return;
        int x0 = Math.max(0, d[0]), y0 = Math.max(0, d[1]), x1 = Math.min(w, d[2]), y1 = Math.min(h, d[3]);
        if (x1 > x0 && y1 > y0) {
            int[] b = at[e];
            boolean empty = px[e] == null || b == null;
            int nx0 = empty ? x0 : Math.min(x0, b[0]), ny0 = empty ? y0 : Math.min(y0, b[1]);
            int nx1 = empty ? x1 : Math.max(x1, b[2]), ny1 = empty ? y1 : Math.max(y1, b[3]);
            if (empty || nx0 < b[0] || ny0 < b[1] || nx1 > b[2] || ny1 > b[3]) grow(e, nx0, ny0, nx1, ny1, empty);
            moveIn(px[e], at[e], work.root(), x0, y0, x1, y1);
        }
        work.clearDirty();
    }

    /**
     * 描き終えたフレームの終わり: 段の数を {@code n} に縮め（使わなくなった段の画素を放す）、全面のフレームで何も描かなかった段の画素も放す。
     */
    void finish(int n) {
        close();
        trim(n);
        for (int e = 0; e < count; e++) if (at[e] == null) release(e);
        // 空きの器は画面 1 枚分のバイトまで持ち越す（大きいものから放す）
        long cap = 4L * w * h, sum = 0;
        for (int i = 0; i < freeCount; i++) sum += area(free[i]);
        while (sum * 4 > cap && freeCount > 0) {
            int big = 0;
            for (int i = 1; i < freeCount; i++) if (area(free[i]) > area(free[big])) big = i;
            sum -= area(free[big]);
            free[big] = free[--freeCount];
            free[freeCount] = null;
        }
    }

    private void trim(int n) {
        for (int e = n; e < count; e++) release(e);
        count = Math.min(count, n);
    }

    /** 段 {@code e} の器を空きの列へ戻し、範囲を空にする。 */
    private void release(int e) {
        if (px[e] != null) {
            if (freeCount == free.length) free = Arrays.copyOf(free, freeCount * 2);
            free[freeCount++] = px[e];
        }
        px[e] = null;
        at[e] = null;
    }

    /** 空きの列から {@code nw × nh} を置ける最も小さな器（面積が {@link #SLACK} 倍まで）を取り出して透明にする。無ければ新しく作る。 */
    private Pixmap take(int nw, int nh) {
        long need = (long) nw * nh;
        int best = -1;
        for (int i = 0; i < freeCount; i++) {
            Pixmap f = free[i];
            if (f.width() < nw || f.height() < nh || area(f) > SLACK * need) continue;
            if (best < 0 || area(f) < area(free[best])) best = i;
        }
        if (best < 0) return new Pixmap(nw, nh);
        Pixmap f = free[best];
        free[best] = free[--freeCount];
        free[freeCount] = null;
        Arrays.fill(f.pixels(), 0);
        return f;
    }

    private static long area(Pixmap p) { return (long) p.width() * p.height(); }

    /** 描き終えなかったフレームの後: 作業用の画素を全面で透明へ戻す（段の画素は次のフレームが全面で描き直す）。 */
    void abandon() {
        open = -1;
        if (work.isRootAllocated()) Arrays.fill(work.root().pixels(), 0);
        work.dirty().reset();
    }

    /** 全て放す（層を保たなくなった）。 */
    void drop() {
        trim(0);
        Arrays.fill(free, 0, freeCount, null);
        freeCount = 0;
        open = -1;
    }

    /** 段 {@code e} の画素を、画面の画素 {@code dst} の矩形 {@code [x0, x1) × [y0, y1)} へ src-over で重ねる（段が無いか描いていなければ何もしない）。 */
    void composite(int e, Pixmap dst, int x0, int y0, int x1, int y1) {
        if (e >= count || px[e] == null || at[e] == null) return;
        int[] b = at[e];
        LayerComposite.segment(px[e], b[0], b[1], dst, Math.max(x0, b[0]), Math.max(y0, b[1]), Math.min(x1, b[2]), Math.min(y1, b[3]));
    }

    /** 持っている画素のバイト（段の画素・空きの器・作業用の画素。作業用のプールは画面と分け合うので数えない）。 */
    long bytes() {
        long n = work.isRootAllocated() ? 4L * w * h : 0L;
        for (int e = 0; e < count; e++) if (px[e] != null) n += 4L * area(px[e]);
        for (int i = 0; i < freeCount; i++) n += 4L * area(free[i]);
        return n;
    }

    /** 段の数（試験と計測）。 */
    int count() { return count; }

    /** 段 {@code e} の画素の画面の範囲（無ければ null。試験と計測）。 */
    int[] bounds(int e) { return e < count && px[e] != null && at[e] != null ? at[e].clone() : null; }

    // ---- 画素 ----

    /** 段 {@code e} の画素を範囲 {@code [x0, x1) × [y0, y1)} にする。前の範囲の画素は（{@code empty} でなければ）新しい器の同じ位置へ写す。 */
    private void grow(int e, int x0, int y0, int x1, int y1, boolean empty) {
        int nw = x1 - x0, nh = y1 - y0;
        Pixmap old = px[e];
        int[] ob = at[e];
        if (empty) release(e);
        Pixmap next = take(nw, nh);
        if (!empty) {
            int[] s = old.pixels(), d = next.pixels();
            int ow = old.width(), dw = next.width(), bw = ob[2] - ob[0];
            for (int y = ob[1]; y < ob[3]; y++) {
                System.arraycopy(s, (y - ob[1]) * ow, d, (y - y0) * dw + (ob[0] - x0), bw);
            }
            release(e);
        }
        px[e] = next;
        at[e] = new int[]{x0, y0, x1, y1};
    }

    /** 作業用の画素 {@code src}（画面の大きさ）の矩形のうち透明でない画素を、段の画素 {@code dst}（範囲 {@code b}）の同じ位置へ写す。 */
    private void moveIn(Pixmap dst, int[] b, Pixmap src, int x0, int y0, int x1, int y1) {
        int[] s = src.pixels(), d = dst.pixels();
        int dw = dst.width(), bx = b[0], by = b[1];
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int so = y * w, dov = (y - by) * dw - bx;
                for (int x = x0; x < x1; x++) {
                    int c = s[so + x];
                    if (c != 0) d[dov + x] = c;
                }
            }
        });
    }

    /** 段の画素 {@code pm}（範囲 {@code b}）のうち、描き直す範囲 {@code damage} のタイルと重なる所を透明にする。 */
    private static void clearTiles(Pixmap pm, int[] b, DamageRegion damage) {
        int[] p = pm.pixels();
        int pw = pm.width();
        int t = DamageRegion.TILE;
        int tx0 = Math.max(0, b[0] / t), ty0 = Math.max(0, b[1] / t);
        int tx1 = Math.min(damage.tilesX() - 1, (b[2] - 1) / t), ty1 = Math.min(damage.tilesY() - 1, (b[3] - 1) / t);
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                if (!damage.isTileDirty(tx, ty)) continue;
                int ax0 = Math.max(b[0], tx * t), ay0 = Math.max(b[1], ty * t);
                int ax1 = Math.min(b[2], (tx + 1) * t), ay1 = Math.min(b[3], (ty + 1) * t);
                for (int y = ay0; y < ay1; y++) Arrays.fill(p, (y - b[1]) * pw + (ax0 - b[0]), (y - b[1]) * pw + (ax1 - b[0]), 0);
            }
        }
    }
}
