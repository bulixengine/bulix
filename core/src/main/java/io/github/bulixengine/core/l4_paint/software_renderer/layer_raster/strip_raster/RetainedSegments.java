package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DamageRegion;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileSurface;
import java.util.Arrays;

/**
 * 保つ層の段の画素（BX-301 ①②。計画書 §1.20 決定 CI〜CM・§3.5d）: 段（保つ層の間の描画順の区間。画面の座標）ごとに、疎なタイルの面
 * {@link TileSurface} を持つ。段へは画面（描画器の根の画素）の描き直すタイルへ直に描き、段を出るときに描いたタイルを面へ詰めて透明へ戻す
 * （{@link #close}）。画面の描き直すタイルは走査の後に段と層を重ね直す範囲の中なので、走査の間は描く先に使える（フレームの頭で透明にする。
 * 段のための作業用の画素は持たない。BX-301 までは画面への参照を作業用の画素 {@code work} として持ち、その前は画面と同じ大きさの画素をもう 1 枚
 * 持った）。重ねるのは {@code TileCompositor}（段の面を {@link #surface} で渡す）。
 *
 * <p><b>タイルで併合する</b>（Layer Squashing。決定 CM ②）: 段 {@code e} のタイルは、その下の保つ層の動く範囲（{@link #envelope}。補間の全部の
 * 時刻の画面の範囲を覆う値）がどれもタイルに掛からなければ、掛かる層の直上の段（無ければ最初の段）のタイルとして持つ: 段を閉じても画面に残し、
 * 次の段も同じ画素の上へ続けて描く（{@link #close(int)}）。間の層はそのタイルに画素を置かないので、併合した絵は段を分けずに描いた絵と画素まで
 * 同じ（BX-313F。以前は段ごとに透明の上へ描いてから src-over で重ね、丸めが併合の形〈層の出入り〉で変わった）。止まった中身はほとんど 1 つの段に
 * 集まり、同じタイルを段ごとに持たない。動く範囲が前のフレームと違えば、保つ層の描画器が全面で描き直す。</p>
 *
 * <p>差分のフレームは、描き直す範囲のタイルを全ての段から消し（{@link #begin}）、作業用の画素の同じタイルだけを詰める（範囲はタイルの境界まで
 * 広げた外接矩形なので、範囲の中のタイルは全部を描き直している）。全面のフレームは全てのタイルを消して描いたタイルを詰める。</p>
 *
 * <p>以前は段ごとに描いた範囲の大きさの 1 枚の画素（器）を持ち、空きの器を使い回した（900×600 の animation_test で段 25 枚 7.4 MB）。</p>
 *
 * <p>描画は 1 スレッドで、スレッドセーフではない。</p>
 */
public final class RetainedSegments {
    private final int w, h;
    /** 段へ描く先（画面。走査の間、描き直すタイルは段の間で透明で、描いた範囲は空）。 */
    private final CpuRaster screen;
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

    public boolean squash() { return squash; }

    public void squash(boolean v) { squash = v; }

    public RetainedSegments(CpuRaster screen, TileSurface.Pool tiles) {
        this.w = screen.width();
        this.h = screen.height();
        this.screen = screen;
        this.pool = tiles;
    }

    /**
     * フレームの頭（走査の前）: 全面なら全ての段のタイルを消して画面を透明にし、差分なら描き直す範囲 {@code damage}（画面の座標のタイル）を全ての
     * 段と画面から消す。
     */
    public void begin(boolean full, DamageRegion damage) {
        this.full = full;
        this.damage = damage;
        // 前の走査が並びの変化で段を閉じずに終わった（同じフレームを描き直す）: 描いた分は前の範囲のタイルの中で、今の範囲（前の範囲に足した
        // もの）のタイルが覆うので下で消える。描いた範囲の外接矩形で消すと、範囲を塊に分けたフレームでは塊の間の前のフレームの絵まで消す（BX-313K）
        open = -1;
        screen.dirty().reset();
        if (full) screen.clearAll(0);
        else if (!damage.isEmpty()) screen.clearTiles(damage, 0);
        for (int e = 0; e < count; e++) {
            if (full) segs[e].clearAll();
            else segs[e].clearTiles(damage);
        }
    }

    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素。null ならどこにも掛からない）。段を閉じる前に知らせる。 */
    public void envelope(int m, int[] env) {
        if (m >= envelopes.length) envelopes = Arrays.copyOf(envelopes, Math.max(m + 1, envelopes.length * 2));
        envelopes[m] = env;
    }

    /** 段 {@code e} へ描き始める（前に描いていた段があれば閉じる）。描く先は画面。 */
    public CpuRaster open(int e) {
        if (open == e) return screen;
        close(e);
        while (count <= e) {
            if (count == segs.length) segs = Arrays.copyOf(segs, count * 2);
            if (segs[count] == null) segs[count] = new TileSurface(w, h, pool);
            count++;
        }
        open = e;
        return screen;
    }

