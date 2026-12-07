package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Arrays;

/**
 * 保つ層の段の画素（M3g-5 ①②。計画書 §1.20 決定 CI〜CM・§3.5d）: 段（保つ層の間の描画順の区間。画面の座標）ごとに、疎なタイルの面
 * {@link TileSurface} を持つ。段へは画面の画素（{@link #work}）の描き直すタイルへ描き、段を出るときに描いたタイルを面へ詰めて透明へ戻す
 * （{@link #close}）。画面の描き直すタイルは走査の後に段と層を重ね直す範囲の中なので、走査の間は作業用の画素に使える（フレームの頭で透明にする。
 * 以前は画面と同じ大きさの作業用の画素をもう 1 枚持った）。
 *
 * <p><b>タイルで併合する</b>（Layer Squashing。決定 CM ②）: 段 {@code e} のタイルは、その下の保つ層の動く範囲（{@link #envelope}。補間の全部の
 * 時刻の画面の範囲を覆う値）がどれもタイルに掛からなければ、掛かる層の直上の段（無ければ最初の段）のタイルへ src-over で重ねて持つ。重ねる順は
 * 描く順のままで、間の層はそのタイルに画素を置かないので、重ねた絵は分けて持った絵と同じ（丸めの差を除く）。止まった中身はほとんど 1 つの段に
 * 集まり、同じタイルを段ごとに持たない。動く範囲が前のフレームと違えば、保つ層の描画器が全面で描き直す。</p>
 *
 * <p>差分のフレームは、描き直す範囲のタイルを全ての段から消し（{@link #begin}）、作業用の画素の同じタイルだけを詰める（範囲はタイルの境界まで
 * 広げた外接矩形なので、範囲の中のタイルは全部を描き直している）。全面のフレームは全てのタイルを消して描いたタイルを詰める。</p>
 *
 * <p>以前は段ごとに描いた範囲の大きさの 1 枚の画素（器）を持ち、空きの器を使い回した（900×600 の animation_test で段 25 枚 7.4 MB）。</p>
 *
 * <p>描画は 1 スレッドで、スレッドセーフではない。</p>
 */
final class RetainedSegments {
    private final int w, h;
    /** 段へ描く画素（画面。走査の間、描き直すタイルは段の間で透明で、描いた範囲は空）。 */
    final CpuRaster work;
    private final TileSurface.Pool pool;
    private TileSurface[] segs = new TileSurface[4];
    private int count;
    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素 {@code {x0, y0, x1, y1}}。null ならどこにも掛からない）。 */
    private int[][] envelopes = new int[4][];
    /** 作業用の画素に描いている段（無ければ -1）。 */
    private int open = -1;
    /** このフレームは全面を描く。差分なら描き直す範囲（{@link #begin} で受け取る）。 */
    private boolean full;
    private DamageRegion damage;
    /** 併合を止める（比較の基準。{@code SoftwareRenderBackend#squash}）。 */
    boolean squash = true;

    RetainedSegments(CpuRaster screen, TileSurface.Pool tiles) {
        this.w = screen.width();
        this.h = screen.height();
        this.work = screen;
        this.pool = tiles;
    }

    /**
     * フレームの頭（走査の前）: 全面なら全ての段のタイルを消して画面を透明にし、差分なら描き直す範囲 {@code damage}（画面の座標のタイル）を全ての
     * 段と画面から消す。
     */
    void begin(boolean full, DamageRegion damage) {
        this.full = full;
        this.damage = damage;
        // 前の走査が並びの変化で段を閉じずに終わった（同じフレームを全面で描き直す）: 描いた分を捨てる
        if (open >= 0) work.clearDirty();
        open = -1;
        work.dirty().reset();
        if (full) work.clearAll(0);
        else if (!damage.isEmpty()) work.clearTiles(damage, 0);
        for (int e = 0; e < count; e++) {
            if (full) segs[e].clearAll();
            else segs[e].clearTiles(damage);
        }
    }

    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素。null ならどこにも掛からない）。段を閉じる前に知らせる。 */
    void envelope(int m, int[] env) {
        if (m >= envelopes.length) envelopes = Arrays.copyOf(envelopes, Math.max(m + 1, envelopes.length * 2));
        envelopes[m] = env;
    }

    /** 段 {@code e} へ描き始める（前に描いていた段があれば閉じる）。描く先は {@link #work}。 */
    CpuRaster open(int e) {
        if (open == e) return work;
        close();
        while (count <= e) {
            if (count == segs.length) segs = Arrays.copyOf(segs, count * 2);
            if (segs[count] == null) segs[count] = new TileSurface(w, h, pool);
            count++;
        }
        open = e;
        return work;
    }

