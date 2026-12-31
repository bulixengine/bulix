package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;

import java.util.Arrays;

/**
 * 1 フレームで塗り直す範囲（デバイス画素）と、その範囲が掛かる 64×64 タイルのビット列。
 *
 * <p>差分描画（{@code SoftwareRenderBackend}）は、変更のあった項目の旧範囲と新範囲をここへ足し、
 * {@link #seal()} の後に {@link #isTileDirty(int, int)} が真のタイルだけを {@code clearColor} で塗り直す。
 * 描画側のクリップは {@link #x0()}〜{@link #y1()} の外接矩形で、タイル単位の塗り直し範囲はその上位集合になる
 * （外接矩形の中の全タイルを {@link #seal()} が印付けるので、矩形内を描いても二重塗りにはならない）。</p>
 *
 * <p>スレッドセーフではない（描画は 1 スレッド）。</p>
 */
public final class DamageRegion {
    public static final int TILE = 64;

    private int width, height, tilesX, tilesY;
    /** タイルごとの汚れ（bit = ty * tilesX + tx）。 */
    private long[] tiles = new long[0];
    private int x0, y0, x1, y1;
    /** 足した範囲をタイルへ広げた塊（{@link #sealBlocks}。BX-313K）・塊に分けたか・塊を描く回の間に退けた外接矩形。 */
    private final ScissorSet blocks = new ScissorSet();
    private boolean split, bounded;
    private int sx0, sy0, sx1, sy1;

    public DamageRegion() {
        reset(0, 0);
    }

    /** 描画先の大きさを設定して空にする。 */
    public void reset(int width, int height) {
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        this.tilesX = (this.width + TILE - 1) / TILE;
        this.tilesY = (this.height + TILE - 1) / TILE;
        int words = (tilesX * tilesY + 63) >>> 6;
        if (tiles.length != words) tiles = new long[words];
        else Arrays.fill(tiles, 0L);
        x0 = y0 = Integer.MAX_VALUE;
        x1 = y1 = Integer.MIN_VALUE;
        blocks.reset(this.width, this.height);
        split = bounded = false;
    }

    /** 描画先の外へは広げずに範囲を足す（空の範囲は無視する）。 */
    public void add(int ax0, int ay0, int ax1, int ay1) {
        ax0 = Math.max(0, ax0);
        ay0 = Math.max(0, ay0);
        ax1 = Math.min(width, ax1);
        ay1 = Math.min(height, ay1);
        if (ax1 <= ax0 || ay1 <= ay0) return;
        if (ax0 < x0) x0 = ax0;
        if (ay0 < y0) y0 = ay0;
        if (ax1 > x1) x1 = ax1;
        if (ay1 > y1) y1 = ay1;
        int tx0 = ax0 / TILE, tx1 = (ax1 - 1) / TILE;
        int ty0 = ay0 / TILE, ty1 = (ay1 - 1) / TILE;
        blocks.add(tx0 * TILE, ty0 * TILE, (tx1 + 1) * TILE, (ty1 + 1) * TILE);
        for (int ty = ty0; ty <= ty1; ty++) {
            int row = ty * tilesX;
            for (int tx = tx0; tx <= tx1; tx++) {
                int bit = row + tx;
                tiles[bit >>> 6] |= 1L << (bit & 63);
            }
        }
    }

    /**
     * 外接矩形をタイルの境界まで広げ、その中のタイルをすべて汚れとして印付ける。描画クリップもこの広げた矩形にするので、
     * 矩形の中に「汚れていないタイル」が残らない（残すと、そのタイルの前フレームの絵の上へ二重に描いてしまう）。
     * タイルの端は矩形の外へはみ出すため、広げた矩形の外の画素も消える。描画側は必ずこの矩形を塗り直すこと。
     */
    public void seal() {
        if (isEmpty()) return;
        int tx0 = x0 / TILE, tx1 = (x1 - 1) / TILE;
        int ty0 = y0 / TILE, ty1 = (y1 - 1) / TILE;
        x0 = tx0 * TILE;
        y0 = ty0 * TILE;
        x1 = Math.min(width, (tx1 + 1) * TILE);
        y1 = Math.min(height, (ty1 + 1) * TILE);
        for (int ty = ty0; ty <= ty1; ty++) {
            int row = ty * tilesX;
            for (int tx = tx0; tx <= tx1; tx++) {
                int bit = row + tx;
                tiles[bit >>> 6] |= 1L << (bit & 63);
            }
        }
    }

