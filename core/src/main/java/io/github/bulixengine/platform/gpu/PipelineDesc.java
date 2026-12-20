package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

/**
 * 描く口の記述。{@code shader} は頂点・フラグメントの対で、装置は名前で一覧を引かず渡されたプログラムをそのまま組む（M6f-7A）。
 * {@code premultipliedBlend} は事前乗算アルファの合成。
 */
@ApiStatus.AvailableSince("2.0")
public record PipelineDesc(ShaderProgram shader, boolean premultipliedBlend, boolean depthTest, boolean depthWrite,
                           CullMode cullMode, VertexLayout vertexLayout) {
    public PipelineDesc {
        if (shader == null) throw new IllegalArgumentException("shader が無い");
        if (cullMode == null) cullMode = CullMode.NONE;
        if (vertexLayout == null) vertexLayout = VertexLayout.NONE;
    }

    public PipelineDesc(ShaderProgram shader, boolean premultipliedBlend, boolean depthTest) {
        this(shader, premultipliedBlend, depthTest, false, CullMode.NONE, VertexLayout.NONE);
    }
}
