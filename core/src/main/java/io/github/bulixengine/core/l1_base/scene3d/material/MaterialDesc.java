package io.github.bulixengine.core.l1_base.scene3d.material;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DKind;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.DrawState;
import io.github.bulixengine.spi.gpu.description.BlendOp;

/**
 * 3D マテリアル記述子。{@code baseColorMap} があるときは、基本色（{@code baseColorArgb}）に画像の色を掛ける（glTF の baseColorTexture と同じ）。
 * {@code alphaCutoff} より不透明さの小さい画素は描かない（0 なら全て描く）。{@code fog} が偽なら霧を掛けない。{@code emissiveVertexColors} が真なら、
 * 光る色にも頂点の色を掛ける。{@code lightMap} があるときは、頂点の光（{@code MeshSource#light}）でこの画像（横 = ブロックの光、縦 = 空の光。
 * 0 と 1 が端の画素の中心）を引いた色を、環境光とブロックの光の代わりに使う（{@code unlit} なら基本色に掛ける）。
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
        boolean fog,
        boolean emissiveVertexColors,
        Texture3D lightMap,
        DrawState state) {

    /** glTF の {@code alphaCutoff} の既定。 */
    public static final float DEFAULT_CUTOFF = 0.5f;

    /** 重ね方の設定が既定の材質。 */
    public MaterialDesc(int materialId, int baseColorArgb, float metallic, float roughness, int emissiveRgb, float emissiveStrength,
                        BlendMode3D blendMode, float alphaCutoff, boolean doubleSided, boolean unlit, Texture3D baseColorMap, boolean mapRepeat, boolean fog) {
        this(materialId, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, blendMode, alphaCutoff, doubleSided, unlit,
                baseColorMap, mapRepeat, fog, false, null, DrawState.DEFAULT);
    }

    /** 透ける物として描くか（不透明な物の後に、奥から順に重ねる）。 */
    public boolean blended() { return blendMode == BlendMode3D.TRANSPARENT || state.blending() != BlendOp.PREMULTIPLIED; }

    /** 描く色を既にある色へ合わせる式。 */
    public BlendOp blend() { return blended() ? state.blending() : BlendOp.NONE; }

    public boolean writesDepth() { return state.depthWrite() == null ? !blended() : state.depthWrite(); }

    /**
     * 描く順の組: 0 = 不透明、1 = 切り抜き、2 = 透けないが、先に描いた物に結果が依る（奥行きだけを書く・手前でなくても描く）、3 = 透ける。
     */
    public int order() { return blended() ? 3 : state.needsOthersFirst() ? 2 : blendMode == BlendMode3D.MASK ? 1 : 0; }

    /** 1 回の命令で一緒に描けるか（番号・色・表面・光る色のように、物ごとに渡す設定は違ってよい）。シェーダーの種類は {@code Scene3DSnapshot#kind} で比べる。 */
    public boolean drawsWith(MaterialDesc o) {
        return o == this || blendMode == o.blendMode && doubleSided == o.doubleSided && baseColorMap == o.baseColorMap && lightMap == o.lightMap
                && cutoffByte() == o.cutoffByte() && flags() == o.flags() && state.equals(o.state);
    }

    /**
     * 直射の光（{@code LightDesc#direct}）のある・無い世界で、この材質を描くのに足りる最も軽いシェーダーの種類。照明を受けても、直射の光が無く、粗さが 1
     * （GPU へ渡す 8 bit の値で）なら、色は面の向きに依らない。
     */
    public Scene3DKind kind(boolean direct) {
        if (!unlit && (direct || Math.round(roughness * 255f) < 255)) return Scene3DKind.LIT;
        if (emissiveRgb != 0 && emissiveStrength > 0f) return Scene3DKind.GLOW;
        return unlit && lightMap == null ? Scene3DKind.PLAIN : Scene3DKind.MATTE;
    }

    /**
     * 1 回の命令で同じ、画素の計算の設定の印（{@code Scene3DShaderSources} の同じ名前の定数）: 画像を掛ける・UV を繰り返す・画像が事前乗算（文書の部分木を貼った板。
     * {@link Texture3D#premultipliedTexel}）・縮小した段がある・透ける・霧を掛けない・描いた色を足す・掛ける・光る色にも頂点の色を掛ける・光の表を引く・照明を受ける。
     */
    public int flags() {
        Texture3D map = baseColorMap;
        BlendOp blend = blend();
        return (map == null ? 0 : 1 | (mapRepeat ? 2 : 0) | (map.panel() != null ? 4 : 0) | (map.levels() > 1 ? 8 : 0)) | (blended() ? 16 : 0) | (fog ? 0 : 32)
                | (blend == BlendOp.ADDITIVE ? 64 : blend == BlendOp.MULTIPLY ? 128 : 0) | (emissiveVertexColors ? 256 : 0) | (lightMap == null ? 0 : 512) | (unlit ? 0 : 1024);
    }

    /** 画像 {@code image}（どの版でも）を使うか。 */
    public boolean uses(TextureSlot image) { return baseColorMap != null && baseColorMap.slot() == image || lightMap != null && lightMap.slot() == image; }

    /** 画像 {@code image} を使う所を、その版 {@code next}（null なら画像なし）に替える。 */
    MaterialDesc showing(TextureSlot image, Texture3D next) {
        MaterialDesc m = baseColorMap != null && baseColorMap.slot() == image ? withMap(next) : this;
        return lightMap != null && lightMap.slot() == image ? m.withLightMap(next) : m;
    }

    /** 描く基本色。不透明の材質は {@code baseColorArgb} の不透明さを使わない（glTF の OPAQUE と同じ。設定の値は残る）。 */
    public int drawnColorArgb() {
        return blendMode == BlendMode3D.OPAQUE && !blended() ? baseColorArgb | 0xFF000000 : baseColorArgb;
    }

    /** {@link #alphaCutoff} を 8 bit に丸めた値（GPU へ渡す値。ソフトウェアも同じ値で比べる）。 */
    public int cutoffByte() { return Math.round(alphaCutoff * 255f); }

    public static MaterialDesc ofColor(int materialId, int baseColorArgb) {
        BlendMode3D mode = baseColorArgb >>> 24 < 255 ? BlendMode3D.TRANSPARENT : BlendMode3D.OPAQUE;
        return new MaterialDesc(materialId, baseColorArgb, 0.0f, 0.55f, 0, 0.0f, mode, 0f, false, false, null, false, true);
    }

    // ---------------------------------------------------------------- 一部だけを替えた材質

    MaterialDesc withId(int id) { return with(id, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, emissiveVertexColors); }

    public MaterialDesc withColor(int argb) { return with(materialId, argb, metallic, roughness, emissiveRgb, emissiveStrength, emissiveVertexColors); }

    public MaterialDesc withSurface(float metallic, float roughness) {
        return with(materialId, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, emissiveVertexColors);
    }

    public MaterialDesc withGlow(int rgb, float strength, boolean vertexColors) {
        return with(materialId, baseColorArgb, metallic, roughness, rgb & 0xFFFFFF, strength, vertexColors);
    }

    private MaterialDesc with(int id, int argb, float metallic, float roughness, int glow, float strength, boolean vertexColors) {
        return new MaterialDesc(id, argb, metallic, roughness, glow, strength, blendMode, alphaCutoff, doubleSided, unlit, baseColorMap, mapRepeat, fog,
                vertexColors, lightMap, state);
    }

    public MaterialDesc withMode(BlendMode3D mode, float cutoff) { return with(mode, cutoff, doubleSided, unlit, baseColorMap, mapRepeat, fog, lightMap, state); }

    public MaterialDesc withDoubleSided(boolean on) { return with(blendMode, alphaCutoff, on, unlit, baseColorMap, mapRepeat, fog, lightMap, state); }

    public MaterialDesc withUnlit(boolean on) { return with(blendMode, alphaCutoff, doubleSided, on, baseColorMap, mapRepeat, fog, lightMap, state); }

    public MaterialDesc withMap(Texture3D map) { return with(blendMode, alphaCutoff, doubleSided, unlit, map, mapRepeat, fog, lightMap, state); }

    public MaterialDesc withMapRepeat(boolean on) { return with(blendMode, alphaCutoff, doubleSided, unlit, baseColorMap, on, fog, lightMap, state); }

    public MaterialDesc withFog(boolean on) { return with(blendMode, alphaCutoff, doubleSided, unlit, baseColorMap, mapRepeat, on, lightMap, state); }

    public MaterialDesc withLightMap(Texture3D table) { return with(blendMode, alphaCutoff, doubleSided, unlit, baseColorMap, mapRepeat, fog, table, state); }

    public MaterialDesc withState(DrawState next) { return with(blendMode, alphaCutoff, doubleSided, unlit, baseColorMap, mapRepeat, fog, lightMap, next); }

    private MaterialDesc with(BlendMode3D mode, float cutoff, boolean doubleSided, boolean unlit, Texture3D map, boolean repeat, boolean fog, Texture3D lightMap,
                              DrawState state) {
        return new MaterialDesc(materialId, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, mode, cutoff, doubleSided, unlit, map, repeat, fog,
                emissiveVertexColors, lightMap, state);
    }
}