    /**
     * {@link #seal} の代わりに、範囲を汚れたタイルの塊（{@link ScissorSet}: タイルの境界にそろい、互いに重ならない {@link ScissorSet#MAX} 個まで）に
     * 分けて描くなら塊のタイルだけを印付けて真を返す（BX-313K。外接矩形はタイルの境界まで広げる）。塊が 1 つか、塊の面積が外接矩形の半分を超える
     * （分けても描く画素がさほど減らず、走査の回が増える）なら {@link #seal} して偽を返す。散った小さな範囲を外接矩形 1 つで描くと、間の止まった
     * 画素まで描き直していた（showcase のホバーの 2 つのボタンで 12 万画素）。
     */
    public boolean sealBlocks() {
        if (isEmpty()) return false;
        seal(); // 外接矩形をタイルの境界へ広げる（印は塊のときに付け直す）
        long box = (long) (x1 - x0) * (y1 - y0);
        blocks.joinAligned();
        if (blocks.size() < 2 || blocks.area() * 2 > box) return false;
        Arrays.fill(tiles, 0L);
        for (int k = 0; k < blocks.size(); k++) {
            for (int ty = blocks.y0(k) / TILE, ty1 = (blocks.y1(k) - 1) / TILE; ty <= ty1; ty++) {
                for (int tx = blocks.x0(k) / TILE, tx1 = (blocks.x1(k) - 1) / TILE; tx <= tx1; tx++) {
                    int bit = ty * tilesX + tx;
                    tiles[bit >>> 6] |= 1L << (bit & 63);
                }
            }
        }
        split = true;
        return true;
    }

    /** {@link #sealBlocks} が分けた塊の数（分けていなければ 1）。 */
    public int blockCount() { return split ? blocks.size() : 1; }

    /** 塗り直す画素の数（分けたなら塊の和、そうでなければ外接矩形）。 */
    public long paintedArea() {
        if (isEmpty()) return 0L;
        return split ? blocks.area() : (long) (x1 - x0) * (y1 - y0);
    }

    /** {@link #sealBlocks} が分けた {@code k} 番目の塊の辺（デバイス画素）。 */
    public int blockX0(int k) { return blocks.x0(k); }

    public int blockY0(int k) { return blocks.y0(k); }

    public int blockX1(int k) { return blocks.x1(k); }

    public int blockY1(int k) { return blocks.y1(k); }

    /**
     * 塗りを収める矩形（{@link #x0} ほか）を、分けた {@code k} 番目の塊にする（項目をその塊へ描く間）。{@link #unbound} で外接矩形に戻す。
     */
    public void bound(int k) {
        if (!bounded) {
            sx0 = x0;
            sy0 = y0;
            sx1 = x1;
            sy1 = y1;
            bounded = true;
        }
        x0 = blocks.x0(k);
        y0 = blocks.y0(k);
        x1 = blocks.x1(k);
        y1 = blocks.y1(k);
    }

    /** {@link #bound} の前の外接矩形に戻す（範囲を分けて描き終えた）。 */
    public void unbound() {
        if (!bounded) return;
        x0 = sx0;
        y0 = sy0;
        x1 = sx1;
        y1 = sy1;
        bounded = false;
    }

    public boolean isEmpty() {
        return x1 <= x0 || y1 <= y0;
    }

    public int x0() { return x0; }
    public int y0() { return y0; }
    public int x1() { return x1; }
    public int y1() { return y1; }

    /** 外接矩形（空なら null）。 */
    int[] bounds() {
        return isEmpty() ? null : new int[]{x0, y0, x1, y1};
    }

    boolean intersects(int ax0, int ay0, int ax1, int ay1) {
        return !isEmpty() && ax1 > x0 && ax0 < x1 && ay1 > y0 && ay0 < y1;
    }

    /** {@code [ax0,ax1) × [ay0,ay1)} が塗り直す範囲（塊に分けたなら塊のタイル）に完全に入るか（差分描画を続けてよいかの判定）。 */
    boolean covers(int ax0, int ay0, int ax1, int ay1) {
        if (isEmpty() || ax0 < x0 || ay0 < y0 || ax1 > x1 || ay1 > y1) return false;
        if (!split || ax1 <= ax0 || ay1 <= ay0) return true;
        for (int ty = ay0 / TILE, ty1 = (ay1 - 1) / TILE; ty <= ty1; ty++) {
            for (int tx = ax0 / TILE, tx1 = (ax1 - 1) / TILE; tx <= tx1; tx++) if (!isTileDirty(tx, ty)) return false;
        }
        return true;
    }

    public boolean isTileDirty(int tx, int ty) {
        if (tx < 0 || ty < 0 || tx >= tilesX || ty >= tilesY) return false;
        int bit = ty * tilesX + tx;
        return (tiles[bit >>> 6] & (1L << (bit & 63))) != 0L;
    }

    /**
     * 汚れたタイル（行ごとに続くタイルをまとめた {@code {x, y, 幅, 高さ}} の列。BX-313K）を {@code out} へ入るだけ書き、列の長さを返す（
     * {@code out} より長ければ、その長さの配列で呼び直す）。
     */
    public int dirtyTileRects(int[] out) {
        int n = 0;
        for (int ty = 0; ty < tilesY; ty++) {
            for (int tx = 0; tx < tilesX; tx++) {
                if (!isTileDirty(tx, ty)) continue;
                int run = tx;
                while (tx + 1 < tilesX && isTileDirty(tx + 1, ty)) tx++;
                if (n + 4 <= out.length) {
                    out[n] = run * TILE;
                    out[n + 1] = ty * TILE;
                    out[n + 2] = (tx + 1 - run) * TILE;
                    out[n + 3] = TILE;
                }
                n += 4;
            }
        }
        return n;
    }

    /** 汚れているタイルの数（診断・テスト用）。 */
    int dirtyTileCount() {
        int n = 0;
        for (long word : tiles) n += Long.bitCount(word);
        return n;
    }

    public int tilesX() { return tilesX; }

    public int tilesY() { return tilesY; }
}
