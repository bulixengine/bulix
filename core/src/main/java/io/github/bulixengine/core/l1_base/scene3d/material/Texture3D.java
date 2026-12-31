package io.github.bulixengine.core.l1_base.scene3d.material;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LinearColor;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.TexelGrid;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import java.util.Arrays;

/**
 * 3D 材質のベースカラー画像の 1 つの版。非事前乗算の sRGB の ARGB（行優先・先頭の行が画像の上 = {@code v = 0}）と、縮小した段。変えない:
 * 中身の書き換え（{@link #with}）は、同じ持ち場（{@link #slot}）の新しい版を作る。描画の側は持ち場で GPU のテクスチャを引き、版が違えば
 * 替わった升目だけを送る。
 * サンプリングは GPU と同じで、テクセルを計算の値（{@link WorkingColor}）にしてから補間する（テクセル中心 {@code +0.5}・端は最も外のテクセルへ張り付く）。
 * {@code nearest} なら最も近いテクセルをそのまま引く。縮小した段があれば、画面の画素の幅に合う 2 つの段の間を混ぜる（{@link #sample}）。{@code repeat} のときは {@code fract(uv)} を取ってから同じ規則で引く（シェーダーと同じ式）。
 */
public final class Texture3D {
    /** 段ごとの画素（0 が元の大きさ。板なら透明な 1 × 1）。 */
    private final TexelGrid[] levels;
    private final TextureSlot slot;
    private final boolean nearest;
    /** 事前乗算の画素か（{@link #premultiplied}）と、画素を描画器が引く板（{@link #ofPanel}。ふつうの画像は null）。 */
    private final boolean premultiplied;
    private final PanelFace panel;

    public Texture3D(int width, int height, int[] argb) {
        this(new TexelGrid[] {new TexelGrid(width, height, Arrays.copyOf(checked(width, height, argb), width * height))}, null, false, false, null);
    }

    /** {@code slot} が null なら、新しい画像（持ち場を作る）。 */
    private Texture3D(TexelGrid[] levels, TextureSlot slot, boolean nearest, boolean premultiplied, PanelFace panel) {
        this.levels = levels;
        this.nearest = nearest;
        this.premultiplied = premultiplied;
        this.panel = panel;
        this.slot = slot == null ? new TextureSlot(this) : slot;
    }

    /** 画素を持たず、描画器が文書の部分木 {@code panel} の今の絵を引く画像（{@code PanelNodes}）。 */
    public static Texture3D ofPanel(PanelFace panel) { return new Texture3D(new TexelGrid[] {new TexelGrid(1, 1, new int[1])}, null, false, false, panel); }

    /** この画像の持ち場（版が替わっても同じ実体）。 */
    public TextureSlot slot() { return slot; }

    /** 画素を描画器が引く板（ふつうの画像は null）。 */
    public PanelFace panel() { return panel; }

    /**
     * 描画器が描いた事前乗算の画素 {@code argb} を写さずに読む画像（中身は持ち主が書き換える。1 回の描画の間だけ使う）。計算の値の事前乗算の色で
     * 補間し、引いた後に不透明さで割る。
     */
    public static Texture3D premultiplied(int width, int height, int[] argb) {
        return new Texture3D(new TexelGrid[] {new TexelGrid(width, height, checked(width, height, argb))}, null, false, true, null);
    }