    /** 描いている段を閉じる: 作業用の画素に描いたタイルを段の面へ詰め（動く範囲の掛からないタイルは下の段へ重ね）、作業用の画素を透明へ戻す。 */
    void close() {
        int e = open;
        open = -1;
        if (e < 0 || !work.isRootAllocated()) return;
        int[] d = work.dirtyBounds();
        if (d == null) return;
        int x0 = Math.max(0, d[0]), y0 = Math.max(0, d[1]), x1 = Math.min(w, d[2]), y1 = Math.min(h, d[3]);
        if (x1 > x0 && y1 > y0) {
            int[] src = work.root().pixels();
            for (int ty = y0 >> TileSurface.SHIFT, tye = (y1 - 1) >> TileSurface.SHIFT; ty <= tye; ty++) {
                for (int tx = x0 >> TileSurface.SHIFT, txe = (x1 - 1) >> TileSurface.SHIFT; tx <= txe; tx++) {
                    if (!full && !damage.isTileDirty(tx, ty)) continue; // 範囲の外は描いていない（前のまま）
                    int j = squash ? lowest(e, tx, ty) : e;
                    if (j == e) segs[e].put(tx, ty, src, w);
                    else segs[j].over(tx, ty, src, w);
                }
            }
        }
        work.clearDirty();
    }

    /** 段 {@code e} のタイル {@code (tx, ty)} を持つ段: 下の保つ層の動く範囲がタイルに掛からない間、下の段へ下りる。 */
    private int lowest(int e, int tx, int ty) {
        int ax0 = tx << TileSurface.SHIFT, ay0 = ty << TileSurface.SHIFT, ax1 = ax0 + TileSurface.SIZE, ay1 = ay0 + TileSurface.SIZE;
        int j = e;
        while (j > 0) {
            int[] b = envelopes[j - 1];
            if (b != null && b[2] > ax0 && b[0] < ax1 && b[3] > ay0 && b[1] < ay1) break;
            j--;
        }
        return j;
    }

    /**
     * 重ねた後: 層の動く範囲 {@code moving} が掛からないタイルを全ての段から放す（画面がそのタイルの絵を持つ。描き直すまで重ね直さない）。
     * {@code damage} が null なら全てのタイル、そうでなければこのフレームに描き直したタイルだけを見る（他は前のフレームで放してある）。
     */
    void dropStill(DamageRegion moving, DamageRegion damage) {
        if (damage != null && damage.isEmpty()) return;
        int cols = (w + TileSurface.SIZE - 1) >> TileSurface.SHIFT, rows = (h + TileSurface.SIZE - 1) >> TileSurface.SHIFT;
        int tx0 = damage != null ? damage.x0() >> TileSurface.SHIFT : 0, ty0 = damage != null ? damage.y0() >> TileSurface.SHIFT : 0;
        int tx1 = damage != null ? (damage.x1() - 1) >> TileSurface.SHIFT : cols - 1, ty1 = damage != null ? (damage.y1() - 1) >> TileSurface.SHIFT : rows - 1;
        for (int ty = ty0; ty <= ty1; ty++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                if (moving.isTileDirty(tx, ty) || (damage != null && !damage.isTileDirty(tx, ty))) continue;
                for (int e = 0; e < count; e++) segs[e].clearTile(tx, ty);
            }
        }
    }

    /** 描き終えたフレームの終わり: 段の数を {@code n} に縮める（使わなくなった段のタイルを空きへ返す）。 */
    void finish(int n) {
        close();
        trim(n);
    }

    private void trim(int n) {
        for (int e = n; e < count; e++) segs[e].clearAll();
        count = Math.min(count, n);
    }

    /** 描き終えなかったフレームの後（段と画面は次のフレームが全面で描き直す）。 */
    void abandon() {
        open = -1;
        work.dirty().reset();
    }

    /** 全て放す（層を保たなくなった）。 */
    void drop() {
        trim(0);
        Arrays.fill(segs, null);
        Arrays.fill(envelopes, null);
        open = -1;
    }

    /** 段 {@code e} の画素を、画面の画素 {@code dst} の矩形 {@code [x0, x1) × [y0, y1)} へ src-over で重ねる（段が無ければ何もしない）。 */
    void composite(int e, Pixmap dst, int x0, int y0, int x1, int y1) {
        if (e < count) segs[e].composite(dst, x0, y0, x1, y1);
    }

    /** 持っている画素のバイト（段のタイル。描く先は画面、空きのタイルは保つ層と分け合うので数えない）。 */
    long bytes() {
        long n = 0L;
        for (int e = 0; e < count; e++) n += segs[e].bytes();
        return n;
    }

    /** 段の数（試験と計測）。 */
    int count() { return count; }

    /** 段 {@code e} のタイルの面（試験と計測）。 */
    TileSurface surface(int e) { return segs[e]; }
}