    /** 描いている段を閉じる（全てのタイルを詰める。{@link #close(int)}）。 */
    public void close() {
        close(-1);
    }

    /**
     * 描いている段を閉じて段 {@code next}（無ければ負）へ移る: 作業用の画素に描いたタイルを、動く範囲の掛からない間は下の段のものとして
     * 画面に残し（次の段もその上へ続けて描く）、間の層の動く範囲が掛かるタイルだけをそのタイルを持つ段の面へ詰めて透明へ戻す。併合した段は描く順に
     * 続けて描いた 1 つの絵なので、段を分けずに描いた絵と画素まで同じ（層の出入りで併合の形が変わっても、動く範囲の外のタイルの絵は変わらない。
     * 以前は段ごとに透明の上へ描いてから下の段へ重ね、丸めが併合の形で変わった）。
     */
    private void close(int next) {
        int e = open;
        open = -1;
        if (e < 0 || !screen.isRootAllocated()) return;
        int[] d = screen.dirtyBounds();
        if (d == null) return;
        int x0 = Math.max(0, d[0]), y0 = Math.max(0, d[1]), x1 = Math.min(w, d[2]), y1 = Math.min(h, d[3]);
        int kx0 = Integer.MAX_VALUE, ky0 = Integer.MAX_VALUE, kx1 = Integer.MIN_VALUE, ky1 = Integer.MIN_VALUE;
        if (x1 > x0 && y1 > y0) {
            int[] src = screen.root().pixels();
            for (int ty = y0 >> TileSurface.SHIFT, tye = (y1 - 1) >> TileSurface.SHIFT; ty <= tye; ty++) {
                for (int tx = x0 >> TileSurface.SHIFT, txe = (x1 - 1) >> TileSurface.SHIFT; tx <= txe; tx++) {
                    if (!full && !damage.isTileDirty(tx, ty)) continue; // 範囲の外は描いていない（前のまま）
                    int ax0 = tx << TileSurface.SHIFT, ay0 = ty << TileSurface.SHIFT;
                    int ax1 = Math.min(w, ax0 + TileSurface.SIZE), ay1 = Math.min(h, ay0 + TileSurface.SIZE);
                    if (squash && next > e && !covered(e, next, ax0, ay0, ax1, ay1)) { // 次の段も同じ段のタイルへ続けて描く
                        kx0 = Math.min(kx0, ax0);
                        ky0 = Math.min(ky0, ay0);
                        kx1 = Math.max(kx1, ax1);
                        ky1 = Math.max(ky1, ay1);
                        continue;
                    }
                    segs[squash ? lowest(e, tx, ty) : e].put(tx, ty, src, w);
                    for (int y = ay0; y < ay1; y++) Arrays.fill(src, y * w + ax0, y * w + ax1, 0);
                }
            }
        }
        screen.dirty().reset();
        if (kx1 > kx0) screen.dirty().add(kx0, ky0, kx1, ky1);
    }

    /** 段 {@code e} と段 {@code next} の間の層の動く範囲のどれかが {@code [x0, x1) × [y0, y1)} に掛かるか。 */
    private boolean covered(int e, int next, int x0, int y0, int x1, int y1) {
        for (int m = e; m < next && m < envelopes.length; m++) {
            int[] b = envelopes[m];
            if (b != null && b[2] > x0 && b[0] < x1 && b[3] > y0 && b[1] < y1) return true;
        }
        return false;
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
    public void dropStill(DamageRegion moving, DamageRegion damage) {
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
    public void finish(int n) {
        close();
        trim(n);
    }

    private void trim(int n) {
        for (int e = n; e < count; e++) segs[e].clearAll();
        count = Math.min(count, n);
    }

    /** 描き終えなかったフレームの後（段と画面は次のフレームが全面で描き直す）。 */
    public void abandon() {
        open = -1;
        screen.dirty().reset();
    }

    /** 全て放す（層を保たなくなった）。 */
    public void drop() {
        trim(0);
        Arrays.fill(segs, null);
        Arrays.fill(envelopes, null);
        open = -1;
    }

    /** 持っている画素のバイト（段のタイル。描く先は画面、空きのタイルは保つ層と分け合うので数えない）。 */
    public long bytes() {
        long n = 0L;
        for (int e = 0; e < count; e++) n += segs[e].bytes();
        return n;
    }

    /** 段の数（試験と計測）。 */
    int count() { return count; }

    /** 段 {@code e} のタイルの面（無ければ null。合成と試験）。 */
    public TileSurface surface(int e) { return e < count ? segs[e] : null; }
}
