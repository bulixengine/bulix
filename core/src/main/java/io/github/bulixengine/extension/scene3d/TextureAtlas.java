package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * 同じ大きさの正方形の絵を 1 枚の画像へ並べる（1 つの材質・1 回の描画で、面ごとに違う絵を使う）。絵の周りには縁の画素を 1 つ伸ばして置くので、
 * 補間しても隣の絵の色はにじまない。
 *
 * <p>{@link #add} が返す番号と {@link #u}・{@link #v} で頂点の {@code uv} を決め、{@link #createTexture} で画像にする。1 つの絵を面の中で
 * 繰り返すことはできない（面を分ける）。縮小のための画像は作らないので、遠くの絵はちらつくことがある。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class TextureAtlas {
    private static final int PAD = 1, MAX_SIZE = 4096;

    private final int tileSize, capacity, columns, rows, width, height;
    private final int[] argb;
    private int count;

    /**
     * @param tileSize 絵の 1 辺の画素の数
     * @param capacity 入れられる絵の数
     * @throws IllegalArgumentException 画像が 4096 × 4096 に収まらない
     */
    public TextureAtlas(int tileSize, int capacity) {
        if (tileSize < 1 || tileSize > MAX_SIZE || capacity < 1 || capacity > MAX_SIZE * MAX_SIZE) {
            throw new IllegalArgumentException(capacity + " tiles of " + tileSize);
        }
        this.tileSize = tileSize;
        this.capacity = capacity;
        this.columns = (int) Math.ceil(Math.sqrt(capacity));
        this.rows = (capacity + columns - 1) / columns;
        int cell = tileSize + 2 * PAD;
        this.width = columns * cell;
        this.height = rows * cell;
        if (width > MAX_SIZE) throw new IllegalArgumentException(capacity + " tiles of " + tileSize + " need " + width + "x" + height);
        this.argb = new int[width * height];
    }

    /**
     * 絵（非事前乗算の ARGB。左上から行ごと）を足し、番号を返す。
     *
     * @throws IllegalStateException もう入らない
     */
    public int add(int[] tile) {
        if (tile.length != tileSize * tileSize) throw new IllegalArgumentException("tile: " + tile.length + " pixels");
        if (count == capacity) throw new IllegalStateException("full: " + capacity);
        int x0 = left(count), y0 = top(count);
        for (int y = -PAD; y < tileSize + PAD; y++) {
            int row = Math.clamp(y, 0, tileSize - 1) * tileSize;
            for (int x = -PAD; x < tileSize + PAD; x++) argb[(y0 + y) * width + x0 + x] = tile[row + Math.clamp(x, 0, tileSize - 1)];
        }
        return count++;
    }

    private int left(int tile) { return tile % columns * (tileSize + 2 * PAD) + PAD; }

    private int top(int tile) { return tile / columns * (tileSize + 2 * PAD) + PAD; }

    /** 絵の数。 */
    public int getCount() { return count; }

    /** 絵 {@code tile} の中の横の位置 {@code x}（0 = 左端、1 = 右端）の、画像全体での u。 */
    public float u(int tile, double x) {
        check(tile);
        return (float) ((left(tile) + x * tileSize) / width);
    }

    /** 絵 {@code tile} の中の縦の位置 {@code y}（0 = 上端、1 = 下端）の、画像全体での v。 */
    public float v(int tile, double y) {
        check(tile);
        return (float) ((top(tile) + y * tileSize) / height);
    }

    private void check(int tile) {
        if (tile < 0 || tile >= count) throw new IndexOutOfBoundsException(tile);
    }

    /** 今までに足した絵の画像を作る。 */
    public Texture createTexture(Scene scene) { return scene.createTexture(width, height, argb); }
}
