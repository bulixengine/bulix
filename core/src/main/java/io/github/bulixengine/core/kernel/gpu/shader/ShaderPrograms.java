package io.github.bulixengine.core.kernel.gpu.shader;

import io.github.bulixengine.platform.gpu.RecordView;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.ViewFormat;

import io.github.bulixengine.platform.gpu.ShaderProgram.Uniform;
import io.github.bulixengine.platform.gpu.ShaderProgram.UniformType;
import java.util.List;

/** 名前（{@code PipelineDesc#shaderId}）で引けるシェーダープログラムの一覧。段ごとに増やす。 */
public final class ShaderPrograms {
    private ShaderPrograms() {}

    /**
     * 画面と同じ位置の画素を、{@code uDev}（四隅 x0, y0, x1, y1。左上原点の画素）の範囲だけ {@code uTex} から写す。事前乗算の画素を 1 対 1 で、
     * {@code uOpacity} を掛けて重ねる（テクスチャと描画先の行の向きはどの API も同じ。M9-2G）。
     */
    public static final ShaderProgram TEX = new ShaderProgram("tex", LayerShaderSources.TEX_VERT, LayerShaderSources.TEX_FRAG,
            List.of(new Uniform("uDev", UniformType.VEC4), new Uniform("uView", UniformType.VEC2),
                    new Uniform("uOpacity", UniformType.FLOAT)),
            List.of("uTex"), 1, List.of()); // サンプラーは GLSL と同じ binding 1 から（0 は定数ブロック）

    /** {@link #RECTS} の 1 回の描く命令が貼れる画像の数（断片シェーダーの読む物は、GL と Vulkan が保証する 16 個に収まる）。 */
    public static final int RECT_IMAGES = 8;

    /**
     * 矩形（SDF 図形）。図形・描画順・変換・効果・クリップは記録の表（{@code GpuRecords} の 5 本）として渡し、添字で引いて
     * {@code drawInstanced} 1 回で描く。2D のサンプラーは字形アトラス（ユニット 1）と
     * {@link #RECT_IMAGES} 枚の画像（ユニット 2 から。図形が番号で選ぶ）。
     * レコード列は {@code Bindings#records} の 0=図形・1=描画順・2=変換・3=効果・4=クリップ。
     */
    public static final ShaderProgram RECTS = new ShaderProgram("rects",
            ShaderSources.RECORDS + ShaderSources.RECT_VERTEX, ShaderSources.RECT_FRAGMENT,
            List.of(new Uniform("uView", UniformType.VEC2), new Uniform("uOrderBase", UniformType.INT)),
            List.of("uAtlas", "uImg0", "uImg1", "uImg2", "uImg3", "uImg4", "uImg5", "uImg6", "uImg7"), 1,
            List.of(new RecordView("uPrF", 0, ViewFormat.FLOAT32, 16), new RecordView("uPrI", 0, ViewFormat.INT32, 17),
                    new RecordView("uPrH", 0, ViewFormat.HALF16, 18), new RecordView("uOrder", 1, ViewFormat.INT32, 19),
                    new RecordView("uTrF", 2, ViewFormat.FLOAT32, 20), new RecordView("uEfF", 3, ViewFormat.FLOAT32, 21),
                    new RecordView("uClF", 4, ViewFormat.FLOAT32, 22), new RecordView("uClH", 4, ViewFormat.HALF16, 23)));

    /** 層の合成（色行列・ぼかし・影・マスク・mix-blend-mode・backdrop-filter・clip-path）。定数は std140 整列順。 */
    public static final ShaderProgram FX = new ShaderProgram("fx", LayerShaderSources.fxVertex(), LayerShaderSources.FX_FRAG,
            List.of(new Uniform("uDev", UniformType.VEC4),
                    new Uniform("uView", UniformType.VEC2), new Uniform("uDir", UniformType.VEC2),
                    new Uniform("uRow0", UniformType.VEC4), new Uniform("uRow1", UniformType.VEC4),
                    new Uniform("uRow2", UniformType.VEC4), new Uniform("uShadowColor", UniformType.VEC4),
                    new Uniform("uInvM", UniformType.VEC4),
                    new Uniform("uBD", UniformType.VEC4_ARRAY, 3),
                    new Uniform("uClipD", UniformType.VEC4_ARRAY, 96),
                    new Uniform("uTexel", UniformType.VEC2), new Uniform("uUvScale", UniformType.VEC2),
                    new Uniform("uUvMax", UniformType.VEC2), new Uniform("uOffset", UniformType.VEC2),
                    new Uniform("uInvT", UniformType.VEC2),
                    new Uniform("uMode", UniformType.INT), new Uniform("uOpacity", UniformType.FLOAT),
                    new Uniform("uHasMatrix", UniformType.INT), new Uniform("uSigma", UniformType.FLOAT),
                    new Uniform("uTaps", UniformType.INT), new Uniform("uStep", UniformType.FLOAT),
                    new Uniform("uK", UniformType.INT), new Uniform("uMaskMode", UniformType.INT),
                    new Uniform("uBlend", UniformType.INT), new Uniform("uShapeScale", UniformType.FLOAT),
                    new Uniform("uClipKind", UniformType.INT), new Uniform("uEvenOdd", UniformType.INT),
                    new Uniform("uClipN", UniformType.INT), new Uniform("uHasB", UniformType.INT)),
            // サンプラーは GLSL と同じ binding 1〜3（0 は定数ブロック）。以前は 0 始まりで、Vulkan の記述子セットのレイアウトで定数と
            // 1 番目のテクスチャが同じ binding 0 になり、backdrop-filter・ぼかしの記述子の更新が不正だった（検証レイヤーと lavapipe が落ちた。T2b）
            List.of("uSrc", "uAux", "uBackdrop"), 1, List.of());

