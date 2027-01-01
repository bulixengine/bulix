package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;


/**
 * GLSL の前置き（プリアンブル）。API ごとの違い（版・組み込み変数の名前・レコード列の引き方・束縛の layout 修飾）は
 * ここで吸収し、エンジンのシェーダ（{@code ShaderSources}） の本体は GL 3.2（GLSL 150）と Vulkan（GLSL 450 → SPIR-V）で単一ソースにする。座標の向きは
 * どの API も同じ（BX-313G）: クリップ空間の y = −1 が描画先とテクスチャの先頭の行で、{@code gl_FragCoord.y} は先頭の行から数える
 * （GL も描画先の行を上から持ち、上下を返すのはウィンドウへ出す所だけ。{@code GlSurface#present}）。
 *
 * <p>描く命令の {@code baseInstance}（{@link io.github.bulixengine.spi.gpu.GpuPass GpuPass}）を使う頂点シェーダーは、入力として {@code EF_INSTANCE_INPUT;} を宣言し、
 * {@code baseInstance} から数えたインスタンスの番号を {@code EF_DRAW_INSTANCE} で読む（GL 3.2 の {@code gl_InstanceID} はいつも 0 から数えるため）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class Glsl {
    private Glsl() {}

    private static final String GL150_PREAMBLE = """
            #version 150
            #define EF_VERTEX_ID gl_VertexID
            #define EF_INSTANCE_ID gl_InstanceID
            #define EF_INSTANCE_INPUT in int efBaseInstance
            #define EF_DRAW_INSTANCE (gl_InstanceID + efBaseInstance)
            #define EF_UBO(efBind, efName) layout(std140) uniform efName
            #define EF_TEX2D(efBind, efName) uniform sampler2D efName
            #define EF_TBO_F(efBind, efName) uniform samplerBuffer efName
            #define EF_TBO_I(efBind, efName) uniform isamplerBuffer efName
            #define EF_REC_F(efBuf, efIdx) texelFetch(efBuf, efIdx).r
            #define EF_REC_I(efBuf, efIdx) texelFetch(efBuf, efIdx).r
            #define EF_REC_V4(efBuf, efIdx) texelFetch(efBuf, efIdx)
            #define EF_REC_I4(efBuf, efIdx) texelFetch(efBuf, efIdx)
            #define EF_LOC(efLoc)
            """;

    private static final String VK450_PREAMBLE = """
            #version 450
            #define EF_VERTEX_ID gl_VertexIndex
            #define EF_INSTANCE_ID gl_InstanceIndex
            #define EF_INSTANCE_INPUT const int efBaseInstance = 0
            #define EF_DRAW_INSTANCE gl_InstanceIndex
            #define EF_UBO(efBind, efName) layout(set = 0, binding = efBind, std140) uniform efName
            #define EF_TEX2D(efBind, efName) layout(set = 0, binding = efBind) uniform sampler2D efName
            #define EF_TBO_F(efBind, efName) layout(set = 0, binding = efBind) uniform samplerBuffer efName
            #define EF_TBO_I(efBind, efName) layout(set = 0, binding = efBind) uniform isamplerBuffer efName
            #define EF_REC_F(efBuf, efIdx) texelFetch(efBuf, efIdx).r
            #define EF_REC_I(efBuf, efIdx) texelFetch(efBuf, efIdx).r
            #define EF_REC_V4(efBuf, efIdx) texelFetch(efBuf, efIdx)
            #define EF_REC_I4(efBuf, efIdx) texelFetch(efBuf, efIdx)
            #define EF_LOC(efLoc) layout(location = efLoc)
            """;

    /** OpenGL 3.2 core 向け（GLSL 1.50 ＋ API 吸収マクロ）。 */
    public static String gl150(String body) {
        return GL150_PREAMBLE + body;
    }

    /** Vulkan 1.1（shaderc / SPIR-V）向け（GLSL 4.50 ＋ API 吸収マクロ）。 */
    public static String vk450(String body) {
        return VK450_PREAMBLE + body;
    }
}
