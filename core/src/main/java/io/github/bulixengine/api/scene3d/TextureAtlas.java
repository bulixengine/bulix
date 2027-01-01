package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.material.Texture;
import org.jetbrains.annotations.ApiStatus;

/**
 * 同じ大きさの正方形の絵を 1 枚の画像へ並べる（1 つの材質・1 回の描画で、面ごとに違う絵を使う）。絵の周りには縁の画素を伸ばして置くので、
 * 補間しても隣の絵の色はにじまない。
 *
 * <p>{@link #add} が返す番号と {@link #u}・{@link #v} で頂点の {@code uv} を決め、{@link #createTexture} で画像にする。1 つの絵を面の中で
 * 繰り返すことはできない（面を分ける）。遠くの絵のちらつきを防ぐには、縮小した画像の数（{@code mipmapLevels}）を渡して作る。画像にした後に絵を
 * 替えるには {@link #update}。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class TextureAtlas {
    private static final int MAX_SIZE = 4096;

    /** 絵の周りに伸ばす画素の数（縮めた画像の最後の段で 1）。 */
    private final int pad;
    private final int tileSize, capacity, mipmapLevels, columns, rows, width, height;
    private final int[] argb;
    private int count;

    /**
     * @param tileSize 絵の 1 辺の画素の数
     * @param capacity 入れられる絵の数
     * @throws IllegalArgumentException 画像が 4096 × 4096 に収まらない
     */
    public TextureAtlas(int tileSize, int capacity) { this(tileSize, capacity, 0); }

    /**
     * 縮小した画像を {@code mipmapLevels} 枚まで付ける（{@link Texture#withMipmaps}）。縮めても隣の絵の色が混ざらないよう、絵の周りに
     * {@code 2^mipmapLevels} 画素ずつ伸ばす（16 画素の絵なら 4 枚で、絵 1 つに 48 画素四方が要る。2〜3 枚で足りることが多い）。
     *
     * @throws IllegalArgumentException 画像が 4096 × 4096 に収まらない・{@code tileSize} が {@code 2^mipmapLevels} で割り切れない
     */
    @ApiStatus.AvailableSince("2.0")
    public TextureAtlas(int tileSize, int capacity, int mipmapLevels) {
        if (tileSize < 1 || tileSize > MAX_SIZE || capacity < 1 || capacity > MAX_SIZE * MAX_SIZE) {
            throw new IllegalArgumentException(capacity + " tiles of " + tileSize);
        }
        if (mipmapLevels < 0 || mipmapLevels > 12 || tileSize % (1 << mipmapLevels) != 0) {
            throw new IllegalArgumentException("tiles of " + tileSize + " with " + mipmapLevels + " mipmap levels");
        }
        this.mipmapLevels = mipmapLevels;
        this.pad = 1 << mipmapLevels;
        this.tileSize = tileSize;
        this.capacity = capacity;
        this.columns = (int) Math.ceil(Math.sqrt(capacity));
        this.rows = (capacity + columns - 1) / columns;
        int cell = tileSize + 2 * pad;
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
        if (count == capacity) throw new IllegalStateException("full: " + capacity);
        put(count, padded(tile));
        return count++;
    }

    /**
     * 絵 {@code tile} を {@code argb} に替え、この表から作った画像 {@code texture}（{@link #createTexture} か、その {@link Texture#withFilter}）の
     * 同じ所も書き換える（動く絵。{@link Texture#update} と違い、周りに伸ばした縁も合わせる）。
     */
    @ApiStatus.AvailableSince("2.0")
    public void update(Texture texture, int tile, int[] argb) {
        check(tile);
        if (texture.getWidth() != width || texture.getHeight() != height) throw new IllegalArgumentException("別の表の画像");
        int[] cell = padded(argb);
        int size = tileSize + 2 * pad;
        texture.update(left(tile) - pad, top(tile) - pad, size, size, cell); // 捨てた画像なら、何も変えずに投げる
        put(tile, cell);
    }

    /** 絵 {@code tile} に、縁の画素を周りへ伸ばしたもの。 */
    private int[] padded(int[] tile) {
        if (tile.length != tileSize * tileSize) throw new IllegalArgumentException("tile: " + tile.length + " pixels");
        int size = tileSize + 2 * pad;
        int[] out = new int[size * size];
        for (int y = 0, i = 0; y < size; y++) {
            int row = Math.clamp(y - pad, 0, tileSize - 1) * tileSize;
            for (int x = 0; x < size; x++, i++) out[i] = tile[row + Math.clamp(x - pad, 0, tileSize - 1)];
        }
        return out;
    }

    private void put(int tile, int[] cell) {
        int size = tileSize + 2 * pad;
        for (int y = 0; y < size; y++) System.arraycopy(cell, y * size, argb, (top(tile) - pad + y) * width + left(tile) - pad, size);
    }

    private int left(int tile) { return tile % columns * (tileSize + 2 * pad) + pad; }

    private int top(int tile) { return tile / columns * (tileSize + 2 * pad) + pad; }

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
    public Texture createTexture(Scene scene) {
        Texture plain = scene.createTexture(width, height, argb), out = plain.withMipmaps(mipmapLevels);
        if (out != plain) plain.dispose();
        return out;
    }
}
