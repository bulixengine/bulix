package io.github.bulixengine.core.scene3d;

/**
 * 3D マテリアル記述子。{@code baseColorMap} があるときは、基本色（{@code baseColorArgb}）に画像の色を掛ける（glTF の baseColorTexture と同じ）。
 * {@code alphaCutoff} より不透明さの小さい画素は描かない（0 なら全て描く）。{@code fog} が偽なら霧を掛けない。
 */
public record MaterialDesc(
        int materialId,
        int baseColorArgb,
        float metallic,
        float roughness,
        int emissiveRgb,
        float emissiveStrength,
        BlendMode3D blendMode,
        float alphaCutoff,
        boolean doubleSided,
        boolean unlit,
        Texture3D baseColorMap,
        boolean mapRepeat,
        boolean fog) {

    /** glTF の {@code alphaCutoff} の既定。 */
    public static final float DEFAULT_CUTOFF = 0.5f;

    /** 描く基本色。不透明の材質は {@code baseColorArgb} の不透明さを使わない（glTF の OPAQUE と同じ。設定の値は残る）。 */
    public int drawnColorArgb() {
        return blendMode == BlendMode3D.OPAQUE ? baseColorArgb | 0xFF000000 : baseColorArgb;
    }

    /** {@link #alphaCutoff} を 8 bit に丸めた値（GPU へ渡す値。ソフトウェアも同じ値で比べる）。 */
    public int cutoffByte() { return Math.round(alphaCutoff * 255f); }

    public static MaterialDesc ofColor(int materialId, int baseColorArgb) {
        BlendMode3D mode = baseColorArgb >>> 24 < 255 ? BlendMode3D.TRANSPARENT : BlendMode3D.OPAQUE;
        return new MaterialDesc(materialId, baseColorArgb, 0.0f, 0.55f, 0, 0.0f, mode, 0f, false, false, null, false, true);
    }

    /** 画像だけを替えた材質（描画器が板の画像を今の絵に替える）。 */
    public MaterialDesc withMap(Texture3D map) {
        return new MaterialDesc(materialId, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, blendMode, alphaCutoff, doubleSided,
                unlit, map, mapRepeat, fog);
    }

    MaterialDesc withId(int id) {
        return new MaterialDesc(id, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, blendMode, alphaCutoff, doubleSided,
                unlit, baseColorMap, mapRepeat, fog);
    }
}
