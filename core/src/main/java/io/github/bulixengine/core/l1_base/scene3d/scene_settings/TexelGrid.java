package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 画像の 1 段の画素（非事前乗算の sRGB の ARGB。行優先・先頭の行が上）。変えない。書き換えた物（{@link #with}）は、触れなかった升目
 * （{@value #TILE} 画素四方）の配列を前の物と分け合うので、作る費用は書き換えた範囲に比例し、どの升目が替わったかは配列の実体で分かる
 * （{@link #sameTile}）。1 度も書き換えない画像は、行ごとに詰めた 1 本の配列のまま持つ。
 */
public final class TexelGrid {
    private static final int SHIFT = 5, TILE = 1 << SHIFT, IN_TILE = TILE - 1;

    private final int width, height;
    /** 1 本の配列（升目に分けたら null）と、升目の表。 */
    private final int[] flat;
    private final int[][] tiles;

    /** {@code flat} を写さずに持つ（渡した後に書き換えない。板の絵だけは持ち主が書き換え、1 回の描画の間だけ読む）。 */
    public TexelGrid(int width, int height, int[] flat) {
        this(width, height, flat, null);
    }

    private TexelGrid(int width, int height, int[] flat, int[][] tiles) {
        this.width = width;
        this.height = height;
        this.flat = flat;
        this.tiles = tiles;
    }

    public int width() { return width; }

    public int height() { return height; }

    public int argb(int x, int y) {
        return tiles == null ? flat[y * width + x] : tiles[(y >> SHIFT) * tilesX() + (x >> SHIFT)][(y & IN_TILE) << SHIFT | x & IN_TILE];
    }

    long bytes() { return 4L * width * height; }

    /** 升目の 1 辺の画素の数と、横・縦の升目の数（端の升目は画像の外へはみ出す）。 */
    public static int tileSize() { return TILE; }

    public int tilesX() { return width + IN_TILE >> SHIFT; }

    public int tilesY() { return height + IN_TILE >> SHIFT; }

    /** 同じ大きさの {@code before} から、升目 {@code (tx, ty)} が替わっていないと分かるか（分からなければ偽）。 */
    public boolean sameTile(TexelGrid before, int tx, int ty) {
        if (tiles == null || before.tiles == null) return flat != null && flat == before.flat;
        int i = ty * tilesX() + tx;
        return tiles[i] == before.tiles[i];
    }

    /**
     * 範囲 {@code (x, y, w, h)} を {@code argb}（詰めた {@code w × h} 個）に書き換えた画素。値が 1 つも変わらなければ自分を返す。
     */
    public TexelGrid with(int x, int y, int w, int h, int[] argb) {
        if (same(x, y, w, h, argb)) return this;
        int[][] next = tiles == null ? split() : tiles.clone();
        int across = tilesX();
        for (int ty = y >> SHIFT; ty <= y + h - 1 >> SHIFT; ty++) {
            for (int tx = x >> SHIFT; tx <= x + w - 1 >> SHIFT; tx++) {
                int i = ty * across + tx;
                int[] tile = tiles == null ? next[i] : next[i].clone(); // 分けたばかりの升目は、まだ誰も読んでいない
                int x0 = Math.max(x, tx << SHIFT), x1 = Math.min(x + w, tx + 1 << SHIFT);
                for (int py = Math.max(y, ty << SHIFT), end = Math.min(y + h, ty + 1 << SHIFT); py < end; py++) {
                    System.arraycopy(argb, (py - y) * w + x0 - x, tile, (py & IN_TILE) << SHIFT | x0 & IN_TILE, x1 - x0);
                }
                next[i] = tile;
            }
        }
        return new TexelGrid(width, height, null, next);
    }

    private boolean same(int x, int y, int w, int h, int[] argb) {
        for (int j = 0, i = 0; j < h; j++) for (int k = 0; k < w; k++, i++) if (argb(x + k, y + j) != argb[i]) return false;
        return true;
    }

    private int[][] split() {
        int[][] out = new int[tilesX() * tilesY()][TILE * TILE];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x += TILE) {
                System.arraycopy(flat, y * width + x, out[(y >> SHIFT) * tilesX() + (x >> SHIFT)], (y & IN_TILE) << SHIFT, Math.min(TILE, width - x));
            }
        }
        return out;
    }

    /** 1 段小さい画像（幅と高さを 2 で割って切り捨て、1 以上）。 */
    public TexelGrid half() {
        int w = Math.max(1, width >> 1), h = Math.max(1, height >> 1);
        return new TexelGrid(w, h, half(w, h, 0, 0, w, h));
    }

    /** {@code small}（{@link #half} の結果）を、自分の範囲 {@code region}（x・y・幅・高さ）の書き換えに合わせる。{@code region} は小さい方の範囲になる。 */
    public TexelGrid halfAfter(TexelGrid small, int[] region) {
        int w = small.width, h = small.height;
        int x0 = (int) ((long) region[0] * w / width), x1 = (int) (((long) (region[0] + region[2]) * w + width - 1) / width);
        int y0 = (int) ((long) region[1] * h / height), y1 = (int) (((long) (region[1] + region[3]) * h + height - 1) / height);
        region[0] = x0;
        region[1] = y0;
        region[2] = x1 - x0;
        region[3] = y1 - y0;
        return small.with(x0, y0, x1 - x0, y1 - y0, half(w, h, x0, y0, x1 - x0, y1 - y0));
    }

    /**
     * {@code w × h} へ縮めた画像の範囲 {@code (x0, y0, cw, ch)}。縮めた画素 1 つは、覆う元の画素を面積の重みで平均した線形の色で、不透明さの重みも
     * 掛ける（透明な画素の色を混ぜない。全て透明なら色だけの平均）。重みは元の画素を {@code w}・{@code h} に分けた整数。
     */
    private int[] half(int w, int h, int x0, int y0, int cw, int ch) {
        int[] out = new int[cw * ch];
        for (int y = y0, i = 0; y < y0 + ch; y++) {
            for (int x = x0; x < x0 + cw; x++, i++) {
                float r = 0, g = 0, b = 0, a = 0, pr = 0, pg = 0, pb = 0;
                for (int sy = (int) ((long) y * height / h); (long) sy * h < (long) (y + 1) * height; sy++) {
                    long wy = Math.min((long) (sy + 1) * h, (long) (y + 1) * height) - Math.max((long) sy * h, (long) y * height);
                    for (int sx = (int) ((long) x * width / w); (long) sx * w < (long) (x + 1) * width; sx++) {
                        long wx = Math.min((long) (sx + 1) * w, (long) (x + 1) * width) - Math.max((long) sx * w, (long) x * width);
                        int p = argb(sx, sy);
                        float k = (float) (wx * wy) / ((float) width * height), ka = k * (p >>> 24);
                        float lr = LinearColor.channel(p, 16), lg = LinearColor.channel(p, 8), lb = LinearColor.channel(p, 0);
                        r += lr * k;
                        g += lg * k;
                        b += lb * k;
                        a += ka;
                        pr += lr * ka;
                        pg += lg * ka;
                        pb += lb * ka;
                    }
                }
                if (a > 0f) {
                    r = pr / a;
                    g = pg / a;
                    b = pb / a;
                }
                out[i] = Math.min(255, Math.round(a)) << 24 | LinearColor.toSrgb8(r) << 16 | LinearColor.toSrgb8(g) << 8 | LinearColor.toSrgb8(b);
            }
        }
        return out;
    }
}
