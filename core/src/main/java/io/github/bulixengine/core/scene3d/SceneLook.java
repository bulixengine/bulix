package io.github.bulixengine.core.scene3d;

/**
 * 場面の写し方の値（背景・多重標本・ブルーム・霧・トーンマップ・ブロックの光。不変で、変えるときは値ごと差し替える）。
 *
 * @param clearColorArgb 背景（ストレートの ARGB）
 * @param bloomThreshold にじませ始める明るさ（線形の値の最大の成分）
 * @param bloomSigma     にじみの広がり（画素）
 * @param fogNear        視点からの距離がこれより近ければ霧が無い
 * @param fogFar         これより遠ければ霧の色だけになる
 * @param toneMap        null ならブルームのある場面だけ {@link ToneMap3D#ACES}
 * @param exposure       トーンマップの前に掛ける倍率
 * @param blockR         頂点のブロックの光（{@link MeshSource#light}）が 1 の所に届く光（線形）
 */
public record SceneLook(int clearColorArgb, int msaaSamples, boolean bloom, float bloomThreshold, float bloomIntensity, float bloomSigma,
                        boolean fog, int fogRgb, float fogNear, float fogFar, ToneMap3D toneMap, float exposure,
                        float blockR, float blockG, float blockB) {
    static final SceneLook DEFAULT = new SceneLook(0, 0, false, 1f, 0.8f, 12f, false, 0, 0f, 1f, null, 1f, 1f, 1f, 1f);

    SceneLook withClearColor(int argb) {
        return new SceneLook(argb, msaaSamples, bloom, bloomThreshold, bloomIntensity, bloomSigma, fog, fogRgb, fogNear, fogFar, toneMap, exposure, blockR, blockG, blockB);
    }

    SceneLook withMsaa(int samples) {
        return new SceneLook(clearColorArgb, samples, bloom, bloomThreshold, bloomIntensity, bloomSigma, fog, fogRgb, fogNear, fogFar, toneMap, exposure, blockR, blockG, blockB);
    }

    SceneLook withBloom(boolean on, float threshold, float intensity, float sigma) {
        return new SceneLook(clearColorArgb, msaaSamples, on, threshold, intensity, sigma, fog, fogRgb, fogNear, fogFar, toneMap, exposure, blockR, blockG, blockB);
    }

    SceneLook withFog(boolean on, int rgb, float near, float far) {
        return new SceneLook(clearColorArgb, msaaSamples, bloom, bloomThreshold, bloomIntensity, bloomSigma, on, rgb, near, far, toneMap, exposure, blockR, blockG, blockB);
    }

    SceneLook withToneMap(ToneMap3D map, float scale) {
        return new SceneLook(clearColorArgb, msaaSamples, bloom, bloomThreshold, bloomIntensity, bloomSigma, fog, fogRgb, fogNear, fogFar, map, scale, blockR, blockG, blockB);
    }

    SceneLook withBlockLight(float r, float g, float b) {
        return new SceneLook(clearColorArgb, msaaSamples, bloom, bloomThreshold, bloomIntensity, bloomSigma, fog, fogRgb, fogNear, fogFar, toneMap, exposure, r, g, b);
    }

    /** 使うトーンマップ。 */
    public ToneMap3D toneMapInUse() { return toneMap != null ? toneMap : bloom ? ToneMap3D.ACES : ToneMap3D.NONE; }

    /** 霧の濃さの傾き（{@link #fogNear} から {@link #fogFar} までで 1 になる）。 */
    public float fogScale() { return 1f / Math.max(fogFar - fogNear, 1e-6f); }

    /** 視点からの距離 {@code distance} の霧の濃さ（0〜1。シェーダと同じ式）。 */
    public float fogAt(float distance) {
        if (!fog) return 0f;
        float t = Math.min(1f, Math.max(0f, (distance - fogNear) * fogScale()));
        return t * t * (3f - 2f * t);
    }
}
