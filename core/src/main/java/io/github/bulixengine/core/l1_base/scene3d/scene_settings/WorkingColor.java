package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 世界の色を計算するときの値（{@link SceneLook#working}）。材質・頂点・画像・光・霧・背景の色は、計算へ入れる所でここを通し（シェーダの
 * {@code efWork} と同じ式）、その後の補間・照明・重ね・霧・ブルームは、どちらの値でも同じ式を使う。
 */
public enum WorkingColor {
    /** 線形の光の量（{@link LinearColor}）。 */
    LINEAR,
    /** 表示の値（sRGB）のまま。 */
    DISPLAY;

    /** 表示の色 {@code rgb} の成分（{@code shift} = 16・8・0）を、計算の値にする。 */
    public float channel(int rgb, int shift) { return this == DISPLAY ? (rgb >>> shift & 0xFF) / 255f : LinearColor.channel(rgb, shift); }

    /** 線形の光の量を、計算の値にする。 */
    float ofLinear(float v) { return this == DISPLAY ? LinearColor.toSrgb(v) : v; }
}
