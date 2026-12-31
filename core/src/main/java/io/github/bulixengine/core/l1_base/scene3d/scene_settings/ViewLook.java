package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/**
 * 窓 1 つの仕上げの値（多重標本・ブルーム・トーンマップ。不変で、変えるときは値ごと差し替える）。世界の見た目（{@link SceneLook}）と違い、同じ
 * 世界を映す窓ごとに持つ。
 *
 * @param bloomThreshold にじませ始める明るさ（計算の値〈{@link WorkingColor}〉の最大の成分）
 * @param bloomSigma     にじみの広がり（画素）
 * @param toneMap        null ならブルームのある窓だけ {@link ToneMap3D#ACES}
 * @param exposure       トーンマップの前に掛ける倍率
 */
public record ViewLook(int msaaSamples, boolean bloom, float bloomThreshold, float bloomIntensity, float bloomSigma, ToneMap3D toneMap, float exposure) {
    public static final ViewLook DEFAULT = new ViewLook(0, false, 1f, 0.8f, 12f, null, 1f);

    public ViewLook withMsaa(int samples) { return new ViewLook(samples, bloom, bloomThreshold, bloomIntensity, bloomSigma, toneMap, exposure); }

    public ViewLook withBloom(boolean on, float threshold, float intensity, float sigma) {
        return new ViewLook(msaaSamples, on, threshold, intensity, sigma, toneMap, exposure);
    }

    public ViewLook withToneMap(ToneMap3D map, float scale) { return new ViewLook(msaaSamples, bloom, bloomThreshold, bloomIntensity, bloomSigma, map, scale); }

    /** 使うトーンマップ。 */
    public ToneMap3D toneMapInUse() { return toneMap != null ? toneMap : bloom ? ToneMap3D.ACES : ToneMap3D.NONE; }
}
