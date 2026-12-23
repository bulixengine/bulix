package io.github.bulixengine.core.scene3d;

/**
 * 3D 材質のベースカラー画像。非事前乗算の sRGB の ARGB（行優先・先頭の行が画像の上 = {@code v = 0}）。作った後は変えない（同一性で GPU 側の
 * テクスチャを引き当てるので、内容を変えたいときは新しいインスタンスを作る）。
 * サンプリングは GPU と同じで、テクセルを線形の色にしてから補間する（テクセル中心 {@code +0.5}・端は最も外のテクセルへ張り付く）。
 * {@code nearest} なら最も近いテクセルをそのまま引く。{@code repeat} のときは {@code fract(uv)} を取ってから同じ規則で引く（シェーダーと同じ式）。
 */
public final class Texture3D {
    private final int width, height;
    private final int[] argb;
    private final boolean nearest;

    public Texture3D(int width, int height, int[] argb) {
        this(width, height, checked(width, height, argb).clone(), false);
    }

    private Texture3D(int width, int height, int[] argb, boolean nearest) {
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.nearest = nearest;
    }

    private static int[] checked(int width, int height, int[] argb) {
        if (width <= 0 || height <= 0 || argb == null || argb.length < (long) width * height) {
            throw new IllegalArgumentException("texture " + width + "x" + height);
        }
        return argb;
    }

    /** 同じ画素を、最も近いテクセルで引く（偽なら補間する）画像。 */
    public Texture3D nearest(boolean on) { return on == nearest ? this : new Texture3D(width, height, argb, on); }

    public boolean isNearest() { return nearest; }

    public int width() { return width; }
    public int height() { return height; }

    /** 画素（非事前乗算 ARGB）。 */
    public int argb(int x, int y) { return argb[y * width + x]; }

    /** {@code (u, v)} を引き、非事前乗算の線形の RGB と不透明さ（0〜1）を {@code out[0..3]} へ。 */
    public void sample(float u, float v, boolean repeat, float[] out) {
        if (repeat) {
            u -= (float) Math.floor(u);
            v -= (float) Math.floor(v);
        }
        if (nearest) {
            int p = argb[clamp((int) Math.floor(v * height), height) * width + clamp((int) Math.floor(u * width), width)];
            for (int c = 0; c < 4; c++) out[c] = channel(p, c);
            return;
        }
        float x = u * width - 0.5f, y = v * height - 0.5f;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        int xa = clamp(x0, width), xb = clamp(x0 + 1, width), ya = clamp(y0, height), yb = clamp(y0 + 1, height);
        int p00 = argb[ya * width + xa], p10 = argb[ya * width + xb], p01 = argb[yb * width + xa], p11 = argb[yb * width + xb];
        for (int c = 0; c < 4; c++) {
            float top = channel(p00, c) * (1f - fx) + channel(p10, c) * fx;
            float bot = channel(p01, c) * (1f - fx) + channel(p11, c) * fx;
            out[c] = top * (1f - fy) + bot * fy;
        }
    }

    /** 画素 {@code p} の成分（0〜2 = 線形の赤・緑・青、3 = 不透明さ）。 */
    private static float channel(int p, int c) { return c == 3 ? (p >>> 24) / 255f : LinearColor.channel(p, 16 - 8 * c); }

    private static int clamp(int i, int n) { return i < 0 ? 0 : Math.min(i, n - 1); }
}
