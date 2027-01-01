package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

import io.github.bulixengine.spi.gpu.description.RecordView;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.ViewFormat;

import io.github.bulixengine.spi.gpu.description.ShaderProgram.Uniform;
import io.github.bulixengine.spi.gpu.description.ShaderProgram.UniformType;
import java.util.List;

/** 名前（{@code PipelineDesc#shaderId}）で引けるシェーダープログラムの一覧。段ごとに増やす。 */
public final class ShaderPrograms {
    private ShaderPrograms() {}

    /**
     * 画面と同じ位置の画素を、{@code uDev}（四隅 x0, y0, x1, y1。左上原点の画素）の範囲だけ {@code uTex} から写す。事前乗算の画素を 1 対 1 で、
     * {@code uOpacity} を掛けて重ねる（テクスチャと描画先の行の向きはどの API も同じ。BX-313G）。
     */
    public static final ShaderProgram TEX = new ShaderProgram("tex", LayerShaderSources.TEX_VERT, LayerShaderSources.TEX_FRAG,
            List.of(new Uniform("uDev", UniformType.VEC4), new Uniform("uView", UniformType.VEC2),
                    new Uniform("uOpacity", UniformType.FLOAT)),
            List.of("uTex"), 1, List.of()); // サンプラーは GLSL と同じ binding 1 から（0 は定数ブロック）

    /**
     * 画像 1 枚を貼るだけ（BX-405F）: 描く範囲の全ての画素で被覆率が 1 になる画像（{@code RectStream#pushCover}）を、{@link #RECTS} の代わりに貼る。
     * {@code uQuad} は描く四角形（局所の左上と大きさ）、{@code uPose} は姿勢（a, d, e, f。回さない）、{@code uPlace} は画像の左上と局所 1 単位あたりの
     * 画素、{@code uShape} は形の矩形（局所の四隅）、{@code uSize} は画像の大きさ。読む位置は {@link #RECTS} と同じ式で求めるので、画像と描く先の大きさが違ってもよい。
     */
    public static final ShaderProgram COPY = new ShaderProgram("copy", LayerShaderSources.COPY_VERT, LayerShaderSources.COPY_FRAG,
            List.of(new Uniform("uQuad", UniformType.VEC4), new Uniform("uPose", UniformType.VEC4), new Uniform("uPlace", UniformType.VEC4),
                    new Uniform("uShape", UniformType.VEC4),
                    new Uniform("uView", UniformType.VEC2), new Uniform("uSize", UniformType.VEC2)),
            List.of("uTex"), 1, List.of());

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
            // 1 番目のテクスチャが同じ binding 0 になり、backdrop-filter・ぼかしの記述子の更新が不正だった（検証レイヤーと lavapipe が落ちた。BX-133A）
            List.of("uSrc", "uAux", "uBackdrop"), 1, List.of());

    /** 3D の仕上げ（ブルームの取り出し付き縮小・縮小・拡大して足し戻しと、背景・トーンマップ・sRGB 化）。{@code Scene3DShaderSources.POST_FRAGMENT} を参照。 */
    public static final ShaderProgram SCENE3D_POST = new ShaderProgram("scene3d_post", Scene3DShaderSources.postVertex(), Scene3DShaderSources.POST_FRAGMENT,
            List.of(new Uniform("uDev", UniformType.VEC4), new Uniform("uView", UniformType.VEC2),
                    new Uniform("uOffset", UniformType.FLOAT), new Uniform("uThreshold", UniformType.FLOAT),
                    new Uniform("uKnee", UniformType.FLOAT), new Uniform("uIntensity", UniformType.FLOAT),
                    new Uniform("uMode", UniformType.INT), new Uniform("uExposure", UniformType.FLOAT),
                    new Uniform("uToneMap", UniformType.INT), new Uniform("uBackground", UniformType.VEC4), new Uniform("uDisplay", UniformType.INT)),
            // サンプラーは binding / ユニット 1 から（0 は定数ブロック。Vulkan では重なると配置が不正になる）
            List.of("uSrc", "uAux"), 1, List.of());

    private static final List<ShaderProgram> ALL = java.util.stream.Stream.concat(java.util.stream.Stream.of(TEX, COPY, RECTS, FX, SCENE3D_POST),
            Scene3DPrograms.all().stream()).toList();

    /** 全シェーダープログラム（コンパイル・検証・一覧用。3D の物を描くものは {@link Scene3DPrograms}）。 */
    public static List<ShaderProgram> all() {
        return ALL;
    }

    /** 名前で引く。無ければ {@link IllegalArgumentException}。 */
    public static ShaderProgram byId(String id) {
        for (ShaderProgram p : ALL) if (p.id().equals(id)) return p;
        throw new IllegalArgumentException("未知のシェーダー: " + id);
    }
}
