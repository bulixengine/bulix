package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * sRGB（表示の値）と線形の光の量の変換（シェーダの {@code efLinear}・{@code efSrgb} と同じ式）。3D の照明・合成をどちらの値で計算するかは
 * {@link WorkingColor}。
 */
public final class LinearColor {
    private LinearColor() { }

    private static final int GUESSES = 1024;
    /** 8 bit の sRGB → 線形。 */
    private static final float[] DECODE = new float[256];
    /** {@code EDGE[i]}: 丸めて {@code i} になる最小の線形の値。 */
    private static final float[] EDGE = new float[256];
    private static final short[] GUESS = new short[GUESSES + 1];

    static {
        for (int i = 0; i < 256; i++) {
            DECODE[i] = fromSrgb(i / 255f);
            EDGE[i] = i == 0 ? 0f : fromSrgb((i - 0.5f) / 255f);
        }
        for (int i = 0, q = 0; i <= GUESSES; i++) {
            while (q < 255 && (float) i / GUESSES >= EDGE[q + 1]) q++;
            GUESS[i] = (short) q;
        }
    }

    /** sRGB の値（0〜1）→ 線形。 */
    public static float fromSrgb(float v) {
        return v <= 0.04045f ? v / 12.92f : (float) Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** 線形の値（0〜1）→ sRGB。 */
    public static float toSrgb(float v) {
        return v <= 0.0031308f ? v * 12.92f : (float) (1.055 * Math.pow(v, 1 / 2.4) - 0.055);
    }

    /** 色 {@code rgb} の成分（{@code shift} = 16・8・0）を線形にする。 */
    public static float channel(int rgb, int shift) { return DECODE[rgb >>> shift & 0xFF]; }

    /** 線形の値を、丸めた 8 bit の sRGB にする（範囲の外は端へ寄せる）。 */
    public static int toSrgb8(float v) {
        if (!(v > 0f)) return 0;
        if (v >= 1f) return 255;
        int q = GUESS[(int) (v * GUESSES)];
        while (q < 255 && v >= EDGE[q + 1]) q++;
        return q;
    }
}