    /**
     * 事前乗算（表示の値のまま掛けた）の画素 {@code p} を、GPU のテクスチャに置く値へ（読むと計算の値の事前乗算の色になり、{@link #premultiplied}
     * と同じ式で補間される）: 線形の光の量で計算するなら、線形の色に不透明さを掛けて sRGB に符号化する。表示の値のままなら、そのまま。
     */
    public static int premultipliedTexel(int p, WorkingColor in) {
        int a = p >>> 24;
        if (a == 255 || a == 0 || in == WorkingColor.DISPLAY) return p;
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

    /** 同じ画素を、最も近いテクセルで引く（偽なら補間する）別の画像。 */
    public Texture3D nearest(boolean on) { return on == nearest ? this : new Texture3D(levels, null, on, premultiplied, panel); }

    public boolean isNearest() { return nearest; }

    /** 同じ画素に、縮小した段を {@code smaller} 個（1 × 1 になるまで）付けた別の画像。 */
    public Texture3D mipmaps(int smaller) {
        int count = 1 + Math.min(smaller, 31 - Integer.numberOfLeadingZeros(Math.max(width(), height())));
        if (count == levels.length) return this;
        TexelGrid[] next = Arrays.copyOf(levels, count);
        for (int k = levels.length; k < count; k++) next[k] = next[k - 1].half();
        return new Texture3D(next, null, nearest, premultiplied, panel);
    }

    /** 段の数（元の大きさも数える）と、段 {@code k} の画素。 */
    public int levels() { return levels.length; }

    public TexelGrid level(int k) { return levels[k]; }

    /** 範囲を {@code argb}（詰めた {@code w × h} 個）に書き換え、縮小した段も合わせた、同じ画像の次の版（変わらなければ自分）。 */
    public Texture3D with(int x, int y, int w, int h, int[] argb) {
        TexelGrid first = levels[0].with(x, y, w, h, argb);
        if (first == levels[0]) return this;
        TexelGrid[] next = levels.clone();
        next[0] = first;
        int[] region = {x, y, w, h};
        for (int k = 1; k < next.length; k++) next[k] = next[k - 1].halfAfter(levels[k], region);
        return new Texture3D(next, slot, nearest, premultiplied, panel);
    }

    public int width() { return levels[0].width(); }
    public int height() { return levels[0].height(); }

    /** 画素（非事前乗算 ARGB）。 */
    public int argb(int x, int y) { return levels[0].argb(x, y); }

    /**
     * {@code (u, v)} を引き、非事前乗算の {@code in} の値の RGB と不透明さ（0〜1）を {@code out[0..3]} へ。{@code lod} は画面の画素 1 つが覆う元の
     * 画素の幅の 2 を底とする対数（0 以下なら元の大きさ）で、2 つの段の結果を混ぜる（{@code out} は 8 個。後ろの 4 個は作業用）。
     */
    public void sample(float u, float v, boolean repeat, float lod, WorkingColor in, float[] out) {
        float at = Math.min(Math.max(lod, 0f), levels.length - 1);
        int k = (int) at;
        if (at > k) {
            sample(levels[k + 1], u, v, repeat, in, out);
            System.arraycopy(out, 0, out, 4, 4);
        }
        sample(levels[k], u, v, repeat, in, out);
        if (at > k) for (int c = 0; c < 4; c++) out[c] += (out[4 + c] - out[c]) * (at - k);
    }

    /** この画像を {@link MaterialDesc#lightMap} として、空の光 {@code sky} とブロックの光 {@code block}（0〜1）で引く（元の大きさの段。シェーダの {@code efLightMap} と同じ式）。 */
    public void sampleLight(float sky, float block, WorkingColor in, float[] out) {
        int w = width(), h = height();
        sample(levels[0], (block * (w - 1) + 0.5f) / w, (sky * (h - 1) + 0.5f) / h, false, in, out);
    }

    private void sample(TexelGrid from, float u, float v, boolean repeat, WorkingColor in, float[] out) {
        int width = from.width(), height = from.height();
        if (repeat) {
            u -= (float) Math.floor(u);
            v -= (float) Math.floor(v);
        }
        if (nearest) {
            int p = from.argb(clamp((int) Math.floor(u * width), width), clamp((int) Math.floor(v * height), height));
            for (int c = 0; c < 4; c++) out[c] = channel(p, c, in);
            return;
        }
        float x = u * width - 0.5f, y = v * height - 0.5f;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        int xa = clamp(x0, width), xb = clamp(x0 + 1, width), ya = clamp(y0, height), yb = clamp(y0 + 1, height);
        int p00 = from.argb(xa, ya), p10 = from.argb(xb, ya), p01 = from.argb(xa, yb), p11 = from.argb(xb, yb);
        for (int c = 0; c < 4; c++) {
            float top = channel(p00, c, in) * (1f - fx) + channel(p10, c, in) * fx;
            float bot = channel(p01, c, in) * (1f - fx) + channel(p11, c, in) * fx;
            out[c] = top * (1f - fy) + bot * fy;
        }
        if (premultiplied && out[3] > 0f) for (int c = 0; c < 3; c++) out[c] /= out[3];
    }

    /** 画素 {@code p} の成分（0〜2 = {@code in} の値の赤・緑・青、3 = 不透明さ）。 */
    private float channel(int p, int c, WorkingColor in) {
        if (c == 3) return (p >>> 24) / 255f;
        return premultiplied && p >>> 24 != 255 && in == WorkingColor.LINEAR ? premultipliedChannel(p, p >>> 24, 16 - 8 * c) : in.channel(p, 16 - 8 * c);
    }

    private static int clamp(int i, int n) { return i < 0 ? 0 : Math.min(i, n - 1); }
}
