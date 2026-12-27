package io.github.bulixengine.core.scene3d;

/**
 * 世界の見た目の値（背景・霧・ブロックの光。不変で、変えるときは値ごと差し替える）。窓ごとの仕上げは {@link ViewLook}。
 *
 * @param clearColorArgb 背景（ストレートの ARGB）
 * @param fog            霧の距離の測り方（無ければ {@link Fog3D#NONE}）
 * @param fogNear        視点からの距離がこれより近ければ霧が無い
 * @param fogFar         これより遠ければ霧の色だけになる
 * @param blockR         頂点のブロックの光（{@link MeshSource#light}）が 1 の所に届く光（線形）
 */
public record SceneLook(int clearColorArgb, Fog3D fog, int fogRgb, float fogNear, float fogFar, float blockR, float blockG, float blockB) {
    static final SceneLook DEFAULT = new SceneLook(0, Fog3D.NONE, 0, 0f, 1f, 1f, 1f, 1f);

    SceneLook withClearColor(int argb) { return new SceneLook(argb, fog, fogRgb, fogNear, fogFar, blockR, blockG, blockB); }

    SceneLook withFog(Fog3D shape, int rgb, float near, float far) { return new SceneLook(clearColorArgb, shape, rgb, near, far, blockR, blockG, blockB); }

    SceneLook withBlockLight(float r, float g, float b) { return new SceneLook(clearColorArgb, fog, fogRgb, fogNear, fogFar, r, g, b); }

    /** 霧の濃さの傾き（{@link #fogNear} から {@link #fogFar} までで 1 になる）。 */
    public float fogScale() { return 1f / Math.max(fogFar - fogNear, 1e-6f); }

    /** 視点からの距離 {@code distance} の霧の濃さ（0〜1。シェーダと同じ式）。 */
    public float fogAt(float distance) {
        if (fog == Fog3D.NONE) return 0f;
        float t = Math.min(1f, Math.max(0f, (distance - fogNear) * fogScale()));
        return t * t * (3f - 2f * t);
    }
}