    /** 3D インスタンス描画（{@code Scene3DRenderer} 用）。vec3 は std140 の 16B 整列を明示するため vec4 で受け渡しする。 */
    public static final ShaderProgram SCENE3D = new ShaderProgram("scene3d",
            Scene3DShaderSources.SCENE3D_VERTEX, Scene3DShaderSources.SCENE3D_FRAGMENT, scene3dUniforms(),
            List.of("uBaseTex", "uShadowMap", "uLightMap"), 1, scene3dRecords());

    /** 主ライトの影の深さ（{@code Scene3DShadow} 用）。頂点と定数は {@link #SCENE3D} と同じ。 */
    public static final ShaderProgram SCENE3D_SHADOW = new ShaderProgram("scene3d_shadow",
            Scene3DShaderSources.SCENE3D_VERTEX, Scene3DShaderSources.SCENE3D_SHADOW_FRAGMENT, scene3dUniforms(),
            List.of("uBaseTex"), 1, scene3dRecords());

    private static List<Uniform> scene3dUniforms() {
        return List.of(new Uniform("uViewProj", UniformType.MAT4),
                    new Uniform("uCameraPos", UniformType.VEC4), new Uniform("uLightDir", UniformType.VEC4),
                    new Uniform("uLightColor", UniformType.VEC4), new Uniform("uAmbientColor", UniformType.VEC4),
                    new Uniform("uBlockLight", UniformType.VEC4), new Uniform("uFog", UniformType.VEC4), new Uniform("uFogColor", UniformType.VEC4),
                    new Uniform("uBaseInstance", UniformType.INT), new Uniform("uExtraCount", UniformType.INT),
                    new Uniform("uExtra", UniformType.VEC4_ARRAY, 24), new Uniform("uShadow", UniformType.VEC4_ARRAY, 3),
                    new Uniform("uShadowInfo", UniformType.VEC4), new Uniform("uSkinBase", UniformType.INT), new Uniform("uDisplay", UniformType.INT));
    }

    /** インスタンスと骨の姿勢（2 つの見え方）と、骨の番号と重みのページ（骨で動かない形では読まない）。 */
    private static List<RecordView> scene3dRecords() {
        return List.of(new RecordView("uInstanceTboF", 0, ViewFormat.RGBA_FLOAT32, 8),
                new RecordView("uInstanceTboI", 0, ViewFormat.RGBA_INT32, 9), new RecordView("uSkin", 1, ViewFormat.RGBA_INT32, 10));
    }

    /** 3D の仕上げ（ブルームの取り出し付き縮小・縮小・拡大して足し戻しと、背景・トーンマップ・sRGB 化）。{@code Scene3DShaderSources.POST_FRAGMENT} を参照。 */
    public static final ShaderProgram SCENE3D_POST = new ShaderProgram("scene3d_post", Scene3DShaderSources.postVertex(), Scene3DShaderSources.POST_FRAGMENT,
            List.of(new Uniform("uDev", UniformType.VEC4), new Uniform("uView", UniformType.VEC2),
                    new Uniform("uOffset", UniformType.FLOAT), new Uniform("uThreshold", UniformType.FLOAT),
                    new Uniform("uKnee", UniformType.FLOAT), new Uniform("uIntensity", UniformType.FLOAT),
                    new Uniform("uMode", UniformType.INT), new Uniform("uExposure", UniformType.FLOAT),
                    new Uniform("uToneMap", UniformType.INT), new Uniform("uBackground", UniformType.VEC4), new Uniform("uDisplay", UniformType.INT)),
            // サンプラーは binding / ユニット 1 から（0 は定数ブロック。Vulkan では重なると配置が不正になる）
            List.of("uSrc", "uAux"), 1, List.of());

    private static final List<ShaderProgram> ALL = List.of(TEX, RECTS, FX, SCENE3D, SCENE3D_SHADOW, SCENE3D_POST);

    /** 全シェーダープログラム（コンパイル・検証・一覧用）。 */
    public static List<ShaderProgram> all() {
        return ALL;
    }

    /** 名前で引く。無ければ {@link IllegalArgumentException}。 */
    public static ShaderProgram byId(String id) {
        for (ShaderProgram p : ALL) if (p.id().equals(id)) return p;
        throw new IllegalArgumentException("未知のシェーダー: " + id);
    }
}
