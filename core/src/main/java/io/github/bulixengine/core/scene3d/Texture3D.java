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
    /** 事前乗算の画素か（{@link #premultiplied}）と、画素を描画器が引く板（{@link #ofPanel}。ふつうの画像は null）。 */
    private final boolean premultiplied;
    private final PanelPart panel;
    /** 捨てたか（{@link #dispose}。論理の側が書き、描画の側が読む）。 */
    private volatile boolean disposed;

    public Texture3D(int width, int height, int[] argb) {
        this(width, height, checked(width, height, argb).clone(), false, false, null);
    }

    private Texture3D(int width, int height, int[] argb, boolean nearest, boolean premultiplied, PanelPart panel) {
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.nearest = nearest;
        this.premultiplied = premultiplied;
        this.panel = panel;
    }

    /** 画素を持たず、描画器が文書の部分木 {@code panel} の今の絵を引く画像（{@link PanelNodes}）。 */
    static Texture3D ofPanel(PanelPart panel) { return new Texture3D(1, 1, null, false, false, panel); }

    /**
     * もう使わないと知らせる（{@link Scene3DWorld#disposeTexture}）。前に取った写しはまだ読めるので画素は残し、描画の側は、映す写しが使わなく
     * なったフレームで GPU のテクスチャを放す。
     */
    void dispose() { disposed = true; }

    public boolean isDisposed() { return disposed; }

    /** 画素を描画器が引く板（ふつうの画像は null）。 */
    public PanelPart panel() { return panel; }

    /**
     * 描画器が描いた事前乗算の画素 {@code argb} を写さずに読む画像（中身は持ち主が書き換える。1 回の描画の間だけ使う）。線形の事前乗算の色で
     * 補間し、引いた後に不透明さで割る。
     */
    public static Texture3D premultiplied(int width, int height, int[] argb) {
        return new Texture3D(width, height, checked(width, height, argb), false, true, null);
    }

    /**
     * 事前乗算（sRGB のまま掛けた）の画素 {@code p} を、GPU の sRGB のテクスチャに置く値へ: 線形の色に不透明さを掛け、sRGB に符号化する（読むと
     * 線形の事前乗算の色になり、{@link #premultiplied} と同じ式で補間される）。
     */
    public static int linearPremultiplied(int p) {
        int a = p >>> 24;
        if (a == 255 || a == 0) return p;
        int out = a << 24;
        for (int s = 0; s <= 16; s += 8) out |= LinearColor.toSrgb8(premultipliedChannel(p, a, s)) << s;
        return out;
    }

    /** 事前乗算の画素の、線形の色に不透明さを掛けた成分。 */
    private static float premultipliedChannel(int p, int a, int shift) {
        if (a == 0) return 0f;
        return LinearColor.channel(Math.min(255, ((p >>> shift & 0xFF) * 255 + a / 2) / a), 0) * (a / 255f);
    }

    private static int[] checked(int width, int height, int[] argb) {
        if (width <= 0 || height <= 0 || argb == null || argb.length < (long) width * height) {
            throw new IllegalArgumentException("texture " + width + "x" + height);
        }
        return argb;
    }

    /** 同じ画素を、最も近いテクセルで引く（偽なら補間する）画像。 */
    public Texture3D nearest(boolean on) { return on == nearest ? this : new Texture3D(width, height, argb, on, premultiplied, panel); }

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
        if (premultiplied && out[3] > 0f) for (int c = 0; c < 3; c++) out[c] /= out[3];
    }

    /** 画素 {@code p} の成分（0〜2 = 線形の赤・緑・青、3 = 不透明さ）。 */
    private float channel(int p, int c) {
        if (c == 3) return (p >>> 24) / 255f;
        return premultiplied && p >>> 24 != 255 ? premultipliedChannel(p, p >>> 24, 16 - 8 * c) : LinearColor.channel(p, 16 - 8 * c);
    }

    private static int clamp(int i, int n) { return i < 0 ? 0 : Math.min(i, n - 1); }
}
